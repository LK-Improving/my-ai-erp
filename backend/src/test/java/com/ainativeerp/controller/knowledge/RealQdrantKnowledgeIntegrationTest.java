package com.ainativeerp.controller.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import com.ainativeerp.security.PilotSubject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 真实 Qdrant + 真实 Embedding 服务联调测试。
 * 默认跳过，不阻塞离线构建；通过 -Ds6.real.qdrant.url=http://127.0.0.1:16333 显式启用。
 */
@EnabledIfSystemProperty(named = "s6.real.qdrant.url", matches = ".+")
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
        "erp.ai.qdrant.knowledge-collection=s6_real_qdrant_verify"
})
class RealQdrantKnowledgeIntegrationTest {

    private static final String TENANT_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String TENANT_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private TestRestTemplate rest;

    @DynamicPropertySource
    static void qdrantEndpoint(DynamicPropertyRegistry registry) {
        String url = System.getProperty("s6.real.qdrant.url");
        if (url != null && !url.isBlank()) {
            registry.add("erp.ai.qdrant.endpoint", () -> url);
        }
    }

    @Test
    void realQdrantImportStatusAndSemanticSearchWorkEndToEnd() throws Exception {
        String tokenA = token("alice", TENANT_A, List.of("Knowledge.Read", "Knowledge.Write"));
        String tokenB = token("bob", TENANT_B, List.of("Knowledge.Read", "Knowledge.Write"));

        // 1. 初始集合未创建，状态安全返回 0
        ResponseEntity<String> initialStatus = exchange(HttpMethod.GET, KnowledgePaths.STATUS, tokenA, null);
        assertThat(initialStatus.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(initialStatus.getBody()).get("totalDocuments").asLong()).isZero();

        // 2. 租户 A 导入默认 6 篇中文 ERP 制度文档
        ResponseEntity<String> importA = exchange(
                HttpMethod.POST, KnowledgePaths.IMPORT + "?clearFirst=true", tokenA, null);
        assertThat(importA.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode importAJson = JSON.readTree(importA.getBody());
        assertThat(importAJson.get("success").asBoolean()).isTrue();
        assertThat(importAJson.get("imported").asInt()).isEqualTo(6);
        assertThat(importAJson.get("failed").asInt()).isZero();
        assertThat(importAJson.get("totalInDatabase").asLong()).isEqualTo(6L);

        // 3. 租户 B 导入 1 篇专属文档并带 clearFirst=true，确认不影响租户 A
        String bodyB = """
                {"documents":[{"title":"租户B保密审批规则","content":"租户B所有销售订单超过 10 万元需经总经理额外签字。"}]}
                """;
        ResponseEntity<String> importB = exchange(
                HttpMethod.POST, KnowledgePaths.IMPORT + "?clearFirst=true", tokenB, bodyB);
        assertThat(importB.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(JSON.readTree(importB.getBody()).get("imported").asInt()).isEqualTo(1);

        // 4. 校验真实 Qdrant 计数隔离
        assertThat(JSON.readTree(exchange(HttpMethod.GET, KnowledgePaths.STATUS, tokenA, null).getBody())
                .get("totalDocuments").asLong()).isEqualTo(6L);
        assertThat(JSON.readTree(exchange(HttpMethod.GET, KnowledgePaths.STATUS, tokenB, null).getBody())
                .get("totalDocuments").asLong()).isEqualTo(1L);

        // 5. 真实语义检索：租户 A 询问销售订单 10 万元审批，首条应命中「销售订单审批规范」且不泄露租户 B 文档
        ResponseEntity<String> searchA = exchange(
                HttpMethod.POST,
                "/api/tool-gateway/execute",
                tokenA,
                "{\"toolName\":\"query_knowledge\",\"parameters\":{\"query\":\"销售订单超过10万怎么审批\",\"topK\":3}}");
        assertThat(searchA.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode searchAJson = JSON.readTree(searchA.getBody());
        assertThat(searchAJson.get("success").asBoolean()).isTrue();
        assertThat(searchAJson.at("/data/resultCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(searchAJson.at("/data/results/0/title").asText()).isEqualTo("销售订单审批规范");
        assertThat(searchAJson.at("/data/results/0/score").asDouble()).isGreaterThanOrEqualTo(0.5);
        assertThat(searchA.getBody()).doesNotContain("租户B保密审批规则");

        // 6. 租户 B 检索只命中自己的文档，不泄露租户 A 文档
        ResponseEntity<String> searchB = exchange(
                HttpMethod.POST,
                "/api/tool-gateway/execute",
                tokenB,
                "{\"toolName\":\"query_knowledge\",\"parameters\":{\"query\":\"销售订单超过10万怎么审批\",\"topK\":3}}");
        assertThat(searchB.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode searchBJson = JSON.readTree(searchB.getBody());
        assertThat(searchBJson.get("success").asBoolean()).isTrue();
        assertThat(searchBJson.at("/data/resultCount").asInt()).isEqualTo(1);
        assertThat(searchBJson.at("/data/results/0/title").asText()).isEqualTo("租户B保密审批规则");
        assertThat(searchB.getBody()).doesNotContain("销售订单审批规范");
    }

    private ResponseEntity<String> exchange(HttpMethod method, String path, String token, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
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
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim("permission", permissions);
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        jwt.sign(new MACSigner("synthetic-pilot-jwt-secret-32bytes!"));
        return jwt.serialize();
    }
}
