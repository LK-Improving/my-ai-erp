package com.ainativeerp.controller.sales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import com.ainativeerp.mapper.sales.SalesOrderMapper;
import com.ainativeerp.model.sales.entity.SalesOrderRow;
import com.ainativeerp.security.PilotSubject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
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
        "erp.sales-pilot.allowed-identities=pilot.user@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
})
class SalesOrderEndpointTest {

    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final String ISSUER = "test-issuer";
    private static final String AUDIENCE = "test-audience";
    private static final String TENANT_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String TENANT_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final String ORDER = "cccccccc-cccc-cccc-cccc-cccccccccccc";
    private static final String LIST = "/api/SalesOrder?startDate=2026-11-01&endDate=2026-11-18T23:59:59";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ApplicationContext context;

    @MockitoBean
    private SalesOrderMapper mapper;

    @MockitoBean
    private DataSource dataSource;

    @BeforeEach
    void resetCalls() {
        clearInvocations(mapper, dataSource);
    }

    @Test
    void approvedTenantReturnsOrdersAndFulfillment() throws Exception {
        assertThat(AopUtils.isAopProxy(context.getBean("salesOrderReader"))).isTrue();
        when(mapper.selectLines(
                TENANT_A,
                LocalDateTime.of(2026, 11, 1, 0, 0),
                LocalDateTime.of(2026, 11, 18, 23, 59, 59))).thenReturn(lines());
        when(mapper.selectFulfillment(TENANT_A, ORDER)).thenReturn(header(UUID.fromString(TENANT_A), 4));
        allowConnection();
        String token = token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_A, false);

