package com.ainativeerp.service.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import com.ainativeerp.model.agent.AgentEvent;
import org.junit.jupiter.api.Test;

class AgentEventBusTest {

    @Test
    void publishDeliversToSubscribersAndKeepsRecentEventsNewestFirst() {
        AgentEventBus bus = new AgentEventBus();
        List<AgentEvent> received = new ArrayList<>();
        bus.subscribe("stock_alert", received::add);

        AgentEvent first = new AgentEvent("stock_alert", "test", Map.of("productCode", "P-1"), Instant.now(), "c-1");
        AgentEvent second = new AgentEvent("stock_alert", "test", Map.of("productCode", "P-2"), Instant.now(), "c-2");
        bus.publish(first);
        bus.publish(second);

        assertThat(received).containsExactly(first, second);
        assertThat(bus.getRecentEvents(10)).containsExactly(second, first);
        assertThat(bus.getRecentEvents(1)).containsExactly(second);
        assertThat(bus.getRecentEvents(0)).isEmpty();
    }

    @Test
    void failingHandlerDoesNotBlockSubsequentHandlersOrEventRecording() {
        AgentEventBus bus = new AgentEventBus();
        AtomicInteger secondCount = new AtomicInteger();
        bus.subscribe("order_approved", evt -> {
            throw new IllegalStateException("handler boom");
        });
        bus.subscribe("order_approved", evt -> secondCount.incrementAndGet());

        AgentEvent event = new AgentEvent("order_approved", "manual", Map.of("orderNo", "SO-1"), Instant.now(), "c-1");
        bus.publish(event);

        assertThat(secondCount).hasValue(1);
        assertThat(bus.getRecentEvents(5)).containsExactly(event);
    }

    @Test
    void recentEventsAreBoundedTo100AndEvictOldest() {
        AgentEventBus bus = new AgentEventBus();
        for (int i = 1; i <= 125; i++) {
            bus.publish(new AgentEvent("evt-" + i, "src", Map.of("seq", i), Instant.now(), "c-" + i));
        }

        List<AgentEvent> recent = bus.getRecentEvents(200);
        assertThat(recent).hasSize(AgentEventBus.MAX_RECENT_EVENTS);
        assertThat(recent.get(0).eventName()).isEqualTo("evt-125");
        assertThat(recent.get(99).eventName()).isEqualTo("evt-26");
    }

    @Test
    void unsubscribeRemovesEventFromActiveSubscriptions() {
        AgentEventBus bus = new AgentEventBus();
        Consumer<AgentEvent> handler = evt -> {};
        bus.subscribe("custom_event", handler);
        assertThat(bus.getSubscribedEvents()).containsExactly("custom_event");

        bus.unsubscribe("custom_event", handler);
        assertThat(bus.getSubscribedEvents()).isEmpty();
    }

    @Test
    void defaultSubscriptionsRegisterFiveDotNetEvents() {
        AgentEventBus bus = new AgentEventBus();
        AgentEventSubscriptions subscriptions = new AgentEventSubscriptions(bus);

        subscriptions.registerAll();

        assertThat(bus.getSubscribedEvents()).containsExactlyElementsOf(AgentEventSubscriptions.DEFAULT_EVENTS);
    }

    @Test
    void recentEventsRespectTenantIsolation() {
        AgentEventBus bus = new AgentEventBus();
        AgentEvent eventA = new AgentEvent("stock_alert", "src-a", Map.of(), Instant.now(), "c-a");
        AgentEvent eventB = new AgentEvent("order_approved", "src-b", Map.of(), Instant.now(), "c-b");
        bus.publish(eventA, "tenant-a");
        bus.publish(eventB, "tenant-b");

        assertThat(bus.getRecentEvents(10, "tenant-a")).containsExactly(eventA);
        assertThat(bus.getRecentEvents(10, "tenant-b")).containsExactly(eventB);
        assertThat(bus.getRecentEvents(10, "tenant-c")).isEmpty();
        assertThat(bus.getRecentEvents(10, "")).isEmpty();
    }
}
