package com.ainativeerp.controller.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

import com.ainativeerp.config.AiProperties;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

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
        "erp.sales-pilot.allowed-identities=pilot.user@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
        "erp.ai.chat.provider=DeepSeek",
        "erp.ai.chat.endpoint=https://api.deepseek.com/chat/completions",
        "erp.ai.chat.model=deepseek-chat",
        "erp.ai.chat.api-key="
})
class ChatHealthEndpointTest {

    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final String ISSUER = "test-issuer";
    private static final String AUDIENCE = "test-audience";
    private static final String TENANT_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String API_KEY = "synthetic-deepseek-key-do-not-leak";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private AiProperties aiProperties;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void resetChatConfig() {
        aiProperties.getChat().setProvider("DeepSeek");
        aiProperties.getChat().setModel("deepseek-chat");
        aiProperties.getChat().setEndpoint("https://api.deepseek.com/chat/completions");
        aiProperties.getChat().setApiKey("");
    }

    @Test
    void missingTokenIsUnauthorized() {
        ResponseEntity<String> response = exchange(null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().get(HttpHeaders.WWW_AUTHENTICATE)).containsExactly("Bearer");
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE)).isNull();
        assertThat(response.getBody()).isNullOrEmpty();
    }

    @Test
    void tokenOutsideAllowListIsForbidden() throws Exception {
        ResponseEntity<String> response = exchange(token("other.user", TENANT_A));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("status").asInt()).isEqualTo(403);
        assertThat(json.get("detail").asText()).isEqualTo("无权读取模型配置");
    }

    @Test
    void missingKeyReturns503WithReadableReason() throws Exception {
        aiProperties.getChat().setApiKey("");

        ResponseEntity<String> response = exchange(token("pilot.user", TENANT_A));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertContentTypeJsonUtf8(response);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("provider").asText()).isEqualTo("DeepSeek");
        assertThat(json.get("model").asText()).isEqualTo("deepseek-chat");
        assertThat(json.get("endpoint").asText()).isEqualTo("https://api.deepseek.com/chat/completions");
        assertThat(json.get("configOk").asBoolean()).isFalse();
        assertThat(json.get("reason").asText()).contains("DEEPSEEK_API_KEY");
        assertThat(response.getBody()).doesNotContain("apiKey").doesNotContain("api-key");
    }

    @Test
    void validTokenWithKeyReturns200WithoutSecret() throws Exception {
        aiProperties.getChat().setApiKey(API_KEY);

        ResponseEntity<String> response = exchange(token("pilot.user", TENANT_A));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertContentTypeJsonUtf8(response);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.fieldNames()).toIterable().containsExactly("provider", "model", "endpoint", "configOk");
        assertThat(json.get("provider").asText()).isEqualTo("DeepSeek");
        assertThat(json.get("model").asText()).isEqualTo("deepseek-chat");
        assertThat(json.get("endpoint").asText()).isEqualTo("https://api.deepseek.com/chat/completions");
        assertThat(json.get("configOk").asBoolean()).isTrue();
        assertThat(response.getBody()).doesNotContain(API_KEY).doesNotContain("apiKey").doesNotContain("api-key");
    }

    @Test
    void ollamaProviderNeedsNoKey() throws Exception {
        aiProperties.getChat().setProvider("Ollama");
        aiProperties.getChat().setApiKey("");

        ResponseEntity<String> response = exchange(token("pilot.user", TENANT_A));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("provider").asText()).isEqualTo("Ollama");
        assertThat(json.get("configOk").asBoolean()).isTrue();
    }

    private ResponseEntity<String> exchange(String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(ChatPaths.HEALTH, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    private static void assertContentTypeJsonUtf8(ResponseEntity<?> response) {
        String header = response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
        MediaType mediaType = MediaType.parseMediaType(header);
        assertThat(mediaType.getType()).isEqualTo("application");
        assertThat(mediaType.getSubtype()).isEqualTo("json");
        assertThat(mediaType.getCharset()).isEqualTo(StandardCharsets.UTF_8);
    }

    private static String token(String username, String tenantId) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .expirationTime(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
                .claim("role", "Admin")
                .claim("permission", "*");
        if (username != null) {
            claims.claim(PilotSubject.NAMESPACED_NAME, username);
        }
        if (tenantId != null) {
            claims.claim("TenantId", tenantId);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
