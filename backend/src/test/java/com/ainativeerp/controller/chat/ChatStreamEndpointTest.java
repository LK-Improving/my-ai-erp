package com.ainativeerp.controller.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import com.ainativeerp.exception.ChatFailures;
import com.ainativeerp.model.chat.vo.ConversationMessageVO;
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
class ChatStreamEndpointTest {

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
    void missingTokenIs401BeforeAnyEvent() throws Exception {
        ResponseEntity<String> response = post(null, "{\"message\":\"hi\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getContentType()).isNotEqualTo(MediaType.TEXT_EVENT_STREAM);
        assertThat(response.getBody() == null || !response.getBody().contains("\"type\"")).isTrue();
        assertThat(history.listSessions("alice", "tenant-a", null, 20)).isEmpty();
    }

    @Test
    void outsiderIs403BeforeAnyEvent() throws Exception {
        ResponseEntity<String> response = post(token("mallory", "tenant-x"), "{\"message\":\"hi\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(String.valueOf(response.getHeaders().getContentType())).doesNotContain("text/event-stream");
        assertThat(events(response.getBody())).isEmpty();
    }

    @Test
    void streamEmitsMetaContentDoneAndPersistsFullAnswer() throws Exception {
        history.addMessage("conv-9", "user", "旧问题", "alice", "tenant-a");
        assistant.tokens("你", "好");

        ResponseEntity<String> response = post(
                token("alice", "tenant-a"),
                "{\"message\":\"查库存\",\"conversationId\":\"conv-9\",\"userId\":\"mallory\",\"tenantId\":\"tenant-x\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(String.valueOf(response.getHeaders().getContentType())).contains("text/event-stream");
        assertThat(response.getHeaders().getCacheControl()).contains("no-cache");
        List<JsonNode> events = events(response.getBody());
        assertThat(events).extracting(node -> node.get("type").asText())
                .containsExactly("meta", "content", "content", "done");
        assertThat(events.get(0).get("conversationId").asText()).isEqualTo("conv-9");
        assertThat(events.get(1).get("content").asText()).isEqualTo("你");
        assertThat(events.get(2).get("content").asText()).isEqualTo("好");
        assertThat(events.get(3).get("conversationId").asText()).isEqualTo("conv-9");

        assertThat(assistant.identities()).hasSize(1);
        assertThat(assistant.identities().get(0).userId()).isEqualTo("alice");
        assertThat(assistant.identities().get(0).tenantId()).isEqualTo("tenant-a");
        assertThat(assistant.historySizes()).containsExactly(1);

        List<ConversationMessageVO> messages = history.history("conv-9", "alice", "tenant-a", 20);
        assertThat(messages).extracting(ConversationMessageVO::role).containsExactly("user", "user", "assistant");
        assertThat(messages.get(1).content()).isEqualTo("查库存");
        assertThat(messages.get(2).content()).isEqualTo("你好");
        assertThat(history.history("conv-9", "bob", "tenant-b", 20)).isEmpty();
    }

    @Test
    void cancelKeepsUserMessageAndDropsPartialAssistant() throws Exception {
        assistant.tokens("半", "段");
        assistant.cancelAfterFirst();

        ResponseEntity<String> response = post(token("alice", "tenant-a"), "{\"message\":\"未等完\",\"conversationId\":\"conv-c\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(events(response.getBody())).extracting(node -> node.get("type").asText())
                .containsExactly("meta", "content");
        List<ConversationMessageVO> messages = history.history("conv-c", "alice", "tenant-a", 20);
        assertThat(messages).extracting(ConversationMessageVO::role).containsExactly("user");
        assertThat(messages.get(0).content()).isEqualTo("未等完");
    }

    @Test
    void modelErrorEmitsErrorAndDoesNotPersistAssistant() throws Exception {
        assistant.fail(new ChatFailures.ModelUnavailable("模型超时"));

        ResponseEntity<String> response = post(token("alice", "tenant-a"), "{\"message\":\"失败\",\"conversationId\":\"conv-e\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<JsonNode> events = events(response.getBody());
        assertThat(events).extracting(node -> node.get("type").asText()).containsExactly("meta", "error");
        assertThat(events.get(1).get("message").asText()).isEqualTo("模型超时");
        assertThat(history.history("conv-e", "alice", "tenant-a", 20))
                .extracting(ConversationMessageVO::role)
                .containsExactly("user");
    }

    private List<JsonNode> events(String body) throws Exception {
        List<JsonNode> events = new ArrayList<>();
        if (body == null || body.isBlank()) {
            return events;
        }
        for (String line : body.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("data:")) {
                continue;
            }
            events.add(objectMapper.readTree(trimmed.substring("data:".length()).trim()));
        }
        return events;
    }

    private ResponseEntity<String> post(String token, String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON));
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.postForEntity(ChatPaths.STREAM, new HttpEntity<>(body, headers), String.class);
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
