package com.ainativeerp.controller.sales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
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
import java.util.UUID;

import javax.sql.DataSource;

import com.ainativeerp.mapper.sales.SalesSnapshotMapper;
import com.ainativeerp.model.sales.entity.SalesSnapshot;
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
        "erp.sales-pilot.allowed-identities=pilot.user@tenant-a"
})
class SalesSnapshotEndpointTest {

    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final String ISSUER = "test-issuer";
    private static final String AUDIENCE = "test-audience";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ApplicationContext context;

    @MockitoBean
    private SalesSnapshotMapper mapper;

    @MockitoBean
    private DataSource dataSource;

    @BeforeEach
    void resetCalls() {
        clearInvocations(mapper, dataSource);
    }

    @Test
    void approvedSubjectReturnsSnapshotAndKeepsReadTransaction() throws Exception {
        assertThat(AopUtils.isAopProxy(context.getBean("salesSnapshotReader"))).isTrue();
        when(mapper.selectLatest()).thenReturn(sample());
        allowConnection();

        ResponseEntity<String> response = exchange(token(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), ISSUER, AUDIENCE), true);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertJsonUtf8(response);
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertThat(json.size()).isEqualTo(16);
        assertThat(json.get("id").asText()).isEqualTo("a2b88ec1-3333-4444-8888-aaaaaaaaaaaa");
        assertThat(json.get("statDate").asText()).isEqualTo("2026-06-03T00:00:00");
        assertThat(json.get("createdAt").asText()).isEqualTo("2026-06-03T06:00:00");
        assertThat(json.get("updatedAt").isNull()).isTrue();
        assertThat(json.get("createdBy").isNull()).isTrue();
        assertThat(json.get("isDeleted").asBoolean()).isFalse();
        assertThat(json.get("topProducts").asText()).isEqualTo("[]");
        assertThat(json.get("salesTrend").isTextual()).isTrue();
        assertThat(json.get("totalOrders").isIntegralNumber()).isTrue();
        assertThat(json.get("totalOrders").asInt()).isEqualTo(42);
        assertMoney(json, "totalOrderAmount", "12500.25");
        assertMoney(json, "growthRate", "-2.50");
        assertThat(response.getBody()).contains("\"growthRate\":\"-2.50\"").contains("\"totalOrderAmount\":\"12500.25\"");
        verify(mapper).selectLatest();
        verify(dataSource).getConnection();
    }

    @Test
    void hugeAmountIsFixedPointString() throws Exception {
        SalesSnapshot row = sample();
        row.setTotalOrderAmount(new BigDecimal("9999999999999999.99"));
        row.setGrowthRate(null);
        when(mapper.selectLatest()).thenReturn(row);
        allowConnection();

        ResponseEntity<String> response = exchange(token(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), ISSUER, AUDIENCE), false);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertMoney(json, "totalOrderAmount", "9999999999999999.99");
        assertThat(json.get("growthRate").isNull()).isTrue();
        assertThat(json.get("totalOrders").isIntegralNumber()).isTrue();
        assertThat(json.get("totalOrders").asInt()).isEqualTo(42);
        assertThat(json.get("isDeleted").isBoolean()).isTrue();
        assertThat(json.get("topProducts").isTextual()).isTrue();
        assertThat(json.get("topProducts").asText()).isEqualTo("[]");
        assertThat(json.get("salesTrend").isTextual()).isTrue();
        assertThat(json.get("salesTrend").asText()).isEqualTo("[]");
        assertThat(json.get("statDate").asText()).isEqualTo("2026-06-03T00:00:00");
        assertThat(response.getBody()).contains("\"totalOrderAmount\":\"9999999999999999.99\"");
        assertThat(response.getBody()).contains("\"growthRate\":null");
        assertThat(response.getBody()).doesNotContain("\"totalOrderAmount\":9999999999999999.99");
        assertThat(json.get("totalOrderAmount").asText()).doesNotContain("E").doesNotContain("e");
        assertThat(new BigDecimal(json.get("totalOrderAmount").asText())).isEqualTo(new BigDecimal("9999999999999999.99"));
    }

    @Test
    void uniqueNameOnlyIsForbiddenWithoutQuery() throws Exception {
        ResponseEntity<String> response = exchange(token("unique_name", "pilot.user", "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), ISSUER, AUDIENCE), false);

        assertProblem(response, 403, "无权访问", "无权读取全局销售快照");
        verifyNoInteractions(mapper);
    }

    @Test
    void tokenInsideDotNetClockSkewStillReads() throws Exception {
        when(mapper.selectLatest()).thenReturn(sample());
        allowConnection();

        ResponseEntity<String> response = exchange(token(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a",
                Instant.now().minus(2, ChronoUnit.MINUTES), ISSUER, AUDIENCE), false);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(mapper).selectLatest();
    }

    @Test
    void unapprovedSubjectIsForbiddenWithoutQuery() throws Exception {
        ResponseEntity<String> response = exchange(token(PilotSubject.NAMESPACED_NAME, "other.user", "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), ISSUER, AUDIENCE), false);

        assertProblem(response, 403, "无权访问", "无权读取全局销售快照");
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isNull();
        verifyNoInteractions(mapper);
        verify(dataSource, org.mockito.Mockito.never()).getConnection();
    }

    @Test
    void missingSubjectOrOrdinaryNameIsForbiddenWithoutQuery() throws Exception {
        ResponseEntity<String> missingName = exchange(token(null, null, "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), ISSUER, AUDIENCE), false);
        ResponseEntity<String> ordinaryName = exchange(token("name", "pilot.user", "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), ISSUER, AUDIENCE), false);

        assertProblem(missingName, 403, "无权访问", "无权读取全局销售快照");
        assertProblem(ordinaryName, 403, "无权访问", "无权读取全局销售快照");
        verifyNoInteractions(mapper);
    }

    @Test
    void missingInvalidAndExpiredTokensAreUnauthorizedWithoutBody() throws Exception {
        assertUnauthorized(exchange(null, false));
        assertUnauthorized(exchange("not-a-token", false));
        assertUnauthorized(exchange(token(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), "other-issuer", AUDIENCE), false));
        assertUnauthorized(exchange(token(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), ISSUER, "other-audience"), false));
        assertUnauthorized(exchange(token(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a",
                Instant.now().minus(6, ChronoUnit.MINUTES), ISSUER, AUDIENCE), false));
        assertUnauthorized(exchange(token(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a",
                null, ISSUER, AUDIENCE), false));
        assertUnauthorized(exchange(token(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), ISSUER, AUDIENCE, Instant.now().plus(1, ChronoUnit.HOURS)), false));
        assertUnauthorized(exchange(alteredAlgorithm("none"), false));
        assertUnauthorized(exchange(alteredAlgorithm("HS384"), false));
        verifyNoInteractions(mapper);
    }

    @Test
    void emptySnapshotIsNotFound() throws Exception {
        when(mapper.selectLatest()).thenReturn(null);
        allowConnection();

        ResponseEntity<String> response = exchange(token(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), ISSUER, AUDIENCE), false);

        assertProblem(response, 404, "资源不存在", "暂无销售看板数据");
        verify(mapper).selectLatest();
    }

    @Test
    void mapperFailureUsesGenericServerError() throws Exception {
        when(mapper.selectLatest()).thenThrow(new IllegalStateException("synthetic-db-fault-do-not-leak"));
        allowConnection();

        ResponseEntity<String> response = exchange(token(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a",
                Instant.now().plus(1, ChronoUnit.HOURS), ISSUER, AUDIENCE), false);

        assertProblem(response, 500, "服务器内部错误", "服务器内部错误");
        assertThat(response.getBody()).doesNotContain("synthetic-db-fault-do-not-leak");
        assertThat(response.getBody()).doesNotContain("IllegalStateException");
    }

    private void allowConnection() throws Exception {
        Connection connection = mock(Connection.class);
        when(connection.getAutoCommit()).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(connection);
    }

    private ResponseEntity<String> exchange(String token, boolean withUnusedQuery) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        String path = SalesSnapshotController.LATEST_PATH + (withUnusedQuery ? "?unused=1" : "");
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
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

    private static void assertUnauthorized(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().get(HttpHeaders.WWW_AUTHENTICATE)).containsExactly("Bearer");
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE)).isNull();
        assertThat(response.getBody()).isNullOrEmpty();
    }

    private static void assertProblem(ResponseEntity<String> response, int status, String title, String detail) throws Exception {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertJsonUtf8(response);
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertThat(json.fieldNames()).toIterable().containsExactly("status", "title", "detail", "instance", "traceId", "timestamp");
        assertThat(json.get("status").asInt()).isEqualTo(status);
        assertThat(json.get("title").asText()).isEqualTo(title);
        assertThat(json.get("detail").asText()).isEqualTo(detail);
        assertThat(json.get("instance").asText()).isEqualTo(SalesSnapshotController.LATEST_PATH);
        assertThat(json.get("traceId").asText()).isNotBlank();
        assertThat(json.get("timestamp").asText()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
    }

    private static String token(String usernameClaim, String username, String tenantId, Instant expiresAt, String issuer, String audience)
            throws Exception {
        return token(usernameClaim, username, tenantId, expiresAt, issuer, audience, null);
    }

    private static String token(
            String usernameClaim,
            String username,
            String tenantId,
            Instant expiresAt,
            String issuer,
            String audience,
            Instant notBefore) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .audience(audience)
                .claim("role", "Admin")
                .claim("permission", "*");
        if (expiresAt != null) {
            claims.expirationTime(Date.from(expiresAt));
        }
        if (notBefore != null) {
            claims.notBeforeTime(Date.from(notBefore));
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

    private static SalesSnapshot sample() {
        SalesSnapshot row = new SalesSnapshot();
        row.setId(UUID.fromString("a2b88ec1-3333-4444-8888-aaaaaaaaaaaa"));
        row.setStatDate(LocalDateTime.of(2026, 6, 3, 0, 0, 0));
        row.setTotalOrders(42);
        row.setTotalOrderAmount(new BigDecimal("12500.25"));
        row.setShippedOrders(20);
        row.setCompletedOrders(10);
        row.setTotalCustomers(25);
        row.setNewCustomers(2);
        row.setTopProducts("[]");
        row.setSalesTrend("[]");
        row.setGrowthRate(new BigDecimal("-2.50"));
        row.setCreatedAt(LocalDateTime.of(2026, 6, 3, 6, 0, 0));
        row.setIsDeleted(false);
        return row;
    }
}
