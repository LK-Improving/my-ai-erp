package com.ainativeerp.controller.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Map;

import com.ainativeerp.mapper.chat.ToolQueryMapper;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.auth.LoginService;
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
        "erp.sales-pilot.allowed-identities=admin@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa,warehouse@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
})
class ToolGatewayExecuteEndpointTest {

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
    }

    @Test
    void missingTokenIsUnauthorized() {
        ResponseEntity<String> response = post(null, "{\"toolName\":\"query_sales_order\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().get(HttpHeaders.WWW_AUTHENTICATE)).containsExactly("Bearer");
        assertThat(response.getBody()).isNullOrEmpty();
        verifyNoInteractions(toolQueryMapper);
    }

    @Test
    void tokenOutsideAllowListIsForbidden() throws Exception {
        ResponseEntity<String> response = post(
                token("outsider", TENANT_A, "admin", "*"), "{\"toolName\":\"query_sales_order\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("detail").asText()).isEqualTo("无权调用工具网关");
        verifyNoInteractions(toolQueryMapper);
    }

    @Test
    void blankToolNameReturnsBadRequest() throws Exception {
        ResponseEntity<String> response = post(
                token("admin", TENANT_A, "admin", "*"), "{\"toolName\":\"  \"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isFalse();
        assertThat(json.get("message").asText()).isEqualTo("toolName 不能为空");
        verifyNoInteractions(toolQueryMapper);
    }

    @Test
    void nonObjectParametersReturnsBadRequest() throws Exception {
        ResponseEntity<String> response = post(
                token("admin", TENANT_A, "admin", "*"),
                "{\"toolName\":\"query_sales_order\",\"parameters\":[\"not-an-object\"]}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isFalse();
        assertThat(json.get("message").asText()).isEqualTo("parameters 必须是 JSON 对象");
        verifyNoInteractions(toolQueryMapper);
    }

    @Test
    void executesReadOnlyToolAndReturnsTraceIdAndObservation() throws Exception {
        when(toolQueryMapper.salesOrders(eq(TENANT_A), isNull(), isNull(), eq(2), isNull(), isNull(), eq(5)))
                .thenReturn(List.of(Map.of("orderNumber", "SO-2026-001", "customerName", "华东客户")));

        String payload = """
                {
                  "toolName": "query_sales_order",
                  "parameters": {"status": "已审批", "limit": 5, "tenantId": "%s"},
                  "userId": "spoofed-user",
                  "tenantId": "%s"
                }
                """.formatted(TENANT_B, TENANT_B);

        ResponseEntity<String> response = post(token("admin", TENANT_A, "admin", "*"), payload);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isTrue();
        assertThat(json.get("toolName").asText()).isEqualTo("query_sales_order");
        assertThat(json.get("traceId").asText()).matches("[0-9a-f]{32}");
        assertThat(json.get("message").asText()).contains("1 笔销售订单");
        assertThat(json.get("error").isNull()).isTrue();
        assertThat(json.has("errorCode")).isFalse();
        assertThat(json.get("observation").asText()).contains("返回 1 笔销售订单");
        assertThat(json.get("data").get(0).get("orderNumber").asText()).isEqualTo("SO-2026-001");

        verify(toolQueryMapper).salesOrders(eq(TENANT_A), isNull(), isNull(), eq(2), isNull(), isNull(), eq(5));
    }

    @Test
    void unknownToolReturnsStableNotFoundError() throws Exception {
        ResponseEntity<String> response = post(
                token("admin", TENANT_A, "admin", "*"), "{\"toolName\":\"query_nonexistent\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isFalse();
        assertThat(json.get("toolName").asText()).isEqualTo("query_nonexistent");
        assertThat(json.get("traceId").asText()).matches("[0-9a-f]{32}");
        assertThat(json.get("errorCode").asText()).isEqualTo("TOOL_NOT_FOUND");
        assertThat(json.get("error").asText()).isEqualTo("工具未找到: query_nonexistent");
        verifyNoInteractions(toolQueryMapper);
    }

    @Test
    void writeToolIsRejectedAsNotOpenWithoutApprovalCreation() throws Exception {
        for (String writeTool : List.of("create_sales_order", "approve_sales_order", "workflow_approval")) {
            ResponseEntity<String> response = post(
                    token("admin", TENANT_A, "admin", "*"),
                    "{\"toolName\":\"" + writeTool + "\",\"parameters\":{\"amount\":100}}");

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            JsonNode json = objectMapper.readTree(response.getBody());
            assertThat(json.get("success").asBoolean()).isFalse();
            assertThat(json.get("toolName").asText()).isEqualTo(writeTool);
            assertThat(json.get("traceId").asText()).matches("[0-9a-f]{32}");
            assertThat(json.get("errorCode").asText()).isEqualTo("TOOL_NOT_OPEN");
            assertThat(json.get("error").asText()).contains("本轮未开放").contains(writeTool);
        }
        verifyNoInteractions(toolQueryMapper);
    }

    @Test
    void insufficientPermissionReturnsStablePermissionDenied() throws Exception {
        ResponseEntity<String> response = post(
                token("warehouse", TENANT_A, "warehouse", null),
                "{\"toolName\":\"query_sales_order\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isFalse();
        assertThat(json.get("errorCode").asText()).isEqualTo("PERMISSION_DENIED");
        assertThat(json.get("error").asText()).contains("权限不足").contains("Sales.Order.Read");
        verifyNoInteractions(toolQueryMapper);
    }

    @Test
    void warehouseRoleCanExecutePermittedInventoryTool() throws Exception {
        when(toolQueryMapper.inventory(eq(TENANT_A), isNull(), isNull(), eq(true), anyInt()))
                .thenReturn(List.of(Map.of("productName", "螺栓", "quantityAvailable", 2)));

        ResponseEntity<String> response = post(
                token("warehouse", TENANT_A, "warehouse", null),
                "{\"toolName\":\"query_inventory\",\"parameters\":{\"lowStockOnly\":true}}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isTrue();
        assertThat(json.get("data").get(0).get("productName").asText()).isEqualTo("螺栓");
        verify(toolQueryMapper).inventory(eq(TENANT_A), isNull(), isNull(), eq(true), anyInt());
    }

    @Test
    void invalidParametersReturnStableInvalidArgumentError() throws Exception {
        ResponseEntity<String> badCustomerId = post(
                token("admin", TENANT_A, "admin", "*"),
                "{\"toolName\":\"query_sales_order\",\"parameters\":{\"customerId\":\"not-a-uuid\"}}");

        assertThat(badCustomerId.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json1 = objectMapper.readTree(badCustomerId.getBody());
        assertThat(json1.get("success").asBoolean()).isFalse();
        assertThat(json1.get("errorCode").asText()).isEqualTo("INVALID_ARGUMENT");
        assertThat(json1.get("error").asText()).contains("UUID");

        ResponseEntity<String> badStatus = post(
                token("admin", TENANT_A, "admin", "*"),
                "{\"toolName\":\"query_sales_order\",\"parameters\":{\"status\":\"UNKNOWN_STATUS\"}}");

        JsonNode json2 = objectMapper.readTree(badStatus.getBody());
        assertThat(json2.get("success").asBoolean()).isFalse();
        assertThat(json2.get("errorCode").asText()).isEqualTo("INVALID_ARGUMENT");
        assertThat(json2.get("error").asText()).contains("无法识别的状态");

        ResponseEntity<String> badProductId = post(
                token("admin", TENANT_A, "admin", "*"),
                "{\"toolName\":\"query_inventory\",\"parameters\":{\"productId\":\"bad-id\"}}");

        JsonNode json3 = objectMapper.readTree(badProductId.getBody());
        assertThat(json3.get("success").asBoolean()).isFalse();
        assertThat(json3.get("errorCode").asText()).isEqualTo("INVALID_ARGUMENT");
        assertThat(json3.get("error").asText()).contains("productId");

        verifyNoInteractions(toolQueryMapper);
    }

    @Test
    void queryDataEnforcesBranchPermissionsForWarehouseRole() throws Exception {
        String warehouseToken = token("warehouse", TENANT_A, "warehouse", null);

        for (String forbiddenType : List.of("销售", "客户", "供应商", "订单")) {
            ResponseEntity<String> denied = post(
                    warehouseToken,
                    "{\"toolName\":\"query_data\",\"parameters\":{\"queryType\":\"" + forbiddenType + "\"}}");
            assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.OK);
            JsonNode json = objectMapper.readTree(denied.getBody());
            assertThat(json.get("success").asBoolean()).isFalse();
            assertThat(json.get("errorCode").asText()).isEqualTo("PERMISSION_DENIED");
        }
        verifyNoInteractions(toolQueryMapper);

        when(toolQueryMapper.inventory(eq(TENANT_A), isNull(), isNull(), eq(false), eq(200)))
                .thenReturn(List.of(Map.of("productName", "螺栓")));
        ResponseEntity<String> allowed = post(
                warehouseToken,
                "{\"toolName\":\"query_data\",\"parameters\":{\"queryType\":\"产品\"}}");
        assertThat(allowed.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode ok = objectMapper.readTree(allowed.getBody());
        assertThat(ok.get("success").asBoolean()).isTrue();
        assertThat(ok.get("data").get(0).get("productName").asText()).isEqualTo("螺栓");
    }

    @Test
    void invalidOptionalParametersDoNotWidenQuery() throws Exception {
        String jwt = token("admin", TENANT_A, "admin", "*");

        JsonNode badBool = objectMapper.readTree(post(
                jwt, "{\"toolName\":\"query_inventory\",\"parameters\":{\"lowStockOnly\":\"maybe\"}}").getBody());
        assertThat(badBool.get("success").asBoolean()).isFalse();
        assertThat(badBool.get("errorCode").asText()).isEqualTo("INVALID_ARGUMENT");

        JsonNode badLimit = objectMapper.readTree(post(
                jwt, "{\"toolName\":\"query_sales_order\",\"parameters\":{\"limit\":-1}}").getBody());
        assertThat(badLimit.get("success").asBoolean()).isFalse();
        assertThat(badLimit.get("errorCode").asText()).isEqualTo("INVALID_ARGUMENT");

        JsonNode invertedDates = objectMapper.readTree(post(
                jwt,
                "{\"toolName\":\"query_sales_order\",\"parameters\":{\"startDate\":\"2026-11-10\",\"endDate\":\"2026-11-01\"}}")
                .getBody());
        assertThat(invertedDates.get("success").asBoolean()).isFalse();
        assertThat(invertedDates.get("errorCode").asText()).isEqualTo("INVALID_ARGUMENT");

        JsonNode unknownType = objectMapper.readTree(post(
                jwt, "{\"toolName\":\"query_data\",\"parameters\":{\"queryType\":\"finance\"}}").getBody());
        assertThat(unknownType.get("success").asBoolean()).isFalse();
        assertThat(unknownType.get("errorCode").asText()).isEqualTo("INVALID_ARGUMENT");

        verifyNoInteractions(toolQueryMapper);

        when(toolQueryMapper.customers(eq(TENANT_A), eq("华东"), eq(200)))
                .thenReturn(List.of(Map.of("customerName", "华东客户")));
        JsonNode filteredCustomer = objectMapper.readTree(post(
                jwt, "{\"toolName\":\"query_customer\",\"parameters\":{\"filter\":\"华东\"}}").getBody());
        assertThat(filteredCustomer.get("success").asBoolean()).isTrue();
        verify(toolQueryMapper).customers(eq(TENANT_A), eq("华东"), eq(200));
    }

    @Test
    void uppercasePathIsRejectedWithoutServerError() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token("admin", TENANT_A, "admin", "*"));

        ResponseEntity<String> response = rest.exchange(
                "/api/Tool-Gateway/Execute",
                HttpMethod.POST,
                new HttpEntity<>("{\"toolName\":\"query_sales_order\"}", headers),
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(toolQueryMapper);
    }

    @Test
    void malformedJsonAndArrayBodyReturnBadRequest() throws Exception {
        String jwt = token("admin", TENANT_A, "admin", "*");

        ResponseEntity<String> malformed = post(jwt, "{bad-json");
        assertThat(malformed.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<String> arrayBody = post(jwt, "[]");
        assertThat(arrayBody.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(arrayBody.getBody()).get("success").asBoolean()).isFalse();

        verifyNoInteractions(toolQueryMapper);
    }

    @Test
    void pascalCasePayloadAndTraceQueryWorkEndToEnd() throws Exception {
        when(toolQueryMapper.salesOrders(eq(TENANT_A), isNull(), isNull(), isNull(), isNull(), isNull(), eq(3)))
                .thenReturn(List.of(Map.of("orderNumber", "SO-PASCAL-1")));

        String jwt = token("admin", TENANT_A, "admin", "*");
        ResponseEntity<String> execResponse = post(
                jwt, "{\"ToolName\":\" query_sales_order \",\"Parameters\":{\"limit\":3}}");

        assertThat(execResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode execJson = objectMapper.readTree(execResponse.getBody());
        assertThat(execJson.get("success").asBoolean()).isTrue();
        String traceId = execJson.get("traceId").asText();
        assertThat(traceId).matches("[0-9a-f]{32}");

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(jwt);
        ResponseEntity<String> traceResponse = rest.exchange(
                "/api/agent/AgentTrace/" + traceId, HttpMethod.GET, new HttpEntity<>(headers), String.class);

        assertThat(traceResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode traceJson = objectMapper.readTree(traceResponse.getBody());
        assertThat(traceJson.get("success").asBoolean()).isTrue();
        assertThat(traceJson.get("item").get("traceId").asText()).isEqualTo(traceId);
        assertThat(traceJson.get("item").get("status").asInt()).isEqualTo(1);
        assertThat(traceJson.get("item").get("toolSteps")).hasSize(1);
        assertThat(traceJson.get("item").get("toolSteps").get(0).get("toolName").asText())
                .isEqualTo("query_sales_order");
    }

    private ResponseEntity<String> post(String token, String jsonBody) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(
                ToolsPaths.EXECUTE, HttpMethod.POST, new HttpEntity<>(jsonBody, headers), String.class);
    }

    private static String token(String username, String tenantId, String role, String permission) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .expirationTime(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
                .claim(PilotSubject.NAMESPACED_NAME, username)
                .claim("TenantId", tenantId);
        if (role != null) {
            claims.claim(LoginService.ROLE_CLAIM, role);
        }
        if (permission != null) {
            claims.claim("permission", permission);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
