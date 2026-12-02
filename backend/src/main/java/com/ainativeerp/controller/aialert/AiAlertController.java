package com.ainativeerp.controller.aialert;

import java.io.IOException;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.AiAlertFailures;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.aialert.AiAlertService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * AI 预警的检查、列表、确认和解决。成功体是 { success, data } 或 { success, message }。
 */
@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class AiAlertController {

    private final AiAlertService alerts;
    private final ObjectMapper objectMapper;

    public AiAlertController(AiAlertService alerts, ObjectMapper objectMapper) {
        this.alerts = alerts;
        this.objectMapper = objectMapper;
    }

    @PostMapping({"/api/AIAlert/check", "/api/aialert/check"})
    void check(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String tenantId,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, envelope(
                alerts.checkAll(subject.username(), subject.tenantId(), tenantId), null));
    }

    @PostMapping({"/api/AIAlert/check/{ruleId}", "/api/aialert/check/{ruleId}"})
    void checkOne(
            JwtAuthenticationToken authentication, @PathVariable String ruleId, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, envelope(alerts.checkOne(subject.username(), subject.tenantId(), ruleId), null));
    }

    @PostMapping({"/api/AIAlert/list", "/api/aialert/list"})
    void list(
            JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, envelope(alerts.list(subject.username(), subject.tenantId(), body(request)), null));
    }

    @PostMapping({"/api/AIAlert/{alertId}/acknowledge", "/api/aialert/{alertId}/acknowledge"})
    void acknowledge(
            JwtAuthenticationToken authentication, @PathVariable String alertId, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        alerts.acknowledge(subject.username(), subject.tenantId(), alertId);
        write(response, envelope(null, "预警已确认"));
    }

    @PostMapping({"/api/AIAlert/{alertId}/resolve", "/api/aialert/{alertId}/resolve"})
    void resolve(
            JwtAuthenticationToken authentication, @PathVariable String alertId, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        alerts.resolve(subject.username(), subject.tenantId(), alertId, text(body(request), "notes"));
        write(response, envelope(null, "预警已解决"));
    }

    private ObjectNode envelope(JsonNode data, String message) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("success", true);
        if (data != null) {
            root.set("data", data);
        }
        if (message != null) {
            root.put("message", message);
        }
        return root;
    }

    private JsonNode body(HttpServletRequest request) {
        final byte[] raw;
        try {
            raw = request.getInputStream().readAllBytes();
        } catch (IOException ex) {
            throw new IllegalStateException("请求体不是有效的 JSON", ex);
        }
        if (raw.length == 0) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node == null || !node.isObject()) {
                return objectMapper.createObjectNode();
            }
            return node;
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private static String text(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        return node == null || node.isNull() ? null : node.asText();
    }

    private void write(HttpServletResponse response, Object body) throws IOException {
        try {
            SalesSnapshotController.writeJson(response, 200, objectMapper.writeValueAsBytes(body));
        } catch (AiAlertFailures.AccessDenied ex) {
            ObjectNode denied = objectMapper.createObjectNode();
            denied.put("success", false);
            denied.put("message", "无权访问");
            denied.put("errorCode", "FORBIDDEN");
            SalesSnapshotController.writeJson(response, 403, objectMapper.writeValueAsBytes(denied));
        }
    }
}
