package com.ainativeerp.controller.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import com.ainativeerp.mapper.chat.ToolQueryMapper;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.auth.LoginService;
import com.ainativeerp.service.tool.ReadOnlyToolHandler;
import com.ainativeerp.service.tool.ToolExecutionRuntime;
import com.ainativeerp.service.tool.ToolPermissionGuard;
import com.ainativeerp.service.tool.ToolRegistry;
import com.ainativeerp.service.tool.ToolResults;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * 验证两个租户令牌通过工具网关执行只读工具时严格隔离，且请求体与 parameters 中的 tenantId / userId 均无效。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.profiles.active=postgres,sales-pilot",
        "spring.flyway.enabled=false",
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/erp?connectTimeout=1",
        "spring.datasource.username=skeleton",
        "spring.datasource.password=skeleton",
        "erp.sales-pilot.jwt-secret=synthetic-pilot-jwt-secret-32bytes!",
        "erp.sales-pilot.jwt-issuer=test-issuer",
        "erp.sales-pilot.jwt-audience=test-audience",
        "erp.sales-pilot.allowed-identities=user.a@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa,user.b@bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
})
class ToolTenantIsolationTest {

    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final String ISSUER = "test-issuer";
    private static final String AUDIENCE = "test-audience";
    private static final String TENANT_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String TENANT_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";

    @Autowired
    private TestRestTemplate rest;

    @MockitoBean
    private ToolQueryMapper toolQueryMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        reset(toolQueryMapper);
        when(toolQueryMapper.salesOrders(eq(TENANT_A), any(), any(), any(), any(), any(), anyInt()))
                .thenReturn(List.of(Map.of("orderNumber", "SO-A-001", "customerName", "租户A客户")));
        when(toolQueryMapper.salesOrders(eq(TENANT_B), any(), any(), any(), any(), any(), anyInt()))
                .thenReturn(List.of(Map.of("orderNumber", "SO-B-001", "customerName", "租户B客户")));

        when(toolQueryMapper.customers(eq(TENANT_A), any(), anyInt()))
                .thenReturn(List.of(Map.of("customerCode", "CA-001", "customerName", "租户A客户")));
        when(toolQueryMapper.customers(eq(TENANT_B), any(), anyInt()))
                .thenReturn(List.of(Map.of("customerCode", "CB-001", "customerName", "租户B客户")));

        String customerIdA = "11111111-1111-1111-1111-111111111111";
        when(toolQueryMapper.customerById(eq(TENANT_A), eq(customerIdA)))
                .thenReturn(Map.of("customerCode", "CA-001", "customerName", "租户A专属客户"));
        when(toolQueryMapper.customerById(eq(TENANT_B), eq(customerIdA))).thenReturn(null);

