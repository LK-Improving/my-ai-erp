package com.ainativeerp.controller.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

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
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * S6 知识库导入、状态查询与检索闭环集成测试（本机内存态 Qdrant + Embedding HTTP 替身）。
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
        "erp.sales-pilot.allowed-identities=alice@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa,bob@bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb",
        "erp.ai.embedding.provider=Ollama",
        "erp.ai.embedding.dimensions=2",
        "erp.ai.qdrant.knowledge-collection=erp_knowledge_articles_test"
})
class KnowledgeImportAndStatusEndpointTest {

    private static final String TENANT_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String TENANT_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final String COLLECTION = "erp_knowledge_articles_test";
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final AtomicBoolean COLLECTION_CREATED = new AtomicBoolean(false);
    private static final Map<String, Map<String, Object>> POINTS = new ConcurrentHashMap<>();
    private static final HttpServer QDRANT_AND_EMBEDDING = startFakeUpstream();

    @Autowired
    private TestRestTemplate rest;

    @DynamicPropertySource
    static void endpoints(DynamicPropertyRegistry registry) {
        String base = "http://127.0.0.1:" + QDRANT_AND_EMBEDDING.getAddress().getPort();
        registry.add("erp.ai.embedding.endpoint", () -> base + "/api/embeddings");
        registry.add("erp.ai.qdrant.endpoint", () -> base);
    }

    @BeforeEach
    void reset() {
        COLLECTION_CREATED.set(false);
        POINTS.clear();
    }

    @AfterAll
    static void stop() {
        QDRANT_AND_EMBEDDING.stop(0);
    }

