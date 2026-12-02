package com.ainativeerp.controller.approval;

import java.io.IOException;
import java.util.List;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.ApprovalFailures;
import com.ainativeerp.exception.ChatFailures;
import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.service.approval.ApprovalService;
import com.ainativeerp.service.chat.ChatIdentityResolver;
import com.ainativeerp.service.tool.ToolPermissionGuard;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * 工具审批待办、详情、通过和驳回。路径同时接受小写和小写混排，
 * 因为 .NET 路由大小写不敏感，前端用的是 /api/approval。
 */
@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class ApprovalController {

    private final ApprovalService approvals;
    private final ObjectMapper objectMapper;
    private final ChatIdentityResolver identities;
    private final ToolPermissionGuard permissions;

    public ApprovalController(ApprovalService approvals, ObjectMapper objectMapper,
                              ChatIdentityResolver identities, ToolPermissionGuard permissions) {
        this.approvals = approvals;
        this.objectMapper = objectMapper;
        this.identities = identities;
        this.permissions = permissions;
    }

    @GetMapping({"/api/approval/pending", "/api/Approval/pending"})
    void pending(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String userId,
            HttpServletResponse response) throws IOException {
        respond(response, () -> {
            ToolIdentity identity = reader(authentication);
            return MasterDataResponse.ok(approvals.pending(identity.userId(), identity.tenantId(), userId,
                    permissions.hasExplicitPermissions(identity, List.of("Workflow.Approve"))));
        });
    }

    @GetMapping({"/api/approval/{id}", "/api/Approval/{id}"})
    void find(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        respond(response, () -> {
            ToolIdentity identity = reader(authentication);
            return MasterDataResponse.ok(approvals.get(identity.userId(), identity.tenantId(), id,
                    permissions.hasExplicitPermissions(identity, List.of("Workflow.Approve"))));
        });
    }

    @PostMapping({"/api/approval/{id}/approve", "/api/Approval/{id}/approve"})
    void approve(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        respond(response, () -> {
            var subject = approver(authentication);
            return MasterDataResponse.ok(approvals.approve(subject.userId(), subject.tenantId(), id,
                    comment(body(request), "批准")), "审批通过");
        });
    }

    @PostMapping({"/api/approval/{id}/reject", "/api/Approval/{id}/reject"})
    void reject(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        respond(response, () -> {
            var subject = approver(authentication);
            return MasterDataResponse.ok(approvals.reject(subject.userId(), subject.tenantId(), id,
                    comment(body(request), "拒绝")), "已驳回");
        });
    }

    private ToolIdentity reader(JwtAuthenticationToken authentication) {
        try {
            return identities.resolve(authentication, false).toolIdentity();
        } catch (ChatFailures.ChatAccessDenied ex) {
            throw new ApprovalFailures.AccessDenied();
        }
    }

    private ToolIdentity approver(JwtAuthenticationToken authentication) {
        try {
            var identity = identities.resolve(authentication, false).toolIdentity();
            if (!permissions.hasExplicitPermissions(identity, List.of("Workflow.Approve"))) {
                throw new ApprovalFailures.AccessDenied();
            }
            return identity;
        } catch (ChatFailures.ChatAccessDenied ex) {
            throw new ApprovalFailures.AccessDenied();
        }
    }

    private JsonNode body(HttpServletRequest request) {
        final byte[] raw;
        try {
            raw = request.getInputStream().readAllBytes();
        } catch (IOException ex) {
            throw new ApprovalFailures.Invalid("请求体不是有效的 JSON");
        }
        if (raw.length == 0) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node == null || node.isNull()) {
                return objectMapper.createObjectNode();
            }
            if (!node.isObject()) {
                throw new ApprovalFailures.Invalid("请求体必须是 JSON 对象");
            }
            return node;
        } catch (ApprovalFailures.Invalid ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApprovalFailures.Invalid("请求体不是有效的 JSON");
        }
    }

    private static String comment(JsonNode body, String fallback) {
        JsonNode node = body.get("comment");
        if (node == null || node.isNull()) {
            return fallback;
        }
        return node.asText();
    }

    private void respond(HttpServletResponse response, java.util.function.Supplier<Object> body) throws IOException {
        try {
            SalesSnapshotController.writeJson(response, 200, objectMapper.writeValueAsBytes(body.get()));
        } catch (ApprovalFailures.AccessDenied ex) {
            SalesSnapshotController.writeJson(
                    response, 403, objectMapper.writeValueAsBytes(MasterDataResponse.fail("无权访问", "FORBIDDEN")));
        } catch (ApprovalFailures.NotFound ex) {
            SalesSnapshotController.writeJson(
                    response, 404, objectMapper.writeValueAsBytes(MasterDataResponse.fail(ex.getMessage(), "NOT_FOUND")));
        } catch (ApprovalFailures.Invalid ex) {
            SalesSnapshotController.writeJson(
                    response, 400,
                    objectMapper.writeValueAsBytes(MasterDataResponse.fail(ex.getMessage(), "INVALID_OPERATION")));
        }
    }
}
