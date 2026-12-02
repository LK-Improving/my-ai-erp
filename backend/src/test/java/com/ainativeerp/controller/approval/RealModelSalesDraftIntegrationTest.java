package com.ainativeerp.controller.approval;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.auth.LoginService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * S7 真实大模型（DeepSeek）+ 隔离 PostgreSQL 端到端联调测试。
 * 默认跳过，不阻塞离线构建；通过 -Ds7.real.postgres.port=15437 且设置 DEEPSEEK_API_KEY 显式启用。
 */
@EnabledIfSystemProperty(named = "s7.real.postgres.port", matches = "[0-9]{4,5}")
@EnabledIfEnvironmentVariable(named = "DEEPSEEK_API_KEY", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.profiles.active=postgres,sales-pilot,master-data-pilot,sales-draft-pilot",
        "spring.datasource.username=s7_isolated",
        "spring.datasource.password=synthetic-local-only",
        "erp.sales-pilot.jwt-secret=synthetic-pilot-jwt-secret-32bytes!",
        "erp.sales-pilot.jwt-issuer=test-issuer",
        "erp.sales-pilot.jwt-audience=test-audience",
        "erp.sales-pilot.allowed-identities=s7-llm-maker@11111111-1111-1111-1111-111111111111,s7-llm-reviewer@11111111-1111-1111-1111-111111111111,s7-llm-outsider@22222222-2222-2222-2222-222222222222"
})
class RealModelSalesDraftIntegrationTest {

    private static final String TENANT_A = "11111111-1111-1111-1111-111111111111";
    private static final String TENANT_B = "22222222-2222-2222-2222-222222222222";
    private static final String CUSTOMER_ID = "11111111-0000-0000-0000-000000000001";
    private static final String PRODUCT_ID = "11111111-0000-0000-0000-000000000002";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private JdbcTemplate db;

    @DynamicPropertySource
    static void postgresPort(DynamicPropertyRegistry registry) {
        String port = System.getProperty("s7.real.postgres.port");
        if (port != null && !port.isBlank()) {
            registry.add("spring.datasource.url",
                    () -> "jdbc:postgresql://127.0.0.1:" + port + "/s7_isolated?currentSchema=erp");
        }
    }

    @BeforeEach
    void seedSyntheticTenantData() {
        cleanupSyntheticTenantData();

        insertAccount("s7-llm-maker", TENANT_A, "sales");
        insertAccount("s7-llm-reviewer", TENANT_A, "sales");
        insertAccount("s7-llm-outsider", TENANT_B, "sales");
        db.update("""
                INSERT INTO erp."Customers" ("Id","CreatedAt","CreditLimit","CurrentBalance","CustomerCode","CustomerName","IsDeleted","Level","Status","TenantId")
                VALUES (?::uuid, now(), 0, 0, 'S7-LLM-C', '华东实测客户有限公司', false, 0, 0, ?::uuid)
                """, CUSTOMER_ID, TENANT_A);
        db.update("""
                INSERT INTO erp."Products" ("Id","CostPrice","CreatedAt","IsActive","IsDeleted","LeadTimeDays","MinPrice","ProductCode","ProductName","SafetyStockLevel","StandardPrice","TenantId","Weight","Unit")
                VALUES (?::uuid, 80.00, now(), true, false, 0, 0, 'S7-LLM-P', '工业精密阀门A型', 0, 125.50, ?::uuid, 0, '件')
                """, PRODUCT_ID, TENANT_A);
    }