    @Test
    void enforcesAuthAllowListAndExplicitPermissions() throws Exception {
        assertThat(rest.getForEntity(KnowledgePaths.STATUS, String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        String readOnlyToken = token("alice", TENANT_A, List.of("Knowledge.Read"));
        ResponseEntity<String> writeDenied = exchange(
                HttpMethod.POST, KnowledgePaths.IMPORT, readOnlyToken, null);
        assertThat(writeDenied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        String noPermToken = token("alice", TENANT_A, List.of());
        ResponseEntity<String> readDenied = exchange(
                HttpMethod.GET, KnowledgePaths.STATUS, noPermToken, null);
        assertThat(readDenied.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void importDefaultArticlesThenStatusAndSearchSucceedWithTenantIsolation() throws Exception {
        String tokenA = token("alice", TENANT_A, List.of("Knowledge.Read", "Knowledge.Write"));
        String tokenB = token("bob", TENANT_B, List.of("Knowledge.Read", "Knowledge.Write"));

        // 集合尚未创建时，status 安全返回 0
        ResponseEntity<String> initialStatus = exchange(HttpMethod.GET, KnowledgePaths.STATUS, tokenA, null);
        assertThat(initialStatus.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(initialStatus.getBody()).get("totalDocuments").asLong()).isZero();

        // 租户 A 导入内置默认文档
        ResponseEntity<String> importA = exchange(HttpMethod.POST, KnowledgePaths.IMPORT, tokenA, null);
        assertThat(importA.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode importAJson = JSON.readTree(importA.getBody());
        assertThat(importAJson.get("success").asBoolean()).isTrue();
        assertThat(importAJson.get("imported").asInt()).isEqualTo(6);
        assertThat(importAJson.get("failed").asInt()).isZero();
        assertThat(importAJson.get("totalInDatabase").asLong()).isEqualTo(6L);
        assertThat(COLLECTION_CREATED).isTrue();

        // 租户 B 导入 1 篇自定义文档，并带 clearFirst=true 重建，不影响租户 A
        String bodyB = """
                {"documents":[{"title":"租户B专属手册","content":"这是租户B的报销与采购流程说明。"}]}
                """;
        ResponseEntity<String> importB = exchange(
                HttpMethod.POST, KnowledgePaths.IMPORT + "?clearFirst=true", tokenB, bodyB);
        assertThat(importB.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode importBJson = JSON.readTree(importB.getBody());
        assertThat(importBJson.get("imported").asInt()).isEqualTo(1);
        assertThat(importBJson.get("totalInDatabase").asLong()).isEqualTo(1L);

        // 校验租户 A 与租户 B 的 status 计数严格隔离
        JsonNode statusA = JSON.readTree(exchange(HttpMethod.GET, KnowledgePaths.STATUS, tokenA, null).getBody());
        JsonNode statusB = JSON.readTree(exchange(HttpMethod.GET, KnowledgePaths.STATUS, tokenB, null).getBody());
        assertThat(statusA.get("totalDocuments").asLong()).isEqualTo(6L);
        assertThat(statusB.get("totalDocuments").asLong()).isEqualTo(1L);

        // 通过 query_knowledge 工具检索，租户 A 只能搜到自己的文档
        ResponseEntity<String> searchA = exchange(
                HttpMethod.POST,
                "/api/tool-gateway/execute",
                tokenA,
                "{\"toolName\":\"query_knowledge\",\"parameters\":{\"query\":\"审批流程\",\"topK\":3}}");
        assertThat(searchA.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode searchAJson = JSON.readTree(searchA.getBody());
        assertThat(searchAJson.get("success").asBoolean()).isTrue();
        assertThat(searchAJson.at("/data/resultCount").asInt()).isEqualTo(3);
        assertThat(searchA.getBody()).doesNotContain("租户B专属手册");
    }

    @Test
    void invalidImportPayloadReturnsBadRequest() throws Exception {
        String tokenA = token("alice", TENANT_A, List.of("Knowledge.Write"));
        ResponseEntity<String> emptyTitle = exchange(
                HttpMethod.POST, KnowledgePaths.IMPORT, tokenA, "{\"documents\":[{\"title\":\" \",\"content\":\"内容\"}]}");
        assertThat(emptyTitle.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<String> badDocsType = exchange(
                HttpMethod.POST, KnowledgePaths.IMPORT, tokenA, "{\"documents\":\"not-an-array\"}");
        assertThat(badDocsType.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private ResponseEntity<String> exchange(HttpMethod method, String path, String token, String body) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
    }

    private static String token(String username, String tenantId, List<String> permissions) throws Exception {
        var claims = new JWTClaimsSet.Builder()
                .issuer("test-issuer")
                .audience("test-audience")
                .claim(PilotSubject.NAMESPACED_NAME, username)
                .claim("TenantId", tenantId)
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
        if (permissions != null && !permissions.isEmpty()) {
            claims.claim("permission", permissions);
        }
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        jwt.sign(new MACSigner("synthetic-pilot-jwt-secret-32bytes!"));
        return jwt.serialize();
    }

    private static HttpServer startFakeUpstream() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/embeddings", ex -> writeJson(ex, 200, "{\"embedding\":[0.6,0.8]}"));
            server.createContext("/collections/" + COLLECTION, KnowledgeImportAndStatusEndpointTest::handleQdrant);
            server.start();
            return server;
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void handleQdrant(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        String base = "/collections/" + COLLECTION;
        if (path.equals(base)) {
            if ("GET".equals(method)) {
                if (COLLECTION_CREATED.get()) {
                    writeJson(exchange, 200, "{\"result\":{\"status\":\"green\"}}");
                } else {
                    writeJson(exchange, 404, "{\"status\":{\"error\":\"Not found\"}}");
                }
                return;
            }
            if ("PUT".equals(method)) {
                COLLECTION_CREATED.set(true);
                writeJson(exchange, 200, "{\"result\":true}");
                return;
            }
        }
        if (!COLLECTION_CREATED.get()) {
            writeJson(exchange, 404, "{\"status\":{\"error\":\"Collection not found\"}}");
            return;
        }
        JsonNode body = JSON.readTree(exchange.getRequestBody());
        if (path.equals(base + "/points") && "PUT".equals(method)) {
            for (JsonNode pt : body.path("points")) {
                Map<String, Object> saved = new LinkedHashMap<>();
                saved.put("tenantId", pt.at("/payload/tenantId").asText());
                saved.put("documentType", pt.at("/payload/documentType").asText());
                saved.put("title", pt.at("/payload/title").asText());
                saved.put("content", pt.at("/payload/content").asText());
                POINTS.put(pt.get("id").asText(), saved);
            }
            writeJson(exchange, 200, "{\"result\":{\"status\":\"completed\"}}");
            return;
        }
        if (path.equals(base + "/points/delete") && "POST".equals(method)) {
            String tenant = filterValue(body, "tenantId");
            String docType = filterValue(body, "documentType");
            POINTS.entrySet().removeIf(e ->
                    tenant.equals(e.getValue().get("tenantId")) && docType.equals(e.getValue().get("documentType")));
            writeJson(exchange, 200, "{\"result\":{\"status\":\"completed\"}}");
            return;
        }
        if (path.equals(base + "/points/count") && "POST".equals(method)) {
            String tenant = filterValue(body, "tenantId");
            String docType = filterValue(body, "documentType");
            long count = POINTS.values().stream()
                    .filter(p -> tenant.equals(p.get("tenantId")) && docType.equals(p.get("documentType")))
                    .count();
            writeJson(exchange, 200, "{\"result\":{\"count\":" + count + "}}");
            return;
        }
        if (path.equals(base + "/points/search") && "POST".equals(method)) {
            String tenant = filterValue(body, "tenantId");
            String docType = filterValue(body, "documentType");
            int limit = body.path("limit").asInt(3);
            List<Map<String, Object>> results = new ArrayList<>();
            for (Map<String, Object> payload : POINTS.values()) {
                if (tenant.equals(payload.get("tenantId")) && docType.equals(payload.get("documentType"))) {
                    results.add(Map.of("score", 0.92, "payload", payload));
                    if (results.size() >= limit) {
                        break;
                    }
                }
            }
            writeJson(exchange, 200, JSON.writeValueAsString(Map.of("result", results)));
            return;
        }
        writeJson(exchange, 404, "{\"status\":{\"error\":\"Unhandled\"}}");
    }

    private static String filterValue(JsonNode body, String key) {
        for (JsonNode cond : body.at("/filter/must")) {
            if (key.equals(cond.path("key").asText())) {
                return cond.at("/match/value").asText();
            }
        }
        return "";
    }

    private static void writeJson(HttpExchange exchange, int status, String json) throws IOException {
        try (exchange) {
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
