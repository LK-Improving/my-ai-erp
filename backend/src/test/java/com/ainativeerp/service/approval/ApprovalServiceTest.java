package com.ainativeerp.service.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.controller.approval.ApprovalPaths;
import com.ainativeerp.exception.ApprovalFailures;
import com.ainativeerp.mapper.approval.ApprovalMapper;
import com.ainativeerp.model.approval.ApprovalRow;
import com.ainativeerp.security.SalesPilotAllowList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ApprovalServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String ID = "11111111-1111-1111-1111-111111111111";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 7, 9, 0, 0);

    private FakeMapper mapper;
    private ApprovalService service;

    @BeforeEach
    void setUp() {
        mapper = new FakeMapper();
        service = new ApprovalService(mapper, SalesPilotAllowList.parse(USER + "@" + TENANT),
                Clock.fixed(Instant.parse("2026-07-09T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void pathsOnlyCoverTheFourEndpoints() {
        assertThat(ApprovalPaths.matches("GET", "/api/approval/pending")).isTrue();
        assertThat(ApprovalPaths.matches("GET", "/api/approval/" + ID)).isTrue();
        assertThat(ApprovalPaths.matches("POST", "/api/approval/" + ID + "/approve")).isTrue();
        assertThat(ApprovalPaths.matches("POST", "/api/approval/" + ID + "/reject")).isTrue();
        assertThat(ApprovalPaths.matches("GET", "/api/approval/" + ID + "/approve")).isFalse();
        assertThat(ApprovalPaths.matches("POST", "/api/approval/pending")).isFalse();
    }

    @Test
    void deniedCallerTouchesNothing() {
        assertThatThrownBy(() -> service.pending("other", TENANT, null, false))
                .isInstanceOf(ApprovalFailures.AccessDenied.class);
        assertThat(mapper.expiredOverdueAt).isNull();
    }

    @Test
    void pendingExpiresOverdueThenLists() {
        mapper.pending = List.of(row(0, null));
        ApprovalService.PendingApprovals pending = service.pending(USER, TENANT, " ", true);
        assertThat(pending.count()).isEqualTo(1);
        assertThat(pending.items()).hasSize(1);
        assertThat(pending.items().get(0).tenantId()).isEqualTo(TENANT);
        assertThat(mapper.expiredOverdueAt).isEqualTo(NOW);
        assertThat(mapper.pendingUserId).isNull();
    }

    @Test
    void otherTenantCannotSeeOrResolveApproval() {
        ApprovalRow other = row(0, null);
        other.setTenantKey("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        mapper.pending = List.of(other);
        assertThat(service.pending(USER, TENANT, null, true).items()).isEmpty();
        mapper.byId.addAll(List.of(other, other, other));
        assertThatThrownBy(() -> service.get(USER, TENANT, ID, true)).isInstanceOf(ApprovalFailures.NotFound.class);
        assertThatThrownBy(() -> service.approve(USER, TENANT, ID, "批准")).isInstanceOf(ApprovalFailures.NotFound.class);
        assertThatThrownBy(() -> service.reject(USER, TENANT, ID, "拒绝")).isInstanceOf(ApprovalFailures.NotFound.class);
        assertThat(mapper.approved).isEmpty();
        assertThat(mapper.rejected).isEmpty();
    }

    @Test
    void ordinaryReaderSeesOnlyOwnRequestsRegardlessOfFilter() {
        ApprovalRow own = row(0, null);
        ApprovalRow other = row(0, null);
        other.setRequestedBy("other");
        ApprovalRow foreign = row(0, null);
        foreign.setTenantKey("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        mapper.pending = List.of(own, other, foreign);
        for (String filter : new String[]{null, "", USER, "other"}) {
            assertThat(service.pending(USER, TENANT, filter, false).items()).hasSize(1);
            assertThat(mapper.pendingUserId).isEqualTo(USER);
        }
        assertThat(service.pending(USER, TENANT, null, true).items()).hasSize(2);
        assertThat(service.pending(USER, TENANT, "other", true).items()).hasSize(1);
        mapper.byId.addAll(List.of(own, other, other, foreign));
        assertThat(service.get(USER, TENANT, ID, false).requestedBy()).isEqualTo(USER);
        assertThatThrownBy(() -> service.get(USER, TENANT, ID, false))
                .isInstanceOf(ApprovalFailures.NotFound.class);
        assertThat(service.get(USER, TENANT, ID, true).requestedBy()).isEqualTo("other");
        assertThatThrownBy(() -> service.get(USER, TENANT, ID, true))
                .isInstanceOf(ApprovalFailures.NotFound.class);
    }

    @Test
    void mapperConstrainsEveryApprovalOperationToTenant() {
        for (var method : ApprovalMapper.class.getDeclaredMethods()) {
            var select = method.getAnnotation(org.apache.ibatis.annotations.Select.class);
            var update = method.getAnnotation(org.apache.ibatis.annotations.Update.class);
            String sql = String.join(" ", select == null ? update.value() : select.value());
            assertThat(sql).as(method.getName()).contains("\"TenantKey\" = #{tenantId}");
        }
    }

    @Test
    void missingApprovalIsNotFound() {
        assertThatThrownBy(() -> service.approve(USER, TENANT, ID, "批准"))
                .isInstanceOf(ApprovalFailures.NotFound.class)
                .hasMessage("审批请求 " + ID + " 不存在");
    }

    @Test
    void expiredPendingIsWrittenThenRejected() {
        mapper.byId.add(row(0, NOW.minusHours(1)));
        assertThatThrownBy(() -> service.approve(USER, TENANT, ID, "批准"))
                .isInstanceOf(ApprovalFailures.Invalid.class)
                .hasMessage("审批请求 " + ID + " 已过期");
        assertThat(mapper.expiredOne).containsExactly(ID);
        assertThat(mapper.approved).isEmpty();
    }

    @Test
    void nonPendingApprovalCannotBeOperated() {
        mapper.byId.add(row(1, null));
        assertThatThrownBy(() -> service.reject(USER, TENANT, ID, "拒绝"))
                .isInstanceOf(ApprovalFailures.Invalid.class)
                .hasMessage("审批请求 " + ID + " 状态为 Approved，无法操作");
    }

    @Test
    void approveAndRejectStoreTheOutcome() {
        mapper.byId.addAll(List.of(row(0, null), row(1, null)));
        assertThat(service.approve(USER, TENANT, ID, "批准").status()).isEqualTo(1);
        assertThat(mapper.approved).containsExactly("批准");

        mapper.byId.addAll(List.of(row(0, null), row(2, null)));
        assertThat(service.reject(USER, TENANT, ID, "拒绝").status()).isEqualTo(2);
        assertThat(mapper.rejected).containsExactly("拒绝");
    }

    private static ApprovalRow row(int status, LocalDateTime expiresAt) {
        ApprovalRow row = new ApprovalRow();
        row.setId(UUID.fromString(ID));
        row.setToolName("create_sales_order");
        row.setParameters("{}");
        row.setStatus(status);
        row.setRequestedBy(USER);
        row.setConversationId("c-1");
        row.setTenantKey(TENANT);
        row.setExpiresAt(expiresAt);
        row.setCreatedAt(NOW);
        return row;
    }

    private static final class FakeMapper implements ApprovalMapper {

        private LocalDateTime expiredOverdueAt;
        private String pendingUserId;
        private List<ApprovalRow> pending = List.of();
        private final Deque<ApprovalRow> byId = new ArrayDeque<>();
        private final List<String> approved = new ArrayList<>();
        private final List<String> rejected = new ArrayList<>();
        private final List<String> expiredOne = new ArrayList<>();

        @Override
        public List<ApprovalRow> selectPending(String tenantId, String userId) {
            this.pendingUserId = userId;
            return pending.stream().filter(row -> tenantId.equals(row.getTenantKey()))
                    .filter(row -> userId == null || userId.equals(row.getRequestedBy())).toList();
        }

        @Override
        public ApprovalRow selectById(String tenantId, String id) {
            ApprovalRow row = byId.poll();
            return row != null && tenantId.equals(row.getTenantKey()) ? row : null;
        }

        @Override
        public int expireOverdue(String tenantId, LocalDateTime now) {
            assertThat(tenantId).isEqualTo(TENANT);
            this.expiredOverdueAt = now;
            return 0;
        }

        @Override
        public int expireOne(String tenantId, String id, LocalDateTime now) {
            expiredOne.add(id);
            return 1;
        }

        @Override
        public int approve(String tenantId, String id, String approver, String comment, LocalDateTime now) {
            approved.add(comment);
            return 1;
        }

        @Override
        public int reject(String tenantId, String id, String approver, String comment, LocalDateTime now) {
            rejected.add(comment);
            return 1;
        }
    }
}
