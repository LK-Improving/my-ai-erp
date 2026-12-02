package com.ainativeerp.controller.agent;

import java.io.IOException;
import java.util.List;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.AgentFailures;
import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.model.agent.vo.AgentMessageResponse;
import com.ainativeerp.model.agent.vo.AgentTraceDetailResponse;
import com.ainativeerp.model.agent.vo.AgentTraceDetailView;
import com.ainativeerp.model.agent.vo.AgentTraceListResponse;
import com.ainativeerp.model.agent.vo.AgentTraceSummaryView;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.security.SalesPilotAllowList;
import com.ainativeerp.service.agent.AgentTraceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Agent 追踪接口：最近追踪列表、单次追踪详情。
 * 强制 JWT 认证、试点允许名单并按用户+租户隔离；响应形状与 .NET AgentTraceController 对齐。
 */
@Controller
@Profile("postgres & sales-pilot")
public class AgentTraceController {

    private final AgentTraceService traceService;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;

    public AgentTraceController(
            AgentTraceService traceService, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this.traceService = traceService;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
    }

    @GetMapping({AgentPaths.TRACE, AgentPaths.TRACE_LOWER})
    void recentTraces(
            @RequestParam(required = false) String conversationId,
            @RequestParam(required = false, defaultValue = "20") int limit,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = ensureAllowed(authentication);
        List<AgentTraceSummaryView> items = traceService
                .getRecentTraces(conversationId, limit, subject.username(), subject.tenantId())
                .stream()
                .map(AgentTraceSummaryView::of)
                .toList();
        write(response, 200, new AgentTraceListResponse(true, items.size(), items));
    }

    @GetMapping({AgentPaths.TRACE + "/{traceId}", AgentPaths.TRACE_LOWER + "/{traceId}"})
    void traceDetail(
            @PathVariable String traceId,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = ensureAllowed(authentication);
        AgentTrace trace = traceService.getTrace(traceId, subject.username(), subject.tenantId());
        if (trace == null) {
            write(response, 404, new AgentMessageResponse(false, "追踪 " + traceId + " 不存在"));
            return;
        }
        write(response, 200, new AgentTraceDetailResponse(true, AgentTraceDetailView.of(trace)));
    }

    private PilotSubject ensureAllowed(JwtAuthenticationToken authentication) {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        if (!allowList.permits(subject.username(), subject.tenantId())) {
            throw new AgentFailures.AccessDenied();
        }
        return subject;
    }

    private void write(HttpServletResponse response, int status, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, status, objectMapper.writeValueAsBytes(body));
    }
}
