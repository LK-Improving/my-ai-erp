package com.ainativeerp.controller.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;

import com.ainativeerp.security.PilotSubject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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
        "erp.sales-pilot.allowed-identities=alice@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa,admin@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
        "erp.ai.embedding.provider=Ollama",
        "erp.ai.embedding.dimensions=2",
        "erp.ai.qdrant.knowledge-collection=synthetic_documents"
})
class KnowledgeSearchEndpointTest {
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicReference<JsonNode> EMBEDDING_REQUEST = new AtomicReference<>();
    private static final AtomicReference<JsonNode> SEARCH_REQUEST = new AtomicReference<>();
    private static final AtomicReference<String> VECTOR_RESPONSE = new AtomicReference<>();
    private static final AtomicReference<String> SEARCH_RESPONSE = new AtomicReference<>();
    private static final HttpServer UPSTREAM = startUpstream();

    @Autowired
    private TestRestTemplate rest;

    @DynamicPropertySource
    static void endpoints(DynamicPropertyRegistry registry) {
        String base = "http://127.0.0.1:" + UPSTREAM.getAddress().getPort();
        registry.add("erp.ai.embedding.endpoint", () -> base + "/api/embeddings");
        registry.add("erp.ai.qdrant.endpoint", () -> base);
    }

    @BeforeEach
    void reset() {
        EMBEDDING_REQUEST.set(null);
        SEARCH_REQUEST.set(null);
        VECTOR_RESPONSE.set("{\"embedding\":[0.2,0.8]}");
        SEARCH_RESPONSE.set("{\"result\":[]}");
    }

    @AfterAll
    static void stop() {
        UPSTREAM.stop(0);
    }

    @Test
    void knowledgeQueryUsesJwtTenantAndOnlyReturnsRelatedArticles() throws Exception {
        SEARCH_RESPONSE.set("""
                {"result":[
                {"score":0.9,"payload":{"tenantId":"%s","documentType":"knowledge_article","title":"合成制度","content":"合成片段"}},
                {"score":0.9,"payload":{"tenantId":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb","documentType":"knowledge_article","title":"其他租户","content":"不可返回"}},
                {"score":0.9,"payload":{"tenantId":"%s","documentType":"intent_sample","title":"意图样本","content":"不可返回"}},
                {"score":0.1,"payload":{"tenantId":"%s","documentType":"knowledge_article","title":"低相关","content":"不可返回"}}
                ]}
                """.formatted(TENANT, TENANT, TENANT));
        JsonNode result = execute("alice", true, """
                {"query":"请假制度","topK":5,"tenantId":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"}
                """);
        assertThat(result.path("success").asBoolean()).isTrue();
        assertThat(result.at("/data/resultCount").asInt()).isEqualTo(1);
        assertThat(result.at("/data/results/0/title").asText()).isEqualTo("合成制度");
        assertThat(result.toString()).doesNotContain("其他租户", "意图样本", "低相关");
        assertThat(EMBEDDING_REQUEST.get().path("prompt").asText()).isEqualTo("请假制度");
        assertThat(SEARCH_REQUEST.get().at("/filter/must/0/match/value").asText()).isEqualTo(TENANT);
        assertThat(SEARCH_REQUEST.get().at("/filter/must/1/match/value").asText()).isEqualTo("knowledge_article");
    }

    @Test
    void rejectsMissingPermissionAndInvalidParameterBeforeExternalRequests() throws Exception {
        assertThat(execute("admin", false, "{\"query\":\"合成\"}").path("errorCode").asText())
                .isEqualTo("PERMISSION_DENIED");
        assertThat(execute("alice", true, "{\"query\":\"合成\",\"topK\":1.5}").path("errorCode").asText())
                .isEqualTo("INVALID_ARGUMENT");
        assertThat(EMBEDDING_REQUEST.get()).isNull();
        assertThat(SEARCH_REQUEST.get()).isNull();
    }

    @Test
    void reportsEmptyResultAndRejectsWrongVectorDimension() throws Exception {
        JsonNode empty = execute("alice", true, "{\"query\":\"合成\"}");
        assertThat(empty.path("success").asBoolean()).isTrue();
        assertThat(empty.at("/data/resultCount").asInt()).isZero();
        SEARCH_REQUEST.set(null);
        VECTOR_RESPONSE.set("{\"embedding\":[0.2]}");
        JsonNode failure = execute("alice", true, "{\"query\":\"合成\"}");
        assertThat(failure.path("errorCode").asText()).isEqualTo("KNOWLEDGE_UNAVAILABLE");
        assertThat(SEARCH_REQUEST.get()).isNull();
    }

    private JsonNode execute(String user, boolean canRead, String parameters) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer("test-issuer").audience("test-audience")
                .claim(PilotSubject.NAMESPACED_NAME, user).claim("TenantId", TENANT)
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        if (canRead) claims.claim("permission", "Knowledge.Read");
        var token = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        token.sign(new MACSigner("synthetic-pilot-jwt-secret-32bytes!"));
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token.serialize());
        String body = "{\"toolName\":\"query_knowledge\",\"parameters\":" + parameters + "}";
        var reply = rest.postForEntity("/api/tool-gateway/execute", new HttpEntity<>(body, headers), String.class);
        assertThat(reply.getStatusCode().is2xxSuccessful()).isTrue();
        return JSON.readTree(reply.getBody());
    }

    private static HttpServer startUpstream() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/embeddings", x -> respond(x, EMBEDDING_REQUEST, VECTOR_RESPONSE));
            server.createContext("/collections/synthetic_documents/points/search", x -> respond(x, SEARCH_REQUEST, SEARCH_RESPONSE));
            server.start();
            return server;
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void respond(HttpExchange exchange, AtomicReference<JsonNode> request,
                                AtomicReference<String> response) throws IOException {
        try (exchange) {
            request.set(JSON.readTree(exchange.getRequestBody()));
            byte[] bytes = response.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
