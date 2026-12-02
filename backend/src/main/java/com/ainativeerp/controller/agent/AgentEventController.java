package com.ainativeerp.controller.agent;

import java.io.IOException;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.AgentFailures;
import com.ainativeerp.model.agent.AgentEvent;
import com.ainativeerp.model.agent.vo.AgentEventListResponse;
import com.ainativeerp.model.agent.vo.AgentMessageResponse;
import com.ainativeerp.model.agent.vo.AgentSubscriptionListResponse;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.security.SalesPilotAllowList;
import com.ainativeerp.service.agent.AgentEventBus;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Agent 事件接口：最近事件、订阅列表、手动触发。
 * 强制 JWT 认证、试点允许名单并按令牌租户隔离最近事件；响应形状与 .NET AgentEventController 对齐。
 */
@Controller
@Profile("postgres & sales-pilot")
public class AgentEventController {

    private static final Logger log = LoggerFactory.getLogger(AgentEventController.class);
    private static final TypeReference<LinkedHashMap<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final AgentEventBus eventBus;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;

    public AgentEventController(
            AgentEventBus eventBus, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this.eventBus = eventBus;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
    }

    @GetMapping({AgentPaths.EVENT, AgentPaths.EVENT_LOWER})
    void recentEvents(
            @RequestParam(required = false, defaultValue = "50") int limit,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = ensureAllowed(authentication);
        List<AgentEvent> events = eventBus.getRecentEvents(limit, subject.tenantId());
        write(response, 200, new AgentEventListResponse(true, events.size(), events));
    }

    @GetMapping({AgentPaths.EVENT_SUBSCRIPTIONS, AgentPaths.EVENT_SUBSCRIPTIONS_LOWER})
    void subscriptions(
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        ensureAllowed(authentication);
        List<String> subscriptions = eventBus.getSubscribedEvents();
        write(response, 200, new AgentSubscriptionListResponse(true, subscriptions.size(), subscriptions));
    }

    @PostMapping({AgentPaths.EVENT_TRIGGER, AgentPaths.EVENT_TRIGGER_LOWER})
    void trigger(
            HttpServletRequest request,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = ensureAllowed(authentication);
        JsonNode body = readJsonObject(request);
        if (body == null) {
            write(response, 400, new AgentMessageResponse(false, "请求体格式不正确"));
            return;
        }

        JsonNode eventNameNode = fieldIgnoreCase(body, "eventName");
        if (eventNameNode == null || eventNameNode.isNull()) {
            write(response, 400, new AgentMessageResponse(false, "eventName 不能为空"));
            return;
        }
        if (!eventNameNode.isTextual()) {
            write(response, 400, new AgentMessageResponse(false, "eventName 必须是字符串"));
            return;
        }
        String eventName = eventNameNode.asText();
        if (eventName.isBlank()) {
            write(response, 400, new AgentMessageResponse(false, "eventName 不能为空"));
            return;
        }

        JsonNode sourceNode = fieldIgnoreCase(body, "source");
        String resolvedSource = "manual-trigger";
        if (sourceNode != null && !sourceNode.isNull()) {
            if (!sourceNode.isTextual()) {
                write(response, 400, new AgentMessageResponse(false, "source 必须是字符串"));
                return;
            }
            if (!sourceNode.asText().isBlank()) {
                resolvedSource = sourceNode.asText();
            }
        }

        JsonNode dataNode = fieldIgnoreCase(body, "data");
        if (dataNode != null && !dataNode.isNull() && !dataNode.isObject()) {
            write(response, 400, new AgentMessageResponse(false, "data 必须是 JSON 对象"));
            return;
        }
        Map<String, Object> data = dataNode == null || dataNode.isNull()
                ? Map.of()
                : objectMapper.convertValue(dataNode, MAP_TYPE);

        log.info("Manual event trigger: {} from {}", eventName, resolvedSource);
        AgentEvent agentEvent = new AgentEvent(
                eventName,
                resolvedSource,
                data,
                Instant.now(),
                UUID.randomUUID().toString());
        eventBus.publish(agentEvent, subject.tenantId());

        write(response, 200, new AgentMessageResponse(true, "事件 " + eventName + " 已触发"));
    }

    private PilotSubject ensureAllowed(JwtAuthenticationToken authentication) {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        if (!allowList.permits(subject.username(), subject.tenantId())) {
            throw new AgentFailures.AccessDenied();
        }
        return subject;
    }

    private JsonNode readJsonObject(HttpServletRequest request) {
        final byte[] raw;
        try {
            raw = request.getInputStream().readAllBytes();
        } catch (IOException ex) {
            return null;
        }
        if (raw.length == 0) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            return node != null && node.isObject() ? node : null;
        } catch (IOException ex) {
            return null;
        }
    }

    private void write(HttpServletResponse response, int status, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, status, objectMapper.writeValueAsBytes(body));
    }

    private static JsonNode fieldIgnoreCase(JsonNode body, String name) {
        JsonNode direct = body.get(name);
        if (direct != null) {
            return direct;
        }
        Iterator<Map.Entry<String, JsonNode>> fields = body.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }
}
