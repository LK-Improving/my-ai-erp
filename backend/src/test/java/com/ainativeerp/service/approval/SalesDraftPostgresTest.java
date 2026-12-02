package com.ainativeerp.service.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

@EnabledIfEnvironmentVariable(named = "ERP_S7_ISOLATED_TEST_PORT", matches = "[0-9]{4,5}")
@SpringBootTest(properties = {
        "spring.profiles.active=postgres,sales-pilot,master-data-pilot,sales-draft-pilot",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:${ERP_S7_ISOLATED_TEST_PORT}/s7_isolated?currentSchema=erp",
        "spring.datasource.username=s7_isolated",
        "spring.datasource.password=synthetic-local-only",
        "erp.sales-pilot.jwt-secret=synthetic-pilot-jwt-secret-32bytes!",
        "erp.sales-pilot.jwt-issuer=test-issuer", "erp.sales-pilot.jwt-audience=test-audience",
        "erp.sales-pilot.allowed-identities=s7-maker@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa,s7-reviewer@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa,s7-outsider@bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
})
class SalesDraftPostgresTest {
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String OTHER = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final String CUSTOMER = "aaaaaaaa-0000-0000-0000-000000000001";
    private static final String PRODUCT = "aaaaaaaa-0000-0000-0000-000000000002";
    private static final ToolIdentity MAKER = new ToolIdentity("s7-maker", TENANT, "sales", List.of(), "aaaaaaaa-0000-0000-0000-000000000003");
    private static final ToolIdentity REVIEWER = new ToolIdentity("s7-reviewer", TENANT, "sales", List.of());
    private static final ToolIdentity OUTSIDER = new ToolIdentity("s7-outsider", OTHER, "sales", List.of());

    @Autowired JdbcTemplate db;
    @Autowired SalesDraftService drafts;
    @Autowired ToolExecutionRuntime runtime;

