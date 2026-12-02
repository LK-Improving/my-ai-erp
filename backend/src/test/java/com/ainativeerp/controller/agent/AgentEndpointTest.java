package com.ainativeerp.controller.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import com.ainativeerp.controller.chat.ChatPaths;
import com.ainativeerp.controller.chat.ChatTestDoubles;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.agent.AgentEventBus;
import com.ainativeerp.service.agent.AgentEventSubscriptions;
import com.ainativeerp.service.agent.AgentTraceService;
import com.ainativeerp.service.chat.ChatAssistant;
import com.ainativeerp.service.chat.ChatTurn;
import com.ainativeerp.service.tool.ReadOnlyToolHandler;
import com.ainativeerp.service.tool.ToolExecutionRuntime;
import com.ainativeerp.service.tool.ToolPermissionGuard;
import com.ainativeerp.service.tool.ToolRegistry;
import com.ainativeerp.service.tool.ToolResults;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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
        "erp.sales-pilot.allowed-identities=alice@tenant-a,bob@tenant-b,charlie@tenant-a",
        "erp.ai.chat.api-key=synthetic-deepseek-key",
        "erp.chat.allow-anonymous-dev=false"
})
@Import(AgentEndpointTest.ToolInvokingChatConfig.class)
class AgentEndpointTest {

    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final String ISSUER = "test-issuer";
    private static final String AUDIENCE = "test-audience";

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private AgentEventBus eventBus;

    @Autowired
    private AgentTraceService traceService;

    @Autowired
    private ChatTestDoubles.InMemoryHistoryStore historyStore;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void reset() {
        eventBus.clearRecentEvents();
        traceService.clear();
        historyStore.reset();
    }

    @Test
    void missingTokenIs401AcrossAllAgentEndpoints() {
        assertUnauthorized(exchange(HttpMethod.GET, AgentPaths.EVENT, null, null));
        assertUnauthorized(exchange(HttpMethod.GET, AgentPaths.EVENT_SUBSCRIPTIONS, null, null));
        assertUnauthorized(exchange(HttpMethod.POST, AgentPaths.EVENT_TRIGGER, null, "{\"eventName\":\"stock_alert\"}"));
        assertUnauthorized(exchange(HttpMethod.GET, AgentPaths.TRACE, null, null));
        assertUnauthorized(exchange(HttpMethod.GET, AgentPaths.TRACE + "/unknown-id", null, null));
    }

    @Test
    void tokenOutsideAllowListIs403() throws Exception {
        ResponseEntity<String> response = exchange(
                HttpMethod.GET, AgentPaths.EVENT_SUBSCRIPTIONS, token("mallory", "tenant-x"), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("status").asInt()).isEqualTo(403);
        assertThat(json.get("detail").asText()).isEqualTo("无权访问 Agent 观测接口");
    }

