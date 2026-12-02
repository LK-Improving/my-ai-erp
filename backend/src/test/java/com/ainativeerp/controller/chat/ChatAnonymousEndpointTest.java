package com.ainativeerp.controller.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
        "erp.sales-pilot.allowed-identities=alice@tenant-a",
        "erp.ai.chat.api-key=synthetic-deepseek-key",
        "erp.chat.allow-anonymous-dev=true"
})
@Import(ChatTestDoubles.class)
class ChatAnonymousEndpointTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ChatTestDoubles.EchoAssistant assistant;

    @Autowired
    private ChatTestDoubles.InMemoryHistoryStore history;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void healthWithoutTokenIsUnauthorizedInsteadOfServerError() {
        ResponseEntity<String> response = exchange(HttpMethod.GET, ChatPaths.HEALTH, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
    }

    @Test
    void conversationListAndCreateRequireIdentityWhenAnonymous() throws Exception {
        ResponseEntity<String> list = exchange(
                HttpMethod.GET, ChatPaths.CONVERSATIONS + "?source=assistant", null);
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(list.getBody()).get("message").asText())
                .isEqualTo("userId 与 tenantId 不能为空");

        ResponseEntity<String> create = exchange(HttpMethod.POST, ChatPaths.CONVERSATIONS, "{}");
        assertThat(create.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(create.getBody()).get("message").asText())
                .isEqualTo("userId 与 tenantId 不能为空");

        ResponseEntity<String> delete = exchange(
                HttpMethod.DELETE, ChatPaths.CONVERSATIONS_PREFIX + "conv-1", null);
        assertThat(delete.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(delete.getBody()).get("message").asText())
                .isEqualTo("userId 不能为空");
    }

    @Test
    void anonymousSendFallsBackToDemoIdentity() throws Exception {
        ResponseEntity<String> response = exchange(
                HttpMethod.POST, ChatPaths.SEND,
                "{\"message\":\"演示\",\"userId\":\"alice\",\"tenantId\":\"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isTrue();
        assertThat(assistant.identities()).isNotEmpty();
        assertThat(assistant.identities().get(assistant.identities().size() - 1).userId()).isEqualTo("demo-user");
        assertThat(assistant.identities().get(assistant.identities().size() - 1).tenantId())
                .isEqualTo("demo-tenant");
    }

    @Test
    void anonymousListWorksWithExplicitIdentity() throws Exception {
        ResponseEntity<String> response = exchange(
                HttpMethod.GET,
                ChatPaths.CONVERSATIONS + "?userId=demo-user&tenantId=demo-tenant&source=assistant",
                null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(response.getBody()).get("success").asBoolean()).isTrue();
    }

    @Test
    void anonymousConversationsCannotAccessOrDeleteExternalUserSessions() throws Exception {
        history.reset();
        history.createSession("alice", "tenant-a", "外部用户会话", "assistant", "conv-alice-1");

        ResponseEntity<String> list = exchange(
                HttpMethod.GET,
                ChatPaths.CONVERSATIONS + "?userId=alice&tenantId=tenant-a&source=assistant",
                null);
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(list.getBody()).get("sessions")).isEmpty();

        ResponseEntity<String> delete = exchange(
                HttpMethod.DELETE,
                ChatPaths.CONVERSATIONS_PREFIX + "conv-alice-1?userId=alice",
                null);
        assertThat(delete.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(history.getSession("conv-alice-1", "alice", "tenant-a")).isNotNull();
    }

    private ResponseEntity<String> exchange(HttpMethod method, String path, String body) {
        HttpHeaders headers = new HttpHeaders();
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return rest.exchange(path, method, new HttpEntity<>(body, headers), String.class);
    }
}
