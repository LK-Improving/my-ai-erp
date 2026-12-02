package com.ainativeerp.service.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.service.tool.ToolExecutionRuntime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

@EnabledIfEnvironmentVariable(named = "ERP_S7_PURCHASE_ISOLATED_TEST_PORT", matches = "[0-9]{4,5}")
@SpringBootTest(properties = {
        "spring.profiles.active=postgres,sales-pilot,master-data-pilot,purchase-draft-pilot",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:${ERP_S7_PURCHASE_ISOLATED_TEST_PORT}/s7_purchase?currentSchema=erp",
        "spring.datasource.username=s7_purchase",
        "spring.datasource.password=synthetic-local-only",
        "erp.sales-pilot.jwt-secret=synthetic-pilot-jwt-secret-32bytes!",
        "erp.sales-pilot.jwt-issuer=test-issuer",
        "erp.sales-pilot.jwt-audience=test-audience",
        "erp.sales-pilot.allowed-identities=p7-maker@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa,p7-reviewer@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa,p7-outsider@bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
})
class PurchaseDraftPostgresTest {
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String OTHER = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final String SUPPLIER = "cccccccc-0000-0000-0000-000000000001";
    private static final String PRODUCT = "cccccccc-0000-0000-0000-000000000002";
    private static final ToolIdentity MAKER = new ToolIdentity("p7-maker", TENANT, "purchase", List.of(), "cccccccc-0000-0000-0000-000000000003");
    private static final ToolIdentity REVIEWER = new ToolIdentity("p7-reviewer", TENANT, "purchase", List.of());
    private static final ToolIdentity OUTSIDER = new ToolIdentity("p7-outsider", OTHER, "purchase", List.of());

    @Autowired JdbcTemplate db;
    @Autowired PurchaseDraftService drafts;
    @Autowired ToolExecutionRuntime runtime;

