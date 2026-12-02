package com.ainativeerp.controller.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.ainativeerp.security.PilotSubject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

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
        "erp.sales-pilot.allowed-identities=alice@tenant-a",
        "erp.ai.chat.provider=deepseek",
        "erp.ai.chat.api-key=synthetic-key",
        "erp.chat.allow-anonymous-dev=true"
})
class DashboardAnalysisEndpointTest {
    private static final String ANSWER = "## 合成看板分析";
    private static final String SUCCESS = """
            {"id":"synthetic","object":"chat.completion","created":1,"model":"synthetic","choices":[
            {"index":0,"finish_reason":"stop","message":{"role":"assistant","content":"## 合成看板分析"}}]}
            """;
    private static final AtomicInteger CALLS = new AtomicInteger();
    private static final AtomicInteger STATUS = new AtomicInteger(200);
    private static final AtomicReference<String> REQUEST = new AtomicReference<>();
    private static final AtomicReference<String> REPLY = new AtomicReference<>(SUCCESS);
    private static final HttpServer MODEL = startModel();
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private TestRestTemplate rest;

    @DynamicPropertySource
    static void modelProperties(DynamicPropertyRegistry registry) {
        registry.add("erp.ai.chat.endpoint", () -> "http://127.0.0.1:" + MODEL.getAddress().getPort());
    }

    @BeforeEach
    void reset() {
        CALLS.set(0);
        STATUS.set(200);
        REQUEST.set(null);
        REPLY.set(SUCCESS);
    }

    @AfterAll
    static void stopModel() {
        MODEL.stop(0);
    }

    @Test
    void authorizedRequestUsesOnlyDashboardDataAndNoTools() throws Exception {
        var result = post(token("alice", "tenant-a"), """
                {"salesAmount":1234.56,"orderCount":8,"inventoryAlerts":2,
                "recentOrders":"合成采购摘要","userId":"body-user","tenantId":"body-tenant"}
                """);
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        var json = JSON.readTree(result.getBody());
        assertThat(json.path("success").asBoolean()).isTrue();
        assertThat(json.path("analysis").asText()).isEqualTo(ANSWER);
        assertThat(Instant.parse(json.path("timestamp").asText())).isNotNull();
        assertThat(CALLS.get()).isEqualTo(1);

        var modelJson = JSON.readTree(REQUEST.get());
        assertThat(modelJson.path("tools").size()).isZero();
        assertThat(modelJson.path("messages").size()).isEqualTo(2);
        assertThat(modelJson.path("messages").get(0).path("role").asText()).isEqualTo("system");
        assertThat(modelJson.path("messages").get(1).path("role").asText()).isEqualTo("user");
        var metrics = JSON.readTree(modelJson.path("messages").get(1).path("content").asText());
        assertThat(metrics).isEqualTo(JSON.readTree("""
                {"salesAmount":1234.56,"orderCount":8,"inventoryAlerts":2,"customerCount":0,"recentOrders":"合成采购摘要"}
                """));
    }

    @Test
    void requiresJwtEvenWhenDevelopmentAnonymousChatIsEnabled() throws Exception {
        assertThat(post(null, "{}").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post("not-a-jwt", "{}").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post(token("alice", "tenant-other"), "{\"tenantId\":\"tenant-a\"}").getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(CALLS.get()).isZero();
    }

    @Test
    void invalidPayloadDoesNotReachModel() throws Exception {
        String jwt = token("alice", "tenant-a");
        for (String input : List.of("[]", "null", "{\"salesAmount\":\"abc\"}", "{\"orderCount\":2.5}",
                "{\"recentOrders\":\"" + "x".repeat(4001) + "\"}")) {
            assertThat(post(jwt, input).getStatusCode()).as(input.length() > 100 ? "超长摘要" : input)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(CALLS.get()).isZero();
    }

    @Test
    void providerErrorsAndBlankAnswersKeepFailureEnvelope() throws Exception {
        String jwt = token("alice", "tenant-a");
        STATUS.set(502);
        REPLY.set("synthetic-upstream-details");
        var failed = post(jwt, "{}");
        assertFailure(failed);
        assertThat(failed.getBody()).doesNotContain("synthetic-upstream-details");

        STATUS.set(200);
        REPLY.set(SUCCESS.replace(ANSWER, " "));
        assertFailure(post(jwt, "{}"));
        assertThat(CALLS.get()).isEqualTo(2);
    }

    private static void assertFailure(ResponseEntity<String> result) throws IOException {
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = JSON.readTree(result.getBody());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("analysis").asText()).isNotBlank();
        assertThat(Instant.parse(body.path("timestamp").asText())).isNotNull();
    }

    private ResponseEntity<String> post(String token, String body) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) headers.setBearerAuth(token);
        return rest.postForEntity(ChatPaths.ANALYZE_DASHBOARD, new HttpEntity<>(body, headers), String.class);
    }

    private static String token(String user, String tenant) throws Exception {
        var claims = new JWTClaimsSet.Builder()
                .issuer("test-issuer").audience("test-audience")
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim(PilotSubject.NAMESPACED_NAME, user).claim("TenantId", tenant).build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner("synthetic-pilot-jwt-secret-32bytes!"));
        return jwt.serialize();
    }

    private static HttpServer startModel() {
        try {
            var model = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            model.createContext("/chat/completions", exchange -> {
                try (exchange) {
                    CALLS.incrementAndGet();
                    REQUEST.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                    byte[] body = REPLY.get().getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(STATUS.get(), body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            model.start();
            return model;
        } catch (IOException ex) {
            throw new IllegalStateException("无法启动本机合成模型", ex);
        }
    }
}
