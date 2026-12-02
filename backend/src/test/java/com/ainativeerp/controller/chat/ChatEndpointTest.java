package com.ainativeerp.controller.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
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
        "erp.sales-pilot.allowed-identities=alice@tenant-a,bob@tenant-b",
        "erp.ai.chat.api-key=synthetic-deepseek-key",
        "erp.chat.allow-anonymous-dev=false"
})
@Import(ChatTestDoubles.class)
class ChatEndpointTest {

    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final String ISSUER = "test-issuer";
    private static final String AUDIENCE = "test-audience";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ChatTestDoubles.EchoAssistant assistant;

    @Autowired
    private ChatTestDoubles.InMemoryHistoryStore history;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void reset() {
        history.reset();
        assistant.reset();
    }

    @Test
    void missingTokenIsRejected() {
        assertThat(exchange(HttpMethod.POST, ChatPaths.SEND, null, "{\"message\":\"hi\"}").getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange(HttpMethod.GET, ChatPaths.CONVERSATIONS + "?userId=a&tenantId=b", null, null)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange(HttpMethod.GET, ChatPaths.HISTORY_PREFIX + "conv-1", null, null).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void sendUsesJwtIdentityAndIgnoresBodyIdentity() throws Exception {
        ResponseEntity<String> response = exchange(
                HttpMethod.POST,
                ChatPaths.SEND,
                token("alice", "tenant-a"),
                "{\"message\":\"查库存\",\"userId\":\"mallory\",\"tenantId\":\"tenant-x\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isTrue();
        assertThat(json.get("conversationId").asText()).isNotBlank();
        assertThat(json.get("message").asText()).contains("查库存");
        assertThat(json.get("timestamp").asText()).isNotBlank();

        assertThat(assistant.identities()).hasSize(1);
        assertThat(assistant.identities().get(0).userId()).isEqualTo("alice");
        assertThat(assistant.identities().get(0).tenantId()).isEqualTo("tenant-a");
    }

    @Test
    void sameConversationReadsBackPersistedHistory() throws Exception {
        String conversationId = sendAndGetId(token("alice", "tenant-a"), "第一句");

        ResponseEntity<String> response = exchange(
                HttpMethod.GET,
                ChatPaths.HISTORY_PREFIX + conversationId,
                token("alice", "tenant-a"),
                null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isTrue();
        assertThat(json.get("conversationId").asText()).isEqualTo(conversationId);
        JsonNode messages = json.get("messages");
        assertThat(messages.size()).isEqualTo(2);
        assertThat(messages.get(0).get("role").asText()).isEqualTo("user");
        assertThat(messages.get(0).get("content").asText()).isEqualTo("第一句");
        assertThat(messages.get(1).get("role").asText()).isEqualTo("assistant");
    }

    @Test
    void conversationsAreIsolatedBetweenTenants() throws Exception {
        String conversationId = sendAndGetId(token("alice", "tenant-a"), "甲的消息");

        ResponseEntity<String> aliceList = exchange(
                HttpMethod.GET, ChatPaths.CONVERSATIONS + "?source=assistant", token("alice", "tenant-a"), null);
        JsonNode aliceJson = objectMapper.readTree(aliceList.getBody());
        assertThat(aliceJson.get("sessions").size()).isEqualTo(1);
        assertThat(aliceJson.get("sessions").get(0).get("conversationId").asText()).isEqualTo(conversationId);

        ResponseEntity<String> bobList = exchange(
                HttpMethod.GET, ChatPaths.CONVERSATIONS + "?source=assistant", token("bob", "tenant-b"), null);
        assertThat(objectMapper.readTree(bobList.getBody()).get("sessions").size()).isZero();

        ResponseEntity<String> bobGet = exchange(
                HttpMethod.GET, ChatPaths.CONVERSATIONS_PREFIX + conversationId, token("bob", "tenant-b"), null);
        assertThat(bobGet.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(objectMapper.readTree(bobGet.getBody()).get("message").asText()).isEqualTo("会话不存在");

        ResponseEntity<String> bobHistory = exchange(
                HttpMethod.GET, ChatPaths.HISTORY_PREFIX + conversationId, token("bob", "tenant-b"), null);
        assertThat(objectMapper.readTree(bobHistory.getBody()).get("messages").size()).isZero();
    }

    @Test
    void conversationCrudShapesMatch() throws Exception {
        String token = token("alice", "tenant-a");

        ResponseEntity<String> created = exchange(
                HttpMethod.POST,
                ChatPaths.CONVERSATIONS,
                token,
                "{\"title\":\"新会话\",\"source\":\"assistant\"}");
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode createdJson = objectMapper.readTree(created.getBody());
        assertThat(createdJson.get("success").asBoolean()).isTrue();
        String conversationId = createdJson.get("session").get("conversationId").asText();
        assertThat(createdJson.get("session").get("title").asText()).isEqualTo("新会话");
        assertThat(createdJson.get("session").get("userId").asText()).isEqualTo("alice");
        assertThat(createdJson.get("session").get("tenantId").asText()).isEqualTo("tenant-a");

        ResponseEntity<String> emptyTitle = exchange(
                HttpMethod.PUT,
                ChatPaths.CONVERSATIONS_PREFIX + conversationId,
                token,
                "{\"title\":\"\"}");
        assertThat(emptyTitle.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(emptyTitle.getBody()).get("message").asText()).isEqualTo("标题不能为空");

        ResponseEntity<String> renamed = exchange(
                HttpMethod.PUT,
                ChatPaths.CONVERSATIONS_PREFIX + conversationId,
                token,
                "{\"title\":\"改名后\"}");
        assertThat(renamed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(renamed.getBody()).get("session").get("title").asText()).isEqualTo("改名后");

        ResponseEntity<String> missing = exchange(
                HttpMethod.GET, ChatPaths.CONVERSATIONS_PREFIX + "conv-missing", token, null);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        ResponseEntity<String> deleted = exchange(
                HttpMethod.DELETE, ChatPaths.CONVERSATIONS_PREFIX + conversationId, token, null);
        assertThat(deleted.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(deleted.getBody()).get("message").asText()).isEqualTo("会话已删除");

        ResponseEntity<String> deleteAgain = exchange(
                HttpMethod.DELETE, ChatPaths.CONVERSATIONS_PREFIX + conversationId, token, null);
        assertThat(deleteAgain.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(objectMapper.readTree(deleteAgain.getBody()).get("message").asText())
                .isEqualTo("会话不存在或无权删除");
    }

    @Test
    void clearHistoryDeletesOwnMessagesOnly() throws Exception {
        String token = token("alice", "tenant-a");
        String conversationId = sendAndGetId(token, "待清空");

        ResponseEntity<String> cleared = exchange(
                HttpMethod.DELETE, ChatPaths.HISTORY_PREFIX + conversationId, token, null);
        assertThat(cleared.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(cleared.getBody()).get("message").asText())
                .isEqualTo("对话 " + conversationId + " 历史已清空");

        List<?> remaining = history.history(conversationId, "alice", "tenant-a", 20);
        assertThat(remaining).isEmpty();
    }

    private String sendAndGetId(String token, String message) throws Exception {
        ResponseEntity<String> response = exchange(
                HttpMethod.POST,
                ChatPaths.SEND,
                token,
                objectMapper.writeValueAsString(java.util.Map.of("message", message)));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(response.getBody()).get("conversationId").asText();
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