    @Test
    void subscriptionsMatchInitializationAndTriggerAppearsInRecentEvents() throws Exception {
        String jwt = token("alice", "tenant-a");

        ResponseEntity<String> subsResponse = exchange(HttpMethod.GET, AgentPaths.EVENT_SUBSCRIPTIONS, jwt, null);
        assertThat(subsResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertContentTypeJsonUtf8(subsResponse);
        JsonNode subsJson = objectMapper.readTree(subsResponse.getBody());
        assertThat(subsJson.get("success").asBoolean()).isTrue();
        assertThat(subsJson.get("count").asInt()).isEqualTo(5);
        assertThat(texts(subsJson.get("items"))).containsExactlyElementsOf(AgentEventSubscriptions.DEFAULT_EVENTS);

        ResponseEntity<String> triggerResponse = exchange(
                HttpMethod.POST,
                AgentPaths.EVENT_TRIGGER,
                jwt,
                "{\"eventName\":\"stock_alert\",\"data\":{\"productCode\":\"P-001\",\"currentQuantity\":3}}");
        assertThat(triggerResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode triggerJson = objectMapper.readTree(triggerResponse.getBody());
        assertThat(triggerJson.get("success").asBoolean()).isTrue();
        assertThat(triggerJson.get("message").asText()).isEqualTo("事件 stock_alert 已触发");

        ResponseEntity<String> eventsResponse = exchange(HttpMethod.GET, AgentPaths.EVENT + "?limit=10", jwt, null);
        assertThat(eventsResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode eventsJson = objectMapper.readTree(eventsResponse.getBody());
        assertThat(eventsJson.get("success").asBoolean()).isTrue();
        assertThat(eventsJson.get("count").asInt()).isEqualTo(1);
        JsonNode first = eventsJson.get("items").get(0);
        assertThat(first.get("eventName").asText()).isEqualTo("stock_alert");
        assertThat(first.get("source").asText()).isEqualTo("manual-trigger");
        assertThat(first.get("data").get("productCode").asText()).isEqualTo("P-001");
        assertThat(first.get("correlationId").asText()).isNotBlank();
        assertThat(first.get("timestamp").isTextual()).isTrue();
        assertThat(Instant.parse(first.get("timestamp").asText())).isNotNull();
    }

    @Test
    void invalidTriggerRequestReturns400() throws Exception {
        String jwt = token("alice", "tenant-a");

        ResponseEntity<String> missingName = exchange(
                HttpMethod.POST, AgentPaths.EVENT_TRIGGER, jwt, "{\"source\":\"ops\"}");
        assertThat(missingName.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(missingName.getBody()).get("success").asBoolean()).isFalse();

        ResponseEntity<String> numericName = exchange(
                HttpMethod.POST, AgentPaths.EVENT_TRIGGER, jwt, "{\"eventName\":123}");
        assertThat(numericName.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(numericName.getBody()).get("success").asBoolean()).isFalse();

        ResponseEntity<String> booleanName = exchange(
                HttpMethod.POST, AgentPaths.EVENT_TRIGGER, jwt, "{\"eventName\":true}");
        assertThat(booleanName.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(booleanName.getBody()).get("success").asBoolean()).isFalse();

        ResponseEntity<String> badSource = exchange(
                HttpMethod.POST, AgentPaths.EVENT_TRIGGER, jwt, "{\"eventName\":\"stock_alert\",\"source\":[\"bad\"]}");
        assertThat(badSource.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(badSource.getBody()).get("success").asBoolean()).isFalse();

        ResponseEntity<String> badData = exchange(
                HttpMethod.POST, AgentPaths.EVENT_TRIGGER, jwt, "{\"eventName\":\"stock_alert\",\"data\":[]}");
        assertThat(badData.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(objectMapper.readTree(badData.getBody()).get("success").asBoolean()).isFalse();

        ResponseEntity<String> malformedJson = exchange(
                HttpMethod.POST, AgentPaths.EVENT_TRIGGER, jwt, "{not-valid-json");
        assertThat(malformedJson.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        JsonNode malformedNode = objectMapper.readTree(malformedJson.getBody());
        assertThat(malformedNode.get("success").asBoolean()).isFalse();
        assertThat(malformedNode.get("message").asText()).isNotBlank();
    }

    @Test
    void triggerAcceptsPascalCaseRequestFields() throws Exception {
        String jwt = token("alice", "tenant-a");

        ResponseEntity<String> trigger = exchange(
                HttpMethod.POST,
                AgentPaths.EVENT_TRIGGER,
                jwt,
                "{\"EventName\":\"stock_alert\",\"Source\":\"PascalOps\",\"Data\":{\"productCode\":\"P-9\"}}");
        assertThat(trigger.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(trigger.getBody()).get("success").asBoolean()).isTrue();

        ResponseEntity<String> events = exchange(HttpMethod.GET, AgentPaths.EVENT + "?limit=5", jwt, null);
        assertThat(events.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode first = objectMapper.readTree(events.getBody()).get("items").get(0);
        assertThat(first.get("eventName").asText()).isEqualTo("stock_alert");
        assertThat(first.get("source").asText()).isEqualTo("PascalOps");
        assertThat(first.get("data").get("productCode").asText()).isEqualTo("P-9");
    }

    @Test
    void tracesAndEventsAreIsolatedAcrossTenantsAndUsers() throws Exception {
        String aliceJwt = token("alice", "tenant-a");
        String charlieJwt = token("charlie", "tenant-a");
        String bobJwt = token("bob", "tenant-b");

        ResponseEntity<String> chatResponse = exchange(
                HttpMethod.POST,
                ChatPaths.SEND,
                aliceJwt,
                "{\"message\":\"租户A敏感查询\",\"conversationId\":\"conv-secret-a\"}");
        assertThat(chatResponse.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> aliceTraces = exchange(HttpMethod.GET, AgentPaths.TRACE, aliceJwt, null);
        JsonNode aliceTraceList = objectMapper.readTree(aliceTraces.getBody());
        assertThat(aliceTraceList.get("count").asInt()).isEqualTo(1);
        String aliceTraceId = aliceTraceList.get("items").get(0).get("traceId").asText();

        ResponseEntity<String> bobTraces = exchange(HttpMethod.GET, AgentPaths.TRACE, bobJwt, null);
        assertThat(bobTraces.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(bobTraces.getBody()).get("count").asInt()).isZero();

        ResponseEntity<String> bobDetail = exchange(HttpMethod.GET, AgentPaths.TRACE + "/" + aliceTraceId, bobJwt, null);
        assertThat(bobDetail.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        ResponseEntity<String> charlieTraces = exchange(HttpMethod.GET, AgentPaths.TRACE, charlieJwt, null);
        assertThat(charlieTraces.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(charlieTraces.getBody()).get("count").asInt()).isZero();

        ResponseEntity<String> charlieDetail = exchange(
                HttpMethod.GET, AgentPaths.TRACE + "/" + aliceTraceId, charlieJwt, null);
        assertThat(charlieDetail.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        ResponseEntity<String> trigger = exchange(
                HttpMethod.POST,
                AgentPaths.EVENT_TRIGGER,
                aliceJwt,
                "{\"eventName\":\"stock_alert\",\"data\":{\"productCode\":\"P-SECRET\"}}");
        assertThat(trigger.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> bobEvents = exchange(HttpMethod.GET, AgentPaths.EVENT, bobJwt, null);
        assertThat(bobEvents.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(bobEvents.getBody()).get("count").asInt()).isZero();

        ResponseEntity<String> charlieEvents = exchange(HttpMethod.GET, AgentPaths.EVENT, charlieJwt, null);
        assertThat(charlieEvents.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(charlieEvents.getBody()).get("count").asInt()).isEqualTo(1);
    }

    @Test
    void chatWithToolProducesTraceWithAgentAndToolSteps() throws Exception {
        String jwt = token("alice", "tenant-a");

        ResponseEntity<String> chatResponse = exchange(
                HttpMethod.POST,
                ChatPaths.SEND,
                jwt,
                "{\"message\":\"查螺栓库存\",\"conversationId\":\"conv-trace-1\"}");
        assertThat(chatResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(chatResponse.getBody()).get("success").asBoolean()).isTrue();

        ResponseEntity<String> listResponse = exchange(
                HttpMethod.GET, AgentPaths.TRACE + "?conversationId=conv-trace-1&limit=20", jwt, null);
        assertThat(listResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode listJson = objectMapper.readTree(listResponse.getBody());
        assertThat(listJson.get("success").asBoolean()).isTrue();
        assertThat(listJson.get("count").asInt()).isEqualTo(1);

        JsonNode summary = listJson.get("items").get(0);
        String traceId = summary.get("traceId").asText();
        assertThat(traceId).hasSize(32);
        assertThat(summary.get("conversationId").asText()).isEqualTo("conv-trace-1");
        assertThat(summary.get("userInput").asText()).isEqualTo("查螺栓库存");
        assertThat(summary.get("status").asInt()).isEqualTo(1);
        assertThat(summary.get("totalDurationMs").asDouble()).isGreaterThanOrEqualTo(0.0);
        assertThat(summary.get("agentCount").asInt()).isEqualTo(1);
        assertThat(summary.get("toolCount").asInt()).isEqualTo(1);

        ResponseEntity<String> detailResponse = exchange(
                HttpMethod.GET, AgentPaths.TRACE + "/" + traceId, jwt, null);
        assertThat(detailResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode detailJson = objectMapper.readTree(detailResponse.getBody());
        assertThat(detailJson.get("success").asBoolean()).isTrue();
        JsonNode item = detailJson.get("item");
        assertThat(item.get("traceId").asText()).isEqualTo(traceId);
        assertThat(item.get("status").asInt()).isEqualTo(1);
        assertThat(item.get("totalDuration").asText()).isNotBlank();
        assertThat(item.get("totalDurationMs").asDouble()).isGreaterThanOrEqualTo(0.0);

        JsonNode agentSteps = item.get("agentSteps");
        assertThat(agentSteps.size()).isEqualTo(1);
        assertThat(agentSteps.get(0).get("agentName").asText()).isEqualTo("ChatAssistant");
        assertThat(agentSteps.get(0).get("success").asBoolean()).isTrue();
        assertThat(agentSteps.get(0).get("duration").asText()).isNotBlank();
        assertThat(agentSteps.get(0).get("durationMs").asDouble()).isGreaterThanOrEqualTo(0.0);

        JsonNode toolSteps = item.get("toolSteps");
        assertThat(toolSteps.size()).isEqualTo(1);
        assertThat(toolSteps.get(0).get("toolName").asText()).isEqualTo("query_inventory");
        assertThat(toolSteps.get(0).get("agentName").asText()).isEqualTo("ChatAssistant");
        assertThat(toolSteps.get(0).get("success").asBoolean()).isTrue();
        assertThat(toolSteps.get(0).get("duration").asText()).isNotBlank();
        assertThat(toolSteps.get(0).get("durationMs").asDouble()).isGreaterThanOrEqualTo(0.0);
    }

    @Test
    void unknownTraceIdReturns404WithTraceIdInMessage() throws Exception {
        String missingId = "missing-trace-404";
        ResponseEntity<String> response = exchange(
                HttpMethod.GET, AgentPaths.TRACE + "/" + missingId, token("alice", "tenant-a"), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isFalse();
        assertThat(json.get("message").asText()).isEqualTo("追踪 " + missingId + " 不存在");
    }

    @Test
    void lowercaseAndMixedCaseRoutesAreAcceptedAndPreserveTraceIdCase() throws Exception {
        String jwt = token("alice", "tenant-a");

        assertThat(exchange(HttpMethod.GET, AgentPaths.EVENT_SUBSCRIPTIONS_LOWER, jwt, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(exchange(HttpMethod.GET, AgentPaths.TRACE_LOWER, jwt, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(exchange(HttpMethod.GET, "/api/agent/agentEvent", jwt, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(exchange(HttpMethod.GET, "/api/Agent/AgentEvent/Subscriptions", jwt, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(exchange(
                        HttpMethod.POST, "/api/agent/agentEvent/Trigger", jwt, "{\"eventName\":\"stock_alert\"}")
                .getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(exchange(HttpMethod.GET, "/api/agent/agentTrace", jwt, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        ResponseEntity<String> missingMixed = exchange(
                HttpMethod.GET, "/api/agent/agentTrace/Missing-Case-Id", jwt, null);
        assertThat(missingMixed.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(objectMapper.readTree(missingMixed.getBody()).get("message").asText())
                .isEqualTo("追踪 Missing-Case-Id 不存在");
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

    private static void assertUnauthorized(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().get(HttpHeaders.WWW_AUTHENTICATE)).containsExactly("Bearer");
        assertThat(response.getBody()).isNullOrEmpty();
    }

    private static void assertContentTypeJsonUtf8(ResponseEntity<?> response) {
        String header = response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
        MediaType mediaType = MediaType.parseMediaType(header);
        assertThat(mediaType.getType()).isEqualTo("application");
        assertThat(mediaType.getSubtype()).isEqualTo("json");
        assertThat(mediaType.getCharset()).isEqualTo(StandardCharsets.UTF_8);
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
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

    @TestConfiguration
    static class ToolInvokingChatConfig {

        @Bean
        @Primary
        ChatTestDoubles.InMemoryHistoryStore inMemoryHistoryStore() {
            return new ChatTestDoubles.InMemoryHistoryStore();
        }

        @Bean
        @Primary
        ToolExecutionRuntime stubToolRuntime(
                ToolRegistry registry, ToolPermissionGuard guard, AgentTraceService traceService) {
            ReadOnlyToolHandler inventoryStub = new ReadOnlyToolHandler() {
                @Override
                public String toolName() {
                    return "query_inventory";
                }

                @Override
                public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
                    return ToolResults.success(
                            "query_inventory", traceId, List.of(Map.of("productName", "螺栓", "quantityOnHand", 10)),
                            "库存查询成功", "返回 1 行");
                }
            };
            return new ToolExecutionRuntime(registry, guard, List.of(inventoryStub), traceService);
        }

        @Bean
        @Primary
        ChatAssistant toolInvokingAssistant(ToolExecutionRuntime toolRuntime) {
            return new ChatAssistant() {
                @Override
                public String answer(ToolIdentity identity, List<ChatTurn> history, String userInput) {
                    ToolResult result = toolRuntime.execute("query_inventory", Map.of("q", "螺栓"), identity);
                    return result.success() ? "库存共有 10 件螺栓" : "查询失败";
                }

                @Override
                public void streamAnswer(
                        ToolIdentity identity,
                        List<ChatTurn> history,
                        String userInput,
                        Consumer<String> onToken,
                        BooleanSupplier cancelled) {
                    onToken.accept(answer(identity, history, userInput));
                }
            };
        }
    }
}
