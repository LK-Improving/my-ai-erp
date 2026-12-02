package com.ainativeerp.controller.toolgateway;

import java.io.IOException;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.ToolGatewayFailures;
import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;
import com.ainativeerp.model.tool.vo.ToolExecuteView;
import com.ainativeerp.model.tool.vo.ToolListView;
import com.ainativeerp.model.tool.vo.ToolView;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.security.SalesPilotAllowList;
import com.ainativeerp.service.agent.AgentTraceContext;
import com.ainativeerp.service.agent.AgentTraceService;
import com.ainativeerp.service.auth.LoginService;
import com.ainativeerp.service.tool.ToolExecutionRuntime;
import com.ainativeerp.service.tool.ToolRegistry;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 工具网关 HTTP 入口：清单与只读执行。
 * 强制试点 JWT 与允许名单；执行时身份与租户只取 JWT Name / TenantId，忽略请求体里的 userId / tenantId。
 * 每次 execute 写入 AgentTraceService，返回的 traceId 可通过 AgentTrace 接口查询。
 */
@Controller
@Profile("postgres & sales-pilot")
public class ToolGatewayController {

    private static final Logger log = LoggerFactory.getLogger(ToolGatewayController.class);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final ToolRegistry toolRegistry;
    private final ToolExecutionRuntime toolRuntime;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;
    private final AgentTraceService traceService;

    public ToolGatewayController(
            ToolRegistry toolRegistry,
            ToolExecutionRuntime toolRuntime,
            SalesPilotAllowList allowList,
            ObjectMapper objectMapper) {
        this(toolRegistry, toolRuntime, allowList, objectMapper, null);
    }

    @Autowired
    public ToolGatewayController(
            ToolRegistry toolRegistry,
            ToolExecutionRuntime toolRuntime,
            SalesPilotAllowList allowList,
            ObjectMapper objectMapper,
            AgentTraceService traceService) {
        this.toolRegistry = toolRegistry;
        this.toolRuntime = toolRuntime;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
        this.traceService = traceService;
    }

    @GetMapping(ToolsPaths.TOOLS)
    void tools(JwtAuthenticationToken authentication, HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        if (!allowList.permits(subject.username(), subject.tenantId())) {
            throw new ToolGatewayFailures.AccessDenied();
        }

        List<ToolView> data = toolRegistry.getAll().stream()
                .map(ToolView::of)
                .sorted(Comparator.comparing(ToolView::category).thenComparing(ToolView::name))
                .toList();
        ToolListView body = new ToolListView(true, data, data.size());
        SalesSnapshotController.writeJson(response, 200, objectMapper.writeValueAsBytes(body));
    }

    @PostMapping(ToolsPaths.EXECUTE)
    void execute(
            @RequestBody(required = false) JsonNode body,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        Jwt jwt = authentication.getToken();
        PilotSubject subject = PilotSubject.from(jwt);
        if (!allowList.permits(subject.username(), subject.tenantId())) {
            throw new ToolGatewayFailures.AccessDenied("无权调用工具网关");
        }

        if (body == null || !body.isObject()) {
            badRequest(response, "请求体必须是 JSON 对象");
            return;
        }

        JsonNode toolNameNode = field(body, "toolName");
        if (toolNameNode == null || !toolNameNode.isTextual() || toolNameNode.asText().isBlank()) {
            badRequest(response, "toolName 不能为空");
            return;
        }
        String toolName = toolNameNode.asText().trim();

        JsonNode parametersNode = field(body, "parameters");
        Map<String, Object> parameters;
        if (parametersNode == null || parametersNode.isNull()) {
            parameters = Map.of();
        } else if (!parametersNode.isObject()) {
            badRequest(response, "parameters 必须是 JSON 对象");
            return;
        } else {
            parameters = objectMapper.convertValue(parametersNode, MAP_TYPE);
        }

        ToolIdentity identity = new ToolIdentity(
                subject.username(), subject.tenantId(), roleOf(jwt), permissionsOf(jwt));
        log.info("[ToolGateway] Execute {} by {} tenant={}", toolName, identity.userId(), identity.tenantId());

        ToolResult result = executeWithTrace(toolName, parameters, identity);
        ToolExecuteView view = ToolExecuteView.of(result);
        SalesSnapshotController.writeJson(response, 200, objectMapper.writeValueAsBytes(view));
    }

    private ToolResult executeWithTrace(
            String toolName, Map<String, Object> parameters, ToolIdentity identity) {
        if (traceService == null) {
            return toolRuntime.execute(toolName, parameters, identity);
        }
        AgentTrace trace = traceService.startTrace(
                "tool-gateway", "execute:" + toolName, identity.userId(), identity.tenantId());
        try (AgentTraceContext.Scope ignored = AgentTraceContext.open(trace, "ToolGateway")) {
            ToolResult result = toolRuntime.execute(toolName, parameters, identity);
            if (result.success()) {
                traceService.completeTrace(trace, result.message());
            } else {
                traceService.failTrace(trace, result.errorMessage());
            }
            return result;
        } catch (RuntimeException ex) {
            traceService.failTrace(trace, ex.getMessage());
            throw ex;
        }
    }

    private static JsonNode field(JsonNode body, String name) {
        JsonNode exact = body.get(name);
        if (exact != null) {
            return exact;
        }
        Iterator<String> names = body.fieldNames();
        while (names.hasNext()) {
            String candidate = names.next();
            if (candidate.equalsIgnoreCase(name)) {
                return body.get(candidate);
            }
        }
        return null;
    }

    private void badRequest(HttpServletResponse response, String message) throws IOException {
        byte[] payload = objectMapper.writeValueAsBytes(Map.of("success", false, "message", message));
        SalesSnapshotController.writeJson(response, 400, payload);
    }

    private static String roleOf(Jwt jwt) {
        String role = textClaim(jwt, LoginService.ROLE_CLAIM);
        if (role != null) {
            return role;
        }
        return textClaim(jwt, "role");
    }

    private static String textClaim(Jwt jwt, String name) {
        Object value = jwt.getClaims().get(name);
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        return null;
    }

    private static List<String> permissionsOf(Jwt jwt) {
        Object value = jwt.getClaims().get("permission");
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }
}
