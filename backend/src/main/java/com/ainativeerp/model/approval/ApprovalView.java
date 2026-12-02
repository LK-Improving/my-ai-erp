package com.ainativeerp.model.approval;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * ApprovalRequest DTO。status 是整数：0 待审批 / 1 已批准 / 2 已拒绝 / 3 已过期。
 */
public record ApprovalView(
        UUID id,
        String toolName,
        String parameters,
        Integer status,
        String requestedBy,
        String approvedBy,
        String comment,
        String conversationId,
        String tenantId,
        LocalDateTime createdAt,
        LocalDateTime resolvedAt,
        LocalDateTime expiresAt,
        String executionResult) {

    public static ApprovalView from(ApprovalRow row) {
        return new ApprovalView(
                row.getId(),
                row.getToolName(),
                row.getParameters(),
                row.getStatus(),
                row.getRequestedBy(),
                row.getApprovedBy(),
                row.getComment(),
                row.getConversationId(),
                row.getTenantKey(),
                row.getCreatedAt(),
                row.getResolvedAt(),
                row.getExpiresAt(),
                row.getExecutionResult());
    }

    public static List<ApprovalView> from(List<ApprovalRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<ApprovalView> views = new ArrayList<>(rows.size());
        for (ApprovalRow row : rows) {
            if (row != null) {
                views.add(from(row));
            }
        }
        return List.copyOf(views);
    }
}