        ResponseEntity<String> listed = exchange(SalesOrderController.LIST_PATH
                + "?startDate=2026-11-01&endDate=2026-11-18T23:59:59", token);
        assertThat(listed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertJsonUtf8(listed);
        JsonNode orders = new ObjectMapper().readTree(listed.getBody());
        assertThat(orders.isArray()).isTrue();
        assertThat(orders.size()).isEqualTo(2);
        assertThat(orders.get(0).fieldNames()).toIterable().containsExactly(
                "id", "orderNumber", "customerId", "customerName", "orderDate", "deliveryDate",
                "status", "totalAmount", "discountAmount", "taxAmount", "netAmount", "grossMargin",
                "salesPerson", "notes", "items");
        assertThat(orders.get(0).get("status").asText()).isEqualTo("Approved");
        assertThat(orders.get(0).get("orderDate").asText()).isEqualTo("2026-11-18T09:30:00");
        assertThat(orders.get(0).get("deliveryDate").isNull()).isTrue();
        assertThat(orders.get(0).get("customerName").asText()).isEqualTo("北辰工坊");
        assertThat(orders.get(0).get("salesPerson").isNull()).isTrue();
        assertThat(listed.getBody()).contains("\"totalAmount\":\"12500.50\"").contains("\"unitPrice\":\"10.50\"");
        assertMoney(orders.get(0), "totalAmount", "12500.50");
        assertMoney(orders.get(0), "discountAmount", "0.00");
        assertMoney(orders.get(0), "taxAmount", "1.25");
        assertMoney(orders.get(0), "netAmount", "12501.75");
        assertMoney(orders.get(0), "grossMargin", "100.00");
        JsonNode item = orders.get(0).get("items").get(0);
        assertThat(item.get("quantity").isIntegralNumber()).isTrue();
        assertThat(item.get("quantity").asInt()).isEqualTo(2);
        assertMoney(item, "unitPrice", "10.50");
        assertMoney(item, "discount", "1.00");
        assertMoney(item, "lineTotal", "20.00");
        assertThat(item.fieldNames()).toIterable().containsExactly(
                "productId", "productName", "quantity", "unitPrice", "discount", "lineTotal");
        assertThat(item.get("productName").isNull()).isTrue();
        assertThat(orders.get(1).get("items").isArray()).isTrue();
        assertThat(orders.get(1).get("items").size()).isZero();
        assertThat(orders.get(1).get("status").asText()).isEqualTo("Rejected");

        ResponseEntity<String> fulfillment = exchange(fulfillmentPath(ORDER), token);
        assertThat(fulfillment.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertJsonUtf8(fulfillment);
        JsonNode wrapped = new ObjectMapper().readTree(fulfillment.getBody());
        assertThat(wrapped.isObject()).isTrue();
        assertThat(wrapped.fieldNames()).toIterable().containsExactly("success", "message", "data");
        assertThat(wrapped.get("success").isBoolean()).isTrue();
        assertThat(wrapped.get("success").asBoolean()).isTrue();
        assertThat(wrapped.get("message").isNull()).isTrue();
        JsonNode status = wrapped.get("data");
        assertThat(status.fieldNames()).toIterable().containsExactly(
                "orderId", "orderNumber", "fulfillmentStage", "isCompleted", "steps");
        assertThat(status.get("fulfillmentStage").asText()).isEqualTo("Shipped");
        assertThat(status.get("isCompleted").asBoolean()).isFalse();
        assertThat(status.get("steps").size()).isEqualTo(4);
        assertThat(status.get("steps").get(0).fieldNames()).toIterable()
                .containsExactly("stepName", "status", "completedAt", "remark");
        assertThat(status.get("steps").get(0).get("completedAt").asText()).isEqualTo("2026-11-18T09:30:00");
        assertThat(status.get("steps").get(0).get("remark").asText()).isEmpty();
        assertThat(status.get("steps").get(2).get("completedAt").isNull()).isTrue();
        assertThat(status.get("steps").get(2).get("remark").asText()).isEqualTo("已创建生产订单");
        assertThat(listed.getBody()).doesNotContain("\"success\"").doesNotContain("\"data\"");

        verify(mapper).selectLines(eq(TENANT_A), any(), any());
        verify(mapper).selectFulfillment(TENANT_A, ORDER);
        verify(dataSource, org.mockito.Mockito.atLeastOnce()).getConnection();
    }

    @Test
    void hugeAmountIsFixedPointString() throws Exception {
        SalesOrderRow line = new SalesOrderRow();
        line.setId(UUID.fromString(ORDER));
        line.setTenantId(UUID.fromString(TENANT_A));
        line.setOrderNumber("SO-HUGE");
        line.setCustomerId(UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee"));
        line.setCustomerName("北辰工坊");
        line.setOrderDate(LocalDateTime.of(2026, 11, 18, 9, 30, 0));
        line.setStatus(2);
        line.setTotalAmount(new BigDecimal("9999999999999999.99"));
        line.setDiscountAmount(new BigDecimal("-2.50"));
        line.setTaxAmount(new BigDecimal("99.55"));
        line.setNetAmount(new BigDecimal("0.00"));
        line.setGrossMargin(new BigDecimal("12500.25"));
        line.setProductId(UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd"));
        line.setQuantity(2);
        line.setUnitPrice(new BigDecimal("9999999999999999.99"));
        line.setDiscount(new BigDecimal("0.00"));
        line.setLineTotal(new BigDecimal("99.55"));
        when(mapper.selectLines(eq(TENANT_A), any(), any())).thenReturn(List.of(line));
        allowConnection();

        ResponseEntity<String> listed = exchange(LIST, token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_A, true));

        assertThat(listed.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode order = new ObjectMapper().readTree(listed.getBody()).get(0);
        assertMoney(order, "totalAmount", "9999999999999999.99");
        assertMoney(order, "discountAmount", "-2.50");
        assertMoney(order, "taxAmount", "99.55");
        assertMoney(order, "netAmount", "0.00");
        assertMoney(order, "grossMargin", "12500.25");
        assertThat(order.get("status").isTextual()).isTrue();
        assertThat(order.get("orderDate").asText()).isEqualTo("2026-11-18T09:30:00");
        JsonNode item = order.get("items").get(0);
        assertThat(item.get("quantity").isIntegralNumber()).isTrue();
        assertThat(item.get("quantity").asInt()).isEqualTo(2);
        assertMoney(item, "unitPrice", "9999999999999999.99");
        assertMoney(item, "discount", "0.00");
        assertMoney(item, "lineTotal", "99.55");
        assertThat(listed.getBody()).contains("\"totalAmount\":\"9999999999999999.99\"");
        assertThat(listed.getBody()).contains("\"unitPrice\":\"9999999999999999.99\"");
        assertThat(listed.getBody()).doesNotContain("\"totalAmount\":9999999999999999.99");
        assertThat(listed.getBody()).doesNotContain("\"unitPrice\":9999999999999999.99");
        assertThat(order.get("totalAmount").asText()).doesNotContain("E").doesNotContain("e");
        assertThat(new BigDecimal(order.get("totalAmount").asText())).isEqualTo(new BigDecimal("9999999999999999.99"));
        assertThat(new BigDecimal(item.get("lineTotal").asText())).isEqualTo(new BigDecimal("99.55"));
    }

    @Test
    void crossTenantOrMissingOrderIsGenericServerErrorWithoutUnscopedQuery() throws Exception {
        SalesOrderRow foreign = header(UUID.fromString(TENANT_B), 4);
        foreign.setOrderNumber("P2-SO-OTHER");
        when(mapper.selectFulfillment(TENANT_A, ORDER)).thenReturn(foreign, (SalesOrderRow) null);
        allowConnection();
        String token = token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_A, true);

        ResponseEntity<String> crossTenant = exchange(fulfillmentPath(ORDER), token);
        ResponseEntity<String> missing = exchange(fulfillmentPath(ORDER), token);

        assertProblem(crossTenant, 500, "服务器内部错误", "订单不存在: " + ORDER, fulfillmentPath(ORDER));
        assertProblem(missing, 500, "服务器内部错误", "订单不存在: " + ORDER, fulfillmentPath(ORDER));
        assertThat(crossTenant.getBody()).doesNotContain("P2-SO-OTHER").doesNotContain("SO-1");
        assertThat(missing.getBody()).doesNotContain("P2-SO-OTHER").doesNotContain("SO-1");
        verify(mapper, org.mockito.Mockito.times(2)).selectFulfillment(TENANT_A, ORDER);
        verify(mapper, never()).selectFulfillment(eq(TENANT_B), any());
        verify(mapper, never()).selectLines(any(), any(), any());
    }

    @Test
    void missingOrderIsNotFoundWithoutQueryWhenIdIsNotAUuid() throws Exception {
        ResponseEntity<String> response = exchange(
                fulfillmentPath("not-a-uuid"),
                token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_A, true));

        assertProblem(response, 404, "资源不存在", "订单不存在", fulfillmentPath("not-a-uuid"));
        verifyNoInteractions(mapper);
        verify(dataSource, never()).getConnection();
    }

    @Test
    void unauthorizedIsForbiddenWithoutQuery() throws Exception {
        ResponseEntity<String> otherUser = exchange(
                LIST, token(PilotSubject.NAMESPACED_NAME, "other.user", TENANT_A, true));
        ResponseEntity<String> uniqueName = exchange(
                fulfillmentPath(ORDER), token("unique_name", "pilot.user", TENANT_A, true));
        ResponseEntity<String> ordinaryName = exchange(
                LIST, token("name", "pilot.user", TENANT_A, true));

        assertProblem(otherUser, 403, "无权访问", "无权读取销售订单", SalesOrderController.LIST_PATH);
        assertProblem(uniqueName, 403, "无权访问", "无权读取销售订单", fulfillmentPath(ORDER));
        assertProblem(ordinaryName, 403, "无权访问", "无权读取销售订单", SalesOrderController.LIST_PATH);
        assertThat(otherUser.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isNull();
        verifyNoInteractions(mapper);
        verify(dataSource, never()).getConnection();
    }

    @Test
    void missingAndInvalidTokensAreUnauthorizedWithEmptyBody() throws Exception {
        assertUnauthorized(exchange(LIST, null));
        assertUnauthorized(exchange(fulfillmentPath(ORDER), "not-a-token"));
        assertUnauthorized(exchange(LIST, alteredAlgorithm("HS384")));
        verifyNoInteractions(mapper);
        verify(dataSource, never()).getConnection();
    }

    @Test
    void illegalDateIsBadRequestWithoutQuery() throws Exception {
        String token = token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_A, true);
        ResponseEntity<String> format = exchange(SalesOrderController.LIST_PATH + "?startDate=2026/11/18", token);

        assertProblem(
                format,
                400,
                "One or more validation errors occurred.",
                "日期格式或区间无效",
                SalesOrderController.LIST_PATH,
                true);
        verifyNoInteractions(mapper);
        verify(dataSource, never()).getConnection();
    }

    @Test
    void invertedDateRangeReturnsEmptyArray() throws Exception {
        when(mapper.selectLines(
                TENANT_A,
                LocalDateTime.of(2026, 11, 18, 0, 0),
                LocalDateTime.of(2026, 11, 1, 0, 0))).thenReturn(List.of());
        allowConnection();
        String token = token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_A, true);

        ResponseEntity<String> response = exchange(
                SalesOrderController.LIST_PATH + "?startDate=2026-11-18T00:00:00&endDate=2026-11-01T00:00:00", token);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertJsonUtf8(response);
        JsonNode orders = new ObjectMapper().readTree(response.getBody());
        assertThat(orders.isArray()).isTrue();
        assertThat(orders.size()).isZero();
        verify(mapper).selectLines(
                TENANT_A,
                LocalDateTime.of(2026, 11, 18, 0, 0),
                LocalDateTime.of(2026, 11, 1, 0, 0));
    }