    @AfterEach
    void cleanupSyntheticTenantData() {
        db.update("DELETE FROM erp.\"SalesDraftProposals\" WHERE \"TenantId\" IN (?::uuid, ?::uuid)", TENANT_A, TENANT_B);
        db.update("DELETE FROM erp.\"SalesOrderItems\" WHERE \"SalesOrderId\" IN (SELECT \"Id\" FROM erp.\"SalesOrders\" WHERE \"TenantId\" = ?::uuid)", TENANT_A);
        db.update("DELETE FROM erp.\"SalesOrders\" WHERE \"TenantId\" = ?::uuid", TENANT_A);
        db.update("DELETE FROM erp.\"ConversationMessages\" WHERE \"ConversationId\" IN (SELECT \"ConversationId\" FROM erp.\"ConversationSessions\" WHERE \"TenantId\" IN (?, ?))", TENANT_A, TENANT_B);
        db.update("DELETE FROM erp.\"ConversationSessions\" WHERE \"TenantId\" IN (?, ?)", TENANT_A, TENANT_B);
        db.update("DELETE FROM erp.\"Products\" WHERE \"Id\" = ?::uuid", PRODUCT_ID);
        db.update("DELETE FROM erp.\"Customers\" WHERE \"Id\" = ?::uuid", CUSTOMER_ID);
        db.update("DELETE FROM erp.\"LoginAccounts\" WHERE \"Username\" IN ('s7-llm-maker', 's7-llm-reviewer', 's7-llm-outsider')");
    }

