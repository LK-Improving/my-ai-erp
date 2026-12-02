package com.ainativeerp.service.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.ainativeerp.model.agent.AgentEvent;
import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.model.agent.TraceStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@EnabledIfEnvironmentVariable(named = "ERP_S4_ISOLATED_TEST_PORT", matches = "[0-9]{4,5}")
@SpringBootTest(properties = {
        "spring.profiles.active=postgres,sales-pilot",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:${ERP_S4_ISOLATED_TEST_PORT}/s4_isolated?currentSchema=erp",
        "spring.datasource.username=s4_isolated",
        "spring.datasource.password=synthetic-local-only",
        "erp.sales-pilot.jwt-secret=synthetic-pilot-jwt-secret-32bytes!",
        "erp.sales-pilot.jwt-issuer=test-issuer",
        "erp.sales-pilot.jwt-audience=test-audience",
        "erp.sales-pilot.allowed-identities=alice@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa,bob@bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
})
class AgentTelemetryPostgresTest {

    private static final String TENANT_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String TENANT_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";

    @Autowired
    private AgentEventBus eventBus;

    @Autowired
    private AgentTraceService traceService;

    @Test
    void eventsAndTracesSurviveMemoryResetWithTenantAndOwnerIsolation() {
        eventBus.publish(new AgentEvent("stock_alert", "InventoryMonitor", Map.of("sku", "A-1"), Instant.now(), "corr-a"), TENANT_A);
        eventBus.publish(new AgentEvent("order_approved", "SalesService", Map.of("orderNo", "SO-B"), Instant.now(), "corr-b"), TENANT_B);

        AgentTrace traceA = traceService.startTrace("conv-a", "查库存", "alice", TENANT_A);
        traceService.recordToolCall(traceA, "query_inventory", "ChatAssistant", Duration.ofMillis(12), true, null);
        traceService.recordAgentInvocation(traceA, "ChatAssistant", Duration.ofMillis(45), true, null);
        traceService.completeTrace(traceA, "库存充足");

        AgentTrace traceB = traceService.startTrace("conv-b", "查订单", "bob", TENANT_B);
        traceService.failTrace(traceB, "超时");

        // 模拟进程重启：清空内存缓存
        eventBus.clearRecentEvents();
        traceService.clear();

        List<AgentEvent> eventsA = eventBus.getRecentEvents(10, TENANT_A);
        assertThat(eventsA).singleElement().satisfies(e -> {
            assertThat(e.eventName()).isEqualTo("stock_alert");
            assertThat(e.correlationId()).isEqualTo("corr-a");
            assertThat(e.data()).containsEntry("sku", "A-1");
        });
        assertThat(eventBus.getRecentEvents(10, TENANT_B))
                .singleElement()
                .extracting(AgentEvent::eventName)
                .isEqualTo("order_approved");

        AgentTrace reloadedA = traceService.getTrace(traceA.traceId(), "alice", TENANT_A);
        assertThat(reloadedA).isNotNull();
        assertThat(reloadedA.status()).isEqualTo(TraceStatus.COMPLETED);
        assertThat(reloadedA.finalResponse()).isEqualTo("库存充足");
        assertThat(reloadedA.toolSteps()).singleElement().satisfies(step -> assertThat(step.toolName()).isEqualTo("query_inventory"));
        assertThat(reloadedA.agentSteps()).singleElement().satisfies(step -> assertThat(step.agentName()).isEqualTo("ChatAssistant"));

        // 跨租户/跨用户不可见
        assertThat(traceService.getTrace(traceA.traceId(), "bob", TENANT_B)).isNull();
        assertThat(traceService.getTrace(traceA.traceId(), "other", TENANT_A)).isNull();
        assertThat(traceService.getRecentTraces("conv-a", 10, "alice", TENANT_A)).hasSize(1);
        assertThat(traceService.getRecentTraces(null, 10, "bob", TENANT_B))
                .singleElement()
                .satisfies(t -> assertThat(t.status()).isEqualTo(TraceStatus.FAILED));
    }
}