    @Test
    void draftRemainsIsolatedAndOnlyOneOrderAndReceiptCommit() throws Exception {
        account("s7-maker", TENANT);
        account("s7-reviewer", TENANT);
        account("s7-outsider", OTHER);
        db.update("""
                INSERT INTO erp."Customers" ("Id","CreatedAt","CreditLimit","CurrentBalance","CustomerCode","CustomerName","IsDeleted","Level","Status","TenantId")
                VALUES (?::uuid, now(), 0, 0, 'S7-C', 'Synthetic customer', false, 0, 0, ?::uuid)
                """, CUSTOMER, TENANT);
        db.update("""
                INSERT INTO erp."Products" ("Id","CostPrice","CreatedAt","IsActive","IsDeleted","LeadTimeDays","MinPrice","ProductCode","ProductName","SafetyStockLevel","StandardPrice","TenantId","Weight","Unit")
                VALUES (?::uuid, 1, now(), true, false, 0, 0, 'S7-P', 'Synthetic product', 0, 1, ?::uuid, 0, 'kg')
                """, PRODUCT, TENANT);
        var params = Map.<String, Object>of("customerId", CUSTOMER, "items", List.of(Map.of(
                "productId", PRODUCT, "quantity", 2, "unitPrice", "10.25")));
        assertThat(runtime.execute(SalesDraftService.TOOL, params, MAKER).errorCode()).isEqualTo("TOOL_NOT_OPEN");
        assertThat(runtime.executeFromChat(SalesDraftService.TOOL, params, OUTSIDER).success()).isFalse();
        String id;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> runtime.executeFromChat(SalesDraftService.TOOL, params, MAKER));
            var replay = pool.submit(() -> runtime.executeFromChat(SalesDraftService.TOOL, params, MAKER));
            assertThat(first.get().success()).isTrue();
            assertThat(first.get().data()).isEqualTo(replay.get().data());
            id = (String) ((Map<?, ?>) first.get().data()).get("proposalId");
        }
        assertThat(drafts.list(MAKER)).singleElement().satisfies(row ->
                assertThat(row.payload().items().getFirst().unit()).isEqualTo("kg"));
        var newRequest = new ToolIdentity(MAKER.userId(), TENANT, "sales", List.of(), "aaaaaaaa-0000-0000-0000-000000000004");
        String secondId = drafts.propose(newRequest, params);
        assertThat(secondId).isNotEqualTo(id);
        var nullParamRequest = new ToolIdentity(MAKER.userId(), TENANT, "sales", List.of(), "aaaaaaaa-0000-0000-0000-000000000005");
        assertThat(runtime.executeFromChat(SalesDraftService.TOOL, null, nullParamRequest).errorCode()).isEqualTo("INVALID_ARGUMENT");
        db.update("UPDATE erp.\"SalesDraftProposals\" SET \"ExpiresAt\" = clock_timestamp() - interval '1 minute' WHERE \"Id\" = ?::uuid", secondId);
        assertThatThrownBy(() -> drafts.decide(REVIEWER, secondId, true))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> drafts.decide(MAKER, secondId, true))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(drafts.list(REVIEWER)).isEmpty();
        assertThatThrownBy(() -> drafts.decide(REVIEWER, id, true)).isInstanceOf(ResponseStatusException.class);
        assertThat(orderCount()).isZero();
        assertThat(drafts.confirm(MAKER, id).status()).isEqualTo("pending");
        assertThatThrownBy(() -> drafts.decide(MAKER, id, true)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> drafts.decide(OUTSIDER, id, true)).isInstanceOf(ResponseStatusException.class);
        assertThat(orderCount()).isZero();
        db.update("UPDATE erp.\"Products\" SET \"IsActive\" = false WHERE \"Id\" = ?::uuid", PRODUCT);
        assertThatThrownBy(() -> drafts.decide(REVIEWER, id, true)).isInstanceOf(ResponseStatusException.class);
        assertThat(drafts.list(REVIEWER)).singleElement().extracting(SalesDraftService.View::status).isEqualTo("pending");
        db.update("UPDATE erp.\"Products\" SET \"IsActive\" = true WHERE \"Id\" = ?::uuid", PRODUCT);
        db.update("UPDATE erp.\"Products\" SET \"Unit\" = 't' WHERE \"Id\" = ?::uuid", PRODUCT);
        assertThatThrownBy(() -> drafts.decide(REVIEWER, id, true)).hasMessageContaining("计量单位已变更");
        assertThat(orderCount()).isZero();
        db.update("UPDATE erp.\"Products\" SET \"Unit\" = 'kg' WHERE \"Id\" = ?::uuid", PRODUCT);
        db.execute("""
                ALTER TABLE erp."SalesDraftProposals" ADD CONSTRAINT s7_synthetic_fail_receipt CHECK ("OrderId" IS NULL)
                """);
        assertThatThrownBy(() -> drafts.decide(REVIEWER, id, true))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(orderCount()).isZero();
        assertThat(drafts.list(REVIEWER)).singleElement().extracting(SalesDraftService.View::status).isEqualTo("pending");
        db.execute("ALTER TABLE erp.\"SalesDraftProposals\" DROP CONSTRAINT s7_synthetic_fail_receipt");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> drafts.decide(REVIEWER, id, true));
            var b = pool.submit(() -> drafts.decide(REVIEWER, id, true));
            assertThat(a.get().orderId()).isEqualTo(b.get().orderId());
            assertThat(a.get().status()).isEqualTo("executed");
        }
        assertThat(orderCount()).isEqualTo(1);
        assertThat(db.queryForObject("SELECT \"Status\" FROM erp.\"SalesOrders\" WHERE \"CustomerId\" = ?::uuid", Integer.class, CUSTOMER)).isZero();
        assertThat(db.queryForObject("SELECT \"TotalAmount\" FROM erp.\"SalesOrders\" WHERE \"CustomerId\" = ?::uuid", java.math.BigDecimal.class, CUSTOMER)).isEqualByComparingTo("20.50");
    }

    private int orderCount() {
        return db.queryForObject("SELECT count(*) FROM erp.\"SalesOrders\" WHERE \"CustomerId\" = ?::uuid", Integer.class, CUSTOMER);
    }

    private void account(String user, String tenant) {
        db.update("""
                INSERT INTO erp."LoginAccounts" ("Id","Username","PasswordHash","DisplayName","Role","TenantId","IsDeleted")
                VALUES (gen_random_uuid(), ?, 'not-a-login-password', ?, 'sales', ?::uuid, false)
                """, user, user, tenant);
    }
}
