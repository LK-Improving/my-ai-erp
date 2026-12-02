package com.ainativeerp.service.agent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import com.ainativeerp.model.agent.AgentEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Agent 领域事件总线，对齐 .NET AgentEventBus 语义：
 * 内存缓存最近 100 条事件；在启用 PostgreSQL 持久化时同步落库 erp."AgentEvents"，重启不丢。
 */
@Service
@Profile("postgres & sales-pilot")
public class AgentEventBus {

    public static final int MAX_RECENT_EVENTS = 100;

    private static final Logger log = LoggerFactory.getLogger(AgentEventBus.class);

    private final Map<String, CopyOnWriteArrayList<Consumer<AgentEvent>>> handlers = new LinkedHashMap<>();
    private final Deque<ScopedEvent> recentEvents = new ArrayDeque<>(MAX_RECENT_EVENTS);
    private final AgentTelemetryStore store;

    public AgentEventBus() {
        this((AgentTelemetryStore) null);
    }

    @Autowired
    public AgentEventBus(ObjectProvider<AgentTelemetryStore> storeProvider) {
        this(storeProvider == null ? null : storeProvider.getIfAvailable());
    }

    AgentEventBus(AgentTelemetryStore store) {
        this.store = store;
    }

    private record ScopedEvent(String tenantId, AgentEvent event) {
    }

    public void subscribe(String eventName, Consumer<AgentEvent> handler) {
        Objects.requireNonNull(eventName, "eventName must not be null");
        Objects.requireNonNull(handler, "handler must not be null");
        synchronized (handlers) {
            handlers.computeIfAbsent(eventName, ignored -> new CopyOnWriteArrayList<>()).add(handler);
        }
        log.info("[EventBus] Subscribed to event: {}", eventName);
    }

    public void unsubscribe(String eventName, Consumer<AgentEvent> handler) {
        if (eventName == null || handler == null) {
            return;
        }
        synchronized (handlers) {
            CopyOnWriteArrayList<Consumer<AgentEvent>> list = handlers.get(eventName);
            if (list != null) {
                list.remove(handler);
                if (list.isEmpty()) {
                    handlers.remove(eventName);
                }
            }
        }
    }

    public void publish(AgentEvent event) {
        publish(event, null);
    }

    public void publish(AgentEvent event, String tenantId) {
        Objects.requireNonNull(event, "event must not be null");
        String normalizedTenant = tenantId == null || tenantId.isBlank() ? null : tenantId;
        synchronized (recentEvents) {
            recentEvents.addLast(new ScopedEvent(normalizedTenant, event));
            while (recentEvents.size() > MAX_RECENT_EVENTS) {
                recentEvents.removeFirst();
            }
        }
        if (store != null) {
            store.saveEvent(normalizedTenant, event);
        }

        log.info("[EventBus] Publishing event: {} from {}", event.eventName(), event.source());

        List<Consumer<AgentEvent>> snapshot;
        synchronized (handlers) {
            CopyOnWriteArrayList<Consumer<AgentEvent>> list = handlers.get(event.eventName());
            if (list == null || list.isEmpty()) {
                return;
            }
            snapshot = List.copyOf(list);
        }

        for (Consumer<AgentEvent> handler : snapshot) {
            try {
                handler.accept(event);
            } catch (RuntimeException ex) {
                log.error("[EventBus] Handler failed for event: {}", event.eventName(), ex);
            }
        }
    }

    public List<String> getSubscribedEvents() {
        synchronized (handlers) {
            List<String> names = new ArrayList<>();
            for (Map.Entry<String, CopyOnWriteArrayList<Consumer<AgentEvent>>> entry : handlers.entrySet()) {
                if (!entry.getValue().isEmpty()) {
                    names.add(entry.getKey());
                }
            }
            return Collections.unmodifiableList(names);
        }
    }

    public List<AgentEvent> getRecentEvents(int limit) {
        return getRecentEvents(limit, null);
    }

    public List<AgentEvent> getRecentEvents(int limit, String tenantId) {
        if (limit <= 0) {
            return List.of();
        }
        boolean filterTenant = tenantId != null;
        if (filterTenant && tenantId.isBlank()) {
            return List.of();
        }
        if (store != null) {
            var persisted = store.recentEvents(filterTenant ? tenantId : null, limit);
            if (persisted.isPresent()) {
                return persisted.get();
            }
        }
        List<ScopedEvent> snapshot;
        synchronized (recentEvents) {
            snapshot = new ArrayList<>(recentEvents);
        }
        List<AgentEvent> result = new ArrayList<>();
        for (int i = snapshot.size() - 1; i >= 0 && result.size() < limit; i--) {
            ScopedEvent entry = snapshot.get(i);
            if (!filterTenant || tenantId.equals(entry.tenantId())) {
                result.add(entry.event());
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * 清空最近事件（仅供测试隔离状态）。
     */
    public void clearRecentEvents() {
        synchronized (recentEvents) {
            recentEvents.clear();
        }
    }
}