    @Test
    void purchaseDraftRemainsIsolatedAndOnlyOneDraftOrderCommits() throws Exception {
        account("p7-maker", TENANT);
        account("p7-reviewer", TENANT);
        account("p7-outsider", OTHER);
        db.update("""
                INSERT INTO erp."Suppliers" ("Id","CreatedAt","SupplierCode","SupplierName","ContactPerson","ContactPhone","ContactEmail","Address","TaxNumber","BankAccount","BankName","CreditLimit","PaymentTerms","Level","Status","IsDeleted")
                VALUES (?::uuid, now(), 'P7-SUP', '华北合成供应商', '', '', '', '', '', '', '', 0, 0, 0, 0, false)
                """, SUPPLIER);
        db.update("""
                INSERT INTO erp."Products" ("Id","CostPrice","CreatedAt","IsActive","IsDeleted","LeadTimeDays","MinPrice","ProductCode","ProductName","SafetyStockLevel","StandardPrice","TenantId","Weight","Unit")
                VALUES (?::uuid, 10, now(), true, false, 0, 0, 'P7-P', '合成采购件', 0, 15, ?::uuid, 0, '箱')
                """, PRODUCT, TENANT);

        var params = Map.<String, Object>of("supplierId", SUPPLIER, "items", List.of(Map.of(
                "productId", PRODUCT, "quantity", 4, "unitPrice", "25.50")));
        assertThat(runtime.execute(PurchaseDraftService.TOOL, params, MAKER).errorCode()).isEqualTo("TOOL_NOT_OPEN");
        assertThat(runtime.executeFromChat(PurchaseDraftService.TOOL, params, OUTSIDER).success()).isFalse();

        String id;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> runtime.executeFromChat(PurchaseDraftService.TOOL, params, MAKER));
            var replay = pool.submit(() -> runtime.executeFromChat(PurchaseDraftService.TOOL, params, MAKER));
            assertThat(first.get().success()).isTrue();
            assertThat(first.get().data()).isEqualTo(replay.get().data());
            id = (String) ((Map<?, ?>) first.get().data()).get("proposalId");
        }
        assertThat(drafts.list(MAKER)).singleElement().satisfies(row -> {
            assertThat(row.payload().supplierName()).isEqualTo("华北合成供应商");
            assertThat(row.payload().items().getFirst().unit()).isEqualTo("箱");
        });

        var secondReq = new ToolIdentity(MAKER.userId(), TENANT, "purchase", List.of(), "cccccccc-0000-0000-0000-000000000004");
        String secondId = drafts.propose(secondReq, params);
        assertThat(secondId).isNotEqualTo(id);
        var nullParamReq = new ToolIdentity(MAKER.userId(), TENANT, "purchase", List.of(), "cccccccc-0000-0000-0000-000000000005");
        assertThat(runtime.executeFromChat(PurchaseDraftService.TOOL, null, nullParamReq).errorCode()).isEqualTo("INVALID_ARGUMENT");

        // 未确认提案过期后，审批人与申请人调用 decide 均返回 404
        db.update("UPDATE erp.\"PurchaseDraftProposals\" SET \"ExpiresAt\" = clock_timestamp() - interval '1 minute' WHERE \"Id\" = ?::uuid", secondId);
        assertThatThrownBy(() -> drafts.decide(REVIEWER, secondId, true))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> drafts.decide(MAKER, secondId, true))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));

        assertThat(drafts.list(REVIEWER)).isEmpty();
        assertThat(drafts.confirm(MAKER, id).status()).isEqualTo("pending");
        assertThatThrownBy(() -> drafts.decide(MAKER, id, true))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> drafts.decide(OUTSIDER, id, true))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));

        // 商品计量单位变更拒绝执行
        db.update("UPDATE erp.\"Products\" SET \"Unit\" = '吨' WHERE \"Id\" = ?::uuid", PRODUCT);
        assertThatThrownBy(() -> drafts.decide(REVIEWER, id, true)).hasMessageContaining("计量单位已变更");
        assertThat(orderCount()).isZero();
        db.update("UPDATE erp.\"Products\" SET \"Unit\" = '箱' WHERE \"Id\" = ?::uuid", PRODUCT);

        // 回执写入失败时，采购订单同事务回滚
        db.execute("ALTER TABLE erp.\"PurchaseDraftProposals\" ADD CONSTRAINT p7_fail_receipt CHECK (\"OrderId\" IS NULL)");
        assertThatThrownBy(() -> drafts.decide(REVIEWER, id, true))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(orderCount()).isZero();
        db.execute("ALTER TABLE erp.\"PurchaseDraftProposals\" DROP CONSTRAINT p7_fail_receipt");

        // 并发双批只创建 1 条 Draft（Status=0）采购订单
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> drafts.decide(REVIEWER, id, true));
            var b = pool.submit(() -> drafts.decide(REVIEWER, id, true));
            assertThat(a.get().orderId()).isEqualTo(b.get().orderId());
            assertThat(a.get().status()).isEqualTo("executed");
        }
        assertThat(orderCount()).isEqualTo(1);
        assertThat(db.queryForObject("SELECT \"Status\" FROM erp.\"PurchaseOrders\" WHERE \"SupplierId\" = ?::uuid", Integer.class, SUPPLIER)).isZero();
        assertThat(db.queryForObject("SELECT \"TotalAmount\" FROM erp.\"PurchaseOrders\" WHERE \"SupplierId\" = ?::uuid", BigDecimal.class, SUPPLIER))
                .isEqualByComparingTo("102.00");
    }

    private int orderCount() {
        return db.queryForObject("SELECT count(*) FROM erp.\"PurchaseOrders\" WHERE \"SupplierId\" = ?::uuid", Integer.class, SUPPLIER);
    }

    private void account(String user, String tenant) {
        db.update("""
                INSERT INTO erp."LoginAccounts" ("Id","Username","PasswordHash","DisplayName","Role","TenantId","IsDeleted")
                VALUES (gen_random_uuid(), ?, 'not-a-login-password', ?, 'purchase', ?::uuid, false)
                """, user, user, tenant);
    }
}