    @Test
    void realDeepSeekEndToEndSalesDraftProposalConfirmApproveAndReject() throws Exception {
        String makerToken = token("s7-llm-maker", TENANT_A, "sales");
        String reviewerToken = token("s7-llm-reviewer", TENANT_A, "sales");
        String outsiderToken = token("s7-llm-outsider", TENANT_B, "sales");

        // 1. 聊天模型健康检查就绪且不泄露密钥
        ResponseEntity<String> health = exchange(HttpMethod.GET, "/api/chat/health", makerToken, null);
        assertThat(health.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode healthJson = JSON.readTree(health.getBody());
        assertThat(healthJson.get("configOk").asBoolean()).isTrue();
        assertThat(health.getBody()).doesNotContain("sk-");

        // 2. 缺少必要单价时，真实模型不得盲猜价格创建提案
        String missingPriceReqId = UUID.randomUUID().toString();
        ResponseEntity<String> clarifyResp = exchange(
                HttpMethod.POST,
                "/api/chat/send",
                makerToken,
                JSON.writeValueAsString(Map.of(
                        "requestId", missingPriceReqId,
                        "message", "请帮我给客户 " + CUSTOMER_ID + " 创建销售草稿，商品 " + PRODUCT_ID + "，数量 3 件，先不要猜单价，我还没定价格。")));
        assertThat(clarifyResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(clarifyResp.getBody()).get("success").asBoolean()).isTrue();
        assertThat(listDrafts(makerToken)).isEmpty();
        assertThat(orderCount()).isZero();

        // 3. 非流式聊天：提供完整信息，真实模型调用 create_sales_order 生成提案
        String createReqId = UUID.randomUUID().toString();
        String createBody = JSON.writeValueAsString(Map.of(
                "requestId", createReqId,
                "message", "请立即调用 create_sales_order 工具为我生成一笔销售草稿提案：客户ID是 " + CUSTOMER_ID
                        + "，商品ID是 " + PRODUCT_ID + "，数量 3，单价 125.50（请严格按两位小数字符串 \"125.50\" 传入）。"));
        ResponseEntity<String> sendResp = exchange(HttpMethod.POST, "/api/chat/send", makerToken, createBody);
        assertThat(sendResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode sendJson = JSON.readTree(sendResp.getBody());
        assertThat(sendJson.get("success").asBoolean()).isTrue();
        assertThat(sendJson.get("message").asText()).isNotBlank();

        JsonNode makerDrafts = listDrafts(makerToken);
        assertThat(makerDrafts).hasSize(1);
        JsonNode firstDraft = makerDrafts.get(0);
        String proposalId = firstDraft.get("id").asText();
        assertThat(firstDraft.get("status").asText()).isEqualTo("proposed");
        assertThat(firstDraft.get("requester").asText()).isEqualTo("s7-llm-maker");
        assertThat(firstDraft.get("canConfirm").asBoolean()).isTrue();
        assertThat(firstDraft.get("canDecide").asBoolean()).isFalse();
        assertThat(firstDraft.at("/payload/customerId").asText()).isEqualTo(CUSTOMER_ID);
        assertThat(firstDraft.at("/payload/customerName").asText()).isEqualTo("华东实测客户有限公司");
        assertThat(firstDraft.at("/payload/items/0/productId").asText()).isEqualTo(PRODUCT_ID);
        assertThat(firstDraft.at("/payload/items/0/unit").asText()).isEqualTo("件");
        assertThat(firstDraft.at("/payload/items/0/quantity").asInt()).isEqualTo(3);
        assertThat(firstDraft.at("/payload/items/0/unitPrice").asText()).isEqualTo("125.50");
        assertThat(orderCount()).isZero();

        // 4. 同一 requestId 重放聊天请求，提案保持 1 条不重复
        ResponseEntity<String> replayResp = exchange(HttpMethod.POST, "/api/chat/send", makerToken, createBody);
        assertThat(replayResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listDrafts(makerToken)).hasSize(1);

        // 5. 确认前，另一位授权人不可见也不能审批；普通工具网关直调仍拒绝
        assertThat(listDrafts(reviewerToken)).isEmpty();
        assertThat(exchange(HttpMethod.POST, "/api/approval/sales-drafts/" + proposalId + "/approve", reviewerToken, null)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ResponseEntity<String> gatewayResp = exchange(
                HttpMethod.POST,
                "/api/tool-gateway/execute",
                makerToken,
                JSON.writeValueAsString(Map.of(
                        "toolName", "create_sales_order",
                        "parameters", Map.of("customerId", CUSTOMER_ID, "items", List.of(
                                Map.of("productId", PRODUCT_ID, "quantity", 1, "unitPrice", "10.00"))))));
        assertThat(gatewayResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(gatewayResp.getBody()).get("errorCode").asText()).isEqualTo("TOOL_NOT_OPEN");

        // 6. 申请人确认 -> 自批 403 -> 跨租户不可见/404 -> 另一位同租户授权人批准并同事务建单
        ResponseEntity<String> confirmResp = exchange(
                HttpMethod.POST, "/api/approval/sales-drafts/" + proposalId + "/confirm", makerToken, null);
        assertThat(confirmResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(confirmResp.getBody()).at("/data/status").asText()).isEqualTo("pending");

        assertThat(exchange(HttpMethod.POST, "/api/approval/sales-drafts/" + proposalId + "/approve", makerToken, null)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(listDrafts(outsiderToken)).isEmpty();
        assertThat(exchange(HttpMethod.POST, "/api/approval/sales-drafts/" + proposalId + "/approve", outsiderToken, null)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        JsonNode reviewerPending = listDrafts(reviewerToken);
        assertThat(reviewerPending).hasSize(1);
        assertThat(reviewerPending.get(0).get("canDecide").asBoolean()).isTrue();

        ResponseEntity<String> approveResp = exchange(
                HttpMethod.POST, "/api/approval/sales-drafts/" + proposalId + "/approve", reviewerToken, null);
        assertThat(approveResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode approvedData = JSON.readTree(approveResp.getBody()).get("data");
        assertThat(approvedData.get("status").asText()).isEqualTo("executed");
        String orderId = approvedData.get("orderId").asText();
        String orderNumber = approvedData.get("orderNumber").asText();
        assertThat(orderId).isNotBlank();
        assertThat(orderNumber).isNotBlank();

        // 重复批准返回同一回执且不重复建单
        ResponseEntity<String> approveAgain = exchange(
                HttpMethod.POST, "/api/approval/sales-drafts/" + proposalId + "/approve", reviewerToken, null);
        assertThat(approveAgain.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(approveAgain.getBody()).at("/data/orderId").asText()).isEqualTo(orderId);
        assertThat(orderCount()).isEqualTo(1);
        assertThat(db.queryForObject(
                "SELECT \"Status\" FROM erp.\"SalesOrders\" WHERE \"Id\" = ?::uuid", Integer.class, orderId)).isZero();
        assertThat(db.queryForObject(
                "SELECT \"TotalAmount\" FROM erp.\"SalesOrders\" WHERE \"Id\" = ?::uuid", BigDecimal.class, orderId))
                .isEqualByComparingTo("376.50");

        // 通过销售订单列表 API 可查到刚生成的草稿订单
        ResponseEntity<String> salesOrders = exchange(HttpMethod.GET, "/api/SalesOrder?page=1&pageSize=20", makerToken, null);
        assertThat(salesOrders.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(salesOrders.getBody()).contains(orderNumber);

        // 7. SSE 流式聊天触发第二笔提案 -> 确认 -> 拒绝（不建单）
        String streamReqId = UUID.randomUUID().toString();
        String streamBody = JSON.writeValueAsString(Map.of(
                "requestId", streamReqId,
                "message", "请立即调用 create_sales_order 工具生成销售草稿提案：客户ID " + CUSTOMER_ID
                        + "，商品ID " + PRODUCT_ID + "，数量 2，单价 \"88.00\"。"));
        ResponseEntity<String> streamResp = exchange(HttpMethod.POST, "/api/chat/stream", makerToken, streamBody);
        assertThat(streamResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(streamResp.getBody())
                .contains("\"type\":\"meta\"")
                .contains("\"type\":\"content\"")
                .contains("\"type\":\"done\"");

        JsonNode allDrafts = listDrafts(makerToken);
        assertThat(allDrafts).hasSize(2);
        String secondId = null;
        for (JsonNode row : allDrafts) {
            if (!proposalId.equals(row.get("id").asText())) {
                secondId = row.get("id").asText();
                assertThat(row.get("status").asText()).isEqualTo("proposed");
                assertThat(row.at("/payload/items/0/quantity").asInt()).isEqualTo(2);
                assertThat(row.at("/payload/items/0/unitPrice").asText()).isEqualTo("88.00");
            }
        }
        assertThat(secondId).isNotBlank();

        assertThat(exchange(HttpMethod.POST, "/api/approval/sales-drafts/" + secondId + "/confirm", makerToken, null)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<String> rejectResp = exchange(
                HttpMethod.POST, "/api/approval/sales-drafts/" + secondId + "/reject", reviewerToken, null);
        assertThat(rejectResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode rejectedData = JSON.readTree(rejectResp.getBody()).get("data");
        assertThat(rejectedData.get("status").asText()).isEqualTo("rejected");
        assertThat(rejectedData.get("orderId").isNull()).isTrue();
        assertThat(orderCount()).isEqualTo(1);
    }

    private JsonNode listDrafts(String token) throws Exception {
        ResponseEntity<String> response = exchange(HttpMethod.GET, "/api/approval/sales-drafts", token, null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return JSON.readTree(response.getBody()).get("data");
    }

    private int orderCount() {
        return db.queryForObject("SELECT count(*) FROM erp.\"SalesOrders\" WHERE \"TenantId\" = ?::uuid", Integer.class, TENANT_A);
    }

    private void insertAccount(String username, String tenantId, String role) {
        db.update("""
                INSERT INTO erp."LoginAccounts" ("Id","Username","PasswordHash","DisplayName","Role","TenantId","IsDeleted")
                VALUES (gen_random_uuid(), ?, 'not-a-login-password', ?, ?, ?::uuid, false)
                """, username, username, role, tenantId);
    }

    private ResponseEntity<String> exchange(HttpMethod method, String path, String token, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
    }

    private static String token(String username, String tenantId, String role) throws Exception {
        var claims = new JWTClaimsSet.Builder()
                .issuer("test-issuer")
                .audience("test-audience")
                .claim(PilotSubject.NAMESPACED_NAME, username)
                .claim("TenantId", tenantId)
                .claim(LoginService.ROLE_CLAIM, role)
                .expirationTime(Date.from(Instant.now().plusSeconds(600)));
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        jwt.sign(new MACSigner("synthetic-pilot-jwt-secret-32bytes!"));
        return jwt.serialize();
    }
}