    @Test
    void unexpectedFailureDoesNotLeakInternals() throws Exception {
        when(mapper.selectLines(eq(TENANT_A), any(), any()))
                .thenThrow(new IllegalStateException("synthetic-db-fault-do-not-leak"));
        allowConnection();

        ResponseEntity<String> response = exchange(
                LIST, token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_A, true));

        assertProblem(response, 500, "服务器内部错误", "服务器内部错误", SalesOrderController.LIST_PATH);
        assertThat(response.getBody()).doesNotContain("synthetic-db-fault-do-not-leak");
        assertThat(response.getBody()).doesNotContain("IllegalStateException");
    }

    @Test
    void emptyCreateIsRejectedBeforeAnyWrite() throws Exception {
        allowConnection();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_A, true));
        ResponseEntity<String> response = rest.exchange(
                SalesOrderController.LIST_PATH, HttpMethod.POST, new HttpEntity<>("{}", headers), String.class);

        assertProblem(response, 400, "请求参数错误", "CustomerId is required", SalesOrderController.LIST_PATH, true);
        verifyNoInteractions(mapper);
    }

    @Test
    void cancelRequiresAdministratorAndRespectsTenantAllowList() throws Exception {
        String path = SalesOrderController.LIST_PATH + "/" + ORDER + "/cancel";
        assertThat(rest.postForEntity(path, null, String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_A, true, "sales"));
        assertThat(rest.exchange(path, HttpMethod.POST, new HttpEntity<>(headers), String.class).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        headers.setBearerAuth(token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_B, true));
        allowConnection();
        assertThat(rest.exchange(path, HttpMethod.POST, new HttpEntity<>(headers), String.class).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        verify(mapper, never()).lockForCancel(any(), any());
        headers.setBearerAuth(token(PilotSubject.NAMESPACED_NAME, "pilot.user", TENANT_A, true));
        when(mapper.lockForCancel(TENANT_A, ORDER)).thenReturn("{\"number\":\"SO1\",\"status\":7}");
        ResponseEntity<String> ok = rest.exchange(path, HttpMethod.POST, new HttpEntity<>(headers), String.class);
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(new ObjectMapper().readTree(ok.getBody()).path("data").path("status").asInt()).isEqualTo(7);
    }

    private void allowConnection() throws Exception {
        Connection connection = mock(Connection.class);
        when(connection.getAutoCommit()).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(connection);
    }

    private ResponseEntity<String> exchange(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    private static String fulfillmentPath(String id) {
        return SalesOrderController.LIST_PATH + "/" + id + "/fulfillment";
    }

    private static List<SalesOrderRow> lines() {
        SalesOrderRow first = new SalesOrderRow();
        first.setId(UUID.fromString(ORDER));
        first.setTenantId(UUID.fromString(TENANT_A));
        first.setOrderNumber("SO-1");
        first.setCustomerId(UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee"));
        first.setCustomerName("北辰工坊");
        first.setOrderDate(LocalDateTime.of(2026, 11, 18, 9, 30, 0));
        first.setStatus(2);
        first.setTotalAmount(new BigDecimal("12500.50"));
        first.setDiscountAmount(new BigDecimal("0.00"));
        first.setTaxAmount(new BigDecimal("1.25"));
        first.setNetAmount(new BigDecimal("12501.75"));
        first.setGrossMargin(new BigDecimal("100.00"));
        first.setNotes("加急");
        first.setProductId(UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd"));
        first.setQuantity(2);
        first.setUnitPrice(new BigDecimal("10.50"));
        first.setDiscount(new BigDecimal("1.00"));
        first.setLineTotal(new BigDecimal("20.00"));

        SalesOrderRow second = new SalesOrderRow();
        second.setId(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        second.setTenantId(UUID.fromString(TENANT_A));
        second.setOrderNumber("SO-2");
        second.setCustomerId(UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee"));
        second.setOrderDate(LocalDateTime.of(2026, 11, 1, 0, 0, 0));
        second.setStatus(8);
        second.setTotalAmount(new BigDecimal("0.00"));
        second.setDiscountAmount(new BigDecimal("0.00"));
        second.setTaxAmount(new BigDecimal("0.00"));
        second.setNetAmount(new BigDecimal("0.00"));
        second.setGrossMargin(new BigDecimal("0.00"));
        return List.of(first, second);
    }

    private static SalesOrderRow header(UUID tenantId, int status) {
        SalesOrderRow row = new SalesOrderRow();
        row.setId(UUID.fromString(ORDER));
        row.setTenantId(tenantId);
        row.setOrderNumber("SO-1");
        row.setStatus(status);
        row.setCreatedAt(LocalDateTime.of(2026, 11, 18, 9, 30, 0));
        row.setUpdatedAt(LocalDateTime.of(2026, 11, 18, 10, 0, 0));
        return row;
    }

    private static void assertMoney(JsonNode json, String field, String plain) {
        assertThat(json.get(field).isTextual()).isTrue();
        assertThat(json.get(field).asText()).isEqualTo(plain);
        assertThat(json.get(field).isNumber()).isFalse();
    }

    private static void assertJsonUtf8(ResponseEntity<?> response) {
        String header = response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
        org.springframework.http.MediaType mediaType = org.springframework.http.MediaType.parseMediaType(header);
        assertThat(mediaType.getType()).isEqualTo("application");
        assertThat(mediaType.getSubtype()).isEqualTo("json");
        assertThat(mediaType.getCharset()).isEqualTo(StandardCharsets.UTF_8);
        assertThat(header).doesNotContain("problem");
    }

    private static void assertProblemJsonUtf8(ResponseEntity<?> response) {
        String header = response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
        org.springframework.http.MediaType mediaType = org.springframework.http.MediaType.parseMediaType(header);
        assertThat(mediaType.getType()).isEqualTo("application");
        assertThat(mediaType.getSubtype()).isEqualTo("problem+json");
        assertThat(mediaType.getCharset()).isEqualTo(StandardCharsets.UTF_8);
    }

    private static void assertUnauthorized(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().get(HttpHeaders.WWW_AUTHENTICATE)).containsExactly("Bearer");
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE)).isNull();
        assertThat(response.getBody()).isNullOrEmpty();
    }

    private static void assertProblem(
            ResponseEntity<String> response, int status, String title, String detail, String instance) throws Exception {
        assertProblem(response, status, title, detail, instance, false);
    }

    private static void assertProblem(
            ResponseEntity<String> response, int status, String title, String detail, String instance, boolean problemJson)
            throws Exception {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        if (problemJson) {
            assertProblemJsonUtf8(response);
        } else {
            assertJsonUtf8(response);
        }
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertThat(json.fieldNames()).toIterable().containsExactly(
                "status", "title", "detail", "instance", "traceId", "timestamp");
        assertThat(json.get("status").asInt()).isEqualTo(status);
        assertThat(json.get("title").asText()).isEqualTo(title);
        assertThat(json.get("detail").asText()).isEqualTo(detail);
        assertThat(json.get("instance").asText()).isEqualTo(instance);
        assertThat(json.get("traceId").asText()).isNotBlank();
        assertThat(json.get("timestamp").asText()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
    }

    private static String token(String usernameClaim, String username, String tenantId, boolean withPermission) throws Exception {
        return token(usernameClaim, username, tenantId, withPermission, "Admin");
    }

    private static String token(String usernameClaim, String username, String tenantId, boolean withPermission, String role) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .expirationTime(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
                .claim("role", role);
        if (withPermission) {
            claims.claim("permission", "*");
        }
        if (usernameClaim != null) {
            claims.claim(usernameClaim, username);
        }
        if (tenantId != null) {
            claims.claim("TenantId", tenantId);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private static String alteredAlgorithm(String algorithm) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String header = encoder.encodeToString(("{\"alg\":\"" + algorithm + "\"}").getBytes(StandardCharsets.UTF_8));
        String payload = encoder.encodeToString("{\"iss\":\"test-issuer\",\"aud\":\"test-audience\"}".getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + ".not-a-signature";
    }
}
