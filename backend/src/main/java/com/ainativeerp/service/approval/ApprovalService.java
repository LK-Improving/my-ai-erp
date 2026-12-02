package com.ainativeerp.service.approval;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.exception.ApprovalFailures;
import com.ainativeerp.mapper.approval.ApprovalMapper;
import com.ainativeerp.model.approval.ApprovalRow;
import com.ainativeerp.model.approval.ApprovalView;
import com.ainativeerp.security.SalesPilotAllowList;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot & master-data-pilot")
class ApprovalConfiguration {

    @Bean
    ApprovalService approvalService(ApprovalMapper approvals, SalesPilotAllowList allowList) {
        return new ApprovalService(approvals, allowList, Clock.systemUTC());
    }
}

/**
 * 工具审批的待办、详情、通过和驳回。.NET 批准后会恢复执行原工具；
 * 这一版只改状态，不执行工具，差异记在交接里。
 */
public class ApprovalService {

    private final ApprovalMapper approvals;
    private final SalesPilotAllowList allowList;
    private final Clock clock;

    public ApprovalService(ApprovalMapper approvals, SalesPilotAllowList allowList, Clock clock) {
        this.approvals = approvals;
        this.allowList = allowList;
        this.clock = clock;
    }

    public record PendingApprovals(int count, List<ApprovalView> items) {
    }

    @Transactional
    public PendingApprovals pending(String username, String tenantId, String userId, boolean canApprove) {
        authorize(username, tenantId);
        LocalDateTime now = utcNow();
        approvals.expireOverdue(tenantId, now);
        String requestedBy = canApprove ? blankToNull(userId) : username;
        List<ApprovalView> items = ApprovalView.from(approvals.selectPending(tenantId, requestedBy));
        return new PendingApprovals(items.size(), items);
    }

    public ApprovalView get(String username, String tenantId, String id, boolean canApprove) {
        authorize(username, tenantId);
        ApprovalRow row = approvals.selectById(tenantId, uuid(id));
        if (row == null || (!canApprove && !username.equals(row.getRequestedBy()))) {
            throw new ApprovalFailures.NotFound("审批请求 " + id + " 不存在");
        }
        return ApprovalView.from(row);
    }

    @Transactional(noRollbackFor = ApprovalFailures.Invalid.class)
    public ApprovalView approve(String username, String tenantId, String id, String comment) {
        authorize(username, tenantId);
        LocalDateTime now = utcNow();
        ApprovalRow row = resolve(tenantId, id, now);
        if (approvals.approve(tenantId, uuid(id), username, comment, now) != 1) {
            throw new ApprovalFailures.Invalid("审批请求 " + id + " 状态为 " + statusName(row.getStatus()) + "，无法操作");
        }
        return ApprovalView.from(approvals.selectById(tenantId, uuid(id)));
    }

    @Transactional(noRollbackFor = ApprovalFailures.Invalid.class)
    public ApprovalView reject(String username, String tenantId, String id, String comment) {
        authorize(username, tenantId);
        LocalDateTime now = utcNow();
        ApprovalRow row = resolve(tenantId, id, now);
        if (approvals.reject(tenantId, uuid(id), username, comment, now) != 1) {
            throw new ApprovalFailures.Invalid("审批请求 " + id + " 状态为 " + statusName(row.getStatus()) + "，无法操作");
        }
        return ApprovalView.from(approvals.selectById(tenantId, uuid(id)));
    }

    /** 与 .NET GetEntityAsync 一致：不存在是 NotFound，待审批且已过期先写成过期再报错，其它状态不可操作。 */
    private ApprovalRow resolve(String tenantId, String id, LocalDateTime now) {
        String parsed = uuid(id);
        ApprovalRow row = approvals.selectById(tenantId, parsed);
        if (row == null) {
            throw new ApprovalFailures.NotFound("审批请求 " + id + " 不存在");
        }
        if (Integer.valueOf(0).equals(row.getStatus())
                && row.getExpiresAt() != null
                && !row.getExpiresAt().isAfter(now)) {
            approvals.expireOne(tenantId, parsed, now);
            throw new ApprovalFailures.Invalid("审批请求 " + id + " 已过期");
        }
        if (!Integer.valueOf(0).equals(row.getStatus())) {
            throw new ApprovalFailures.Invalid("审批请求 " + id + " 状态为 " + statusName(row.getStatus()) + "，无法操作");
        }
        return row;
    }

    private static String statusName(Integer status) {
        if (status == null) {
            return "Unknown";
        }
        return switch (status) {
            case 0 -> "Pending";
            case 1 -> "Approved";
            case 2 -> "Rejected";
            case 3 -> "Expired";
            default -> Integer.toString(status);
        };
    }

    private static String uuid(String raw) {
        if (raw == null) {
            throw new ApprovalFailures.NotFound("审批请求 不存在");
        }
        try {
            return UUID.fromString(raw.trim()).toString();
        } catch (IllegalArgumentException ex) {
            throw new ApprovalFailures.NotFound("审批请求 " + raw + " 不存在");
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new ApprovalFailures.AccessDenied();
        }
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }
}
