package com.ainativeerp.service.agent;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.ainativeerp.model.agent.AgentStep;
import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.model.agent.ToolCallStep;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Agent 追踪服务，对齐 .NET AgentTraceService：
 * 内存缓存最近 200 条追踪；在启用 PostgreSQL 持久化时同步落库 erp."AgentTraces"，重启不丢。
 */
@Service
@Profile("postgres & sales-pilot")
public class AgentTraceService {

    public static final int MAX_TRACES = 200;

    private static final Logger log = LoggerFactory.getLogger(AgentTraceService.class);

    private static final Comparator<AgentTrace> NEWEST_FIRST = Comparator
            .comparing(AgentTrace::startTime)
            .thenComparingLong(AgentTrace::sequence)
            .reversed();

    private final Map<String, AgentTrace> traces = new ConcurrentHashMap<>();
    private final Deque<String> traceOrder = new ArrayDeque<>(MAX_TRACES);
    private final AtomicLong sequence = new AtomicLong();
    private final AgentTelemetryStore store;

    public AgentTraceService() {
        this((AgentTelemetryStore) null);
    }

    @Autowired
    public AgentTraceService(ObjectProvider<AgentTelemetryStore> storeProvider) {
        this(storeProvider == null ? null : storeProvider.getIfAvailable());
    }

    AgentTraceService(AgentTelemetryStore store) {
        this.store = store;
    }

    public AgentTrace startTrace(String conversationId, String userInput) {
        return startTrace(conversationId, userInput, null, null);
    }

    public AgentTrace startTrace(String conversationId, String userInput, String userId, String tenantId) {
        AgentTrace trace = new AgentTrace(
                conversationId, userInput, userId, tenantId, Instant.now(), sequence.incrementAndGet());
        synchronized (traceOrder) {
            traces.put(trace.traceId(), trace);
            traceOrder.addLast(trace.traceId());
            while (traceOrder.size() > MAX_TRACES) {
                String oldest = traceOrder.removeFirst();
                traces.remove(oldest);
            }
        }
        persist(trace);
        log.info("[Trace] Started {} for conversation {}", trace.traceId(), trace.conversationId());
        return trace;
    }

    public void recordAgentInvocation(
            AgentTrace trace, String agentName, Duration duration, boolean success, String error) {
        if (trace == null) {
            return;
        }
        Duration safe = safeDuration(duration);
        Instant end = Instant.now();
        Instant start = end.minus(safe);
        trace.addAgentStep(new AgentStep(agentName, start, end, success, error));
        persist(trace);
        log.info("[Trace] {} Agent {} completed in {}ms, success={}",
                trace.traceId(), agentName, safe.toNanos() / 1_000_000.0, success);
    }

    public void recordToolCall(
            AgentTrace trace, String toolName, String agentName, Duration duration, boolean success, String error) {
        if (trace == null) {
            return;
        }
        Duration safe = safeDuration(duration);
        Instant end = Instant.now();
        Instant start = end.minus(safe);
        trace.addToolStep(new ToolCallStep(toolName, agentName, start, end, success, error));
        persist(trace);
        log.info("[Trace] {} Tool {} (Agent: {}) completed in {}ms, success={}",
                trace.traceId(), toolName, agentName, safe.toNanos() / 1_000_000.0, success);
    }

    public void completeTrace(AgentTrace trace, String finalResponse) {
        if (trace == null) {
            return;
        }
        trace.complete(finalResponse, Instant.now());
        persist(trace);
        Duration total = trace.totalDuration();
        log.info("[Trace] {} completed in {}ms, agents={}, tools={}",
                trace.traceId(),
                total == null ? null : total.toNanos() / 1_000_000.0,
                trace.agentSteps().size(),
                trace.toolSteps().size());
    }

    public void failTrace(AgentTrace trace, String error) {
        if (trace == null) {
            return;
        }
        trace.fail(error, Instant.now());
        persist(trace);
        log.warn("[Trace] {} failed: {}", trace.traceId(), error);
    }

    public List<AgentTrace> getRecentTraces(String conversationId, int limit) {
        return getRecentTraces(conversationId, limit, null, null);
    }

    public List<AgentTrace> getRecentTraces(String conversationId, int limit, String userId, String tenantId) {
        if (limit <= 0) {
            return List.of();
        }
        boolean filterConversation = conversationId != null && !conversationId.isEmpty();
        boolean filterOwner = userId != null || tenantId != null;
        if (filterOwner && (userId == null || userId.isBlank() || tenantId == null || tenantId.isBlank())) {
            return List.of();
        }
        if (store != null) {
            var persisted = store.recentTraces(
                    filterConversation ? conversationId : null,
                    filterOwner ? userId : null,
                    filterOwner ? tenantId : null,
                    limit);
            if (persisted.isPresent()) {
                return persisted.get();
            }
        }
        return traces.values().stream()
                .filter(trace -> !filterOwner || matchesOwner(trace, userId, tenantId))
                .filter(trace -> !filterConversation || conversationId.equals(trace.conversationId()))
                .sorted(NEWEST_FIRST)
                .limit(limit)
                .toList();
    }

    public AgentTrace getTrace(String traceId) {
        if (traceId == null || traceId.isEmpty()) {
            return null;
        }
        AgentTrace cached = traces.get(traceId);
        if (cached != null) {
            return cached;
        }
        return store == null ? null : store.findTrace(traceId, null, null).orElse(null);
    }

    public AgentTrace getTrace(String traceId, String userId, String tenantId) {
        if (traceId == null || traceId.isEmpty()
                || userId == null || userId.isBlank()
                || tenantId == null || tenantId.isBlank()) {
            return null;
        }
        AgentTrace cached = traces.get(traceId);
        if (cached != null) {
            return matchesOwner(cached, userId, tenantId) ? cached : null;
        }
        return store == null ? null : store.findTrace(traceId, userId, tenantId).orElse(null);
    }

    private void persist(AgentTrace trace) {
        if (store != null) {
            store.saveTrace(trace);
        }
    }

    private static boolean matchesOwner(AgentTrace trace, String userId, String tenantId) {
        if (userId == null || userId.isBlank() || tenantId == null || tenantId.isBlank()) {
            return false;
        }
        return userId.equals(trace.userId()) && tenantId.equals(trace.tenantId());
    }

    /**
     * 清空内存追踪（仅供测试隔离状态）。
     */
    public void clear() {
        synchronized (traceOrder) {
            traceOrder.clear();
            traces.clear();
        }
    }

    private static Duration safeDuration(Duration duration) {
        if (duration == null || duration.isNegative()) {
            return Duration.ZERO;
        }
        return duration;
    }
}
