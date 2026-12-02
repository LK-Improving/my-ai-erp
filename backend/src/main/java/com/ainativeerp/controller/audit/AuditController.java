package com.ainativeerp.controller.audit;

import java.io.IOException;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.AuditFailures;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.audit.AuditService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 审计日志查询、详情和统计。不写审计日志。
 */
@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class AuditController {

    private final AuditService audit;
    private final ObjectMapper objectMapper;

    public AuditController(AuditService audit, ObjectMapper objectMapper) {
        this.audit = audit;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/AuditLog/query")
    void query(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, 200, audit.query(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/AuditLog/statistics")
    void statistics(
            JwtAuthenticationToken authentication, @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate, HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, 200, audit.statistics(subject.username(), subject.tenantId(), startDate, endDate));
    }

    @GetMapping("/api/AuditLog/{id}")
    void find(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        ObjectNode found = audit.find(subject.username(), subject.tenantId(), id);
        if (found == null) {
            ObjectNode missing = objectMapper.createObjectNode();
            missing.put("success", false);
            missing.put("message", "审计日志不存在");
            write(response, 404, missing);
            return;
        }
        write(response, 200, found);
    }

    private JsonNode body(HttpServletRequest request) throws IOException {
        byte[] raw = request.getInputStream().readAllBytes();
        if (raw.length == 0) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node == null || node.isNull()) {
                return objectMapper.createObjectNode();
            }
            if (!node.isObject()) {
                throw new AuditFailures.BadRequest("请求体必须是 JSON 对象");
            }
            return node;
        } catch (AuditFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AuditFailures.BadRequest("请求体不是有效的 JSON");
        }
    }

    private void write(HttpServletResponse response, int status, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, status, objectMapper.writeValueAsBytes(body));
    }
}