        when(toolQueryMapper.inventory(eq(TENANT_A), isNull(), isNull(), anyBoolean(), anyInt()))
                .thenReturn(List.of(Map.of("productName", "租户A物料", "quantityAvailable", 12)));
        when(toolQueryMapper.inventory(eq(TENANT_B), isNull(), isNull(), anyBoolean(), anyInt()))
                .thenReturn(List.of(Map.of("productName", "租户B物料", "quantityAvailable", 99)));
    }

    @Test
    void salesOrderToolOnlySeesTokenTenantEvenWhenBodySpoofsOtherTenant() throws Exception {
        JsonNode responseA = execute(
                token("user.a", TENANT_A),
                "query_sales_order",
                Map.of("tenantId", TENANT_B, "TenantId", TENANT_B),
                "user.b",
                TENANT_B);
        JsonNode responseB = execute(
                token("user.b", TENANT_B),
                "query_sales_order",
                Map.of("tenantId", TENANT_A),
                "user.a",
                TENANT_A);

        assertThat(responseA.get("success").asBoolean()).isTrue();
        assertThat(responseA.get("data")).hasSize(1);
        assertThat(responseA.get("data").get(0).get("orderNumber").asText()).isEqualTo("SO-A-001");

        assertThat(responseB.get("success").asBoolean()).isTrue();
        assertThat(responseB.get("data")).hasSize(1);
        assertThat(responseB.get("data").get(0).get("orderNumber").asText()).isEqualTo("SO-B-001");
    }

    @Test
    void customerAndInventoryToolsAreIsolatedByTokenTenant() throws Exception {
        JsonNode customerA = execute(token("user.a", TENANT_A), "query_customer", Map.of(), null, TENANT_B);
        JsonNode customerB = execute(token("user.b", TENANT_B), "query_customer", Map.of(), null, TENANT_A);

        assertThat(customerA.get("data").get(0).get("customerCode").asText()).isEqualTo("CA-001");
        assertThat(customerB.get("data").get(0).get("customerCode").asText()).isEqualTo("CB-001");

        JsonNode inventoryA = execute(token("user.a", TENANT_A), "query_inventory", Map.of(), null, TENANT_B);
        JsonNode inventoryB = execute(token("user.b", TENANT_B), "query_inventory", Map.of(), null, TENANT_A);

        assertThat(inventoryA.get("data").get(0).get("productName").asText()).isEqualTo("租户A物料");
        assertThat(inventoryB.get("data").get(0).get("productName").asText()).isEqualTo("租户B物料");

        String customerIdA = "11111111-1111-1111-1111-111111111111";
        JsonNode byIdA = execute(
                token("user.a", TENANT_A), "query_customer", Map.of("customerId", customerIdA), null, TENANT_B);
        JsonNode byIdB = execute(
                token("user.b", TENANT_B), "query_customer", Map.of("customerId", customerIdA), null, TENANT_A);

        assertThat(byIdA.get("data").get("customerCode").asText()).isEqualTo("CA-001");
        assertThat(byIdB.get("data").isNull()).isTrue();
    }

    @Test
    void queryDataToolRespectsTokenTenantAndHandlesCompoundQueryTypes() throws Exception {
        JsonNode salesA = execute(
                token("user.a", TENANT_A), "query_data", Map.of("queryType", "销售", "tenantId", TENANT_B), null, TENANT_B);
        JsonNode salesB = execute(
                token("user.b", TENANT_B), "query_data", Map.of("queryType", "销售", "tenantId", TENANT_A), null, TENANT_A);
        assertThat(salesA.get("data").get(0).get("orderNumber").asText()).isEqualTo("SO-A-001");
        assertThat(salesB.get("data").get(0).get("orderNumber").asText()).isEqualTo("SO-B-001");

        JsonNode compound = execute(
                token("user.a", TENANT_A), "query_data", Map.of("queryType", "供应商产品"), null, TENANT_B);
        assertThat(compound.get("success").asBoolean()).isTrue();
        assertThat(compound.get("data").get(0).get("productName").asText()).isEqualTo("租户A物料");
    }

    @Test
    void compoundQueryTypeWithoutValidTenantStillReturnsInvalidArgument() {
        var handler = new com.ainativeerp.service.tool.handler.QueryDataToolHandler(toolQueryMapper);
        ToolResult result = handler.execute(
                Map.of("queryType", "供应商产品"),
                new ToolIdentity("u", "not-a-uuid", "admin", List.of("*")),
                "trace123");

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_ARGUMENT");
    }

    @Test
    void demoTenantFallsBackToNilUuidWithoutSeeingRealTenantData() {
        when(toolQueryMapper.inventory(
                eq("00000000-0000-0000-0000-000000000000"), isNull(), isNull(), anyBoolean(), anyInt()))
                .thenReturn(List.of(Map.of("productName", "共享演示物料")));

        var handler = new com.ainativeerp.service.tool.handler.QueryInventoryToolHandler(toolQueryMapper);
        ToolResult result = handler.execute(
                Map.of(),
                new ToolIdentity("demo-user", "demo-tenant", "admin", List.of("*")),
                "trace456");

        assertThat(result.success()).isTrue();
        assertThat(result.data().toString()).contains("共享演示物料").doesNotContain("租户A物料");
    }

    @Test
    void runtimeStripsTenantIdAndUserIdFromParametersBeforeCallingHandler() {
        AtomicReference<Map<String, Object>> observedParams = new AtomicReference<>();
        AtomicReference<ToolIdentity> observedIdentity = new AtomicReference<>();
        ReadOnlyToolHandler spyHandler = new ReadOnlyToolHandler() {
            @Override
            public String toolName() {
                return "query_data";
            }

            @Override
            public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
                observedParams.set(parameters);
                observedIdentity.set(identity);
                return ToolResults.success("query_data", traceId, List.of(), "ok", "obs");
            }
        };
        ToolExecutionRuntime runtime = new ToolExecutionRuntime(
                new ToolRegistry(), new ToolPermissionGuard(), List.of(spyHandler));

        ToolIdentity jwtIdentity = new ToolIdentity("user.a", TENANT_A, "admin", List.of("*"));
        ToolResult result = runtime.execute(
                "query_data",
                Map.of(
                        "queryType", "customer",
                        "tenantId", TENANT_B,
                        "TenantId", TENANT_B,
                        "userId", "spoofed",
                        "UserId", "spoofed"),
                jwtIdentity);

        assertThat(result.success()).isTrue();
        assertThat(observedParams.get()).containsOnlyKeys("queryType");
        assertThat(observedIdentity.get().tenantId()).isEqualTo(TENANT_A);
        assertThat(observedIdentity.get().userId()).isEqualTo("user.a");
    }

    private JsonNode execute(
            String token,
            String toolName,
            Map<String, Object> parameters,
            String bodyUserId,
            String bodyTenantId) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("toolName", toolName);
        body.put("parameters", parameters);
        if (bodyUserId != null) {
            body.put("userId", bodyUserId);
        }
        if (bodyTenantId != null) {
            body.put("tenantId", bodyTenantId);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        ResponseEntity<String> response = rest.exchange(
                ToolsPaths.EXECUTE,
                HttpMethod.POST,
                new HttpEntity<>(objectMapper.writeValueAsString(body), headers),
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(response.getBody());
    }

    private static String token(String username, String tenantId) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .expirationTime(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
                .claim(PilotSubject.NAMESPACED_NAME, username)
                .claim("TenantId", tenantId)
                .claim(LoginService.ROLE_CLAIM, "admin")
                .claim("permission", "*")
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
