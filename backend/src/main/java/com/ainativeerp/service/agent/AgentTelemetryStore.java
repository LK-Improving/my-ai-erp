package com.ainativeerp.service.agent;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.ainativeerp.mapper.agent.AgentTelemetryMapper;
import com.ainativeerp.model.agent.AgentEvent;
import com.ainativeerp.model.agent.AgentStep;
import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.model.agent.ToolCallStep;
import com.ainativeerp.model.agent.TraceStatus;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * S4 Agent 事件与追踪 PostgreSQL 持久化存储；数据库不可达或未建表时优雅降级，不阻断对话与工具执行主链路。
 */
@Component
@Profile("postgres & sales-pilot")
public class AgentTelemetryStore {

    private static final Logger log = LoggerFactory.getLogger(AgentTelemetryStore.class);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<AgentStep>> AGENT_STEPS_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<ToolCallStep>> TOOL_STEPS_TYPE = new TypeReference<>() {};

    private final AgentTelemetryMapper mapper;
    private final ObjectMapper json;
    private final boolean enabled;

    public AgentTelemetryStore(
            AgentTelemetryMapper mapper,
            ObjectMapper json,
            @Value("${spring.flyway.enabled:true}") boolean flywayEnabled,
            @Value("${erp.agent.persistence-enabled:true}") boolean persistenceEnabled) {
        this.mapper = mapper;
        this.json = json;
        // 无库单测（spring.flyway.enabled=false）默认跳过数据库读写，避免连接假端口造成超时。
        this.enabled = flywayEnabled && persistenceEnabled;
    }

    public void saveEvent(String tenantId, AgentEvent event) {
        if (!enabled || event == null) {
            return;
        }
        try {
            mapper.insertEvent(
                    tenantId,
                    event.eventName(),
                    event.source(),
                    writeJson(event.data(), "{}"),
                    event.correlationId(),
                    toOffset(event.timestamp()));
        } catch (DataAccessException ex) {
            log.warn("[AgentTelemetryStore] Persist event failed, fallback to memory: {}", ex.getMessage());
        }
    }

    public Optional<List<AgentEvent>> recentEvents(String tenantId, int limit) {
        if (!enabled) {
            return Optional.empty();
        }
        try {
            List<AgentTelemetryMapper.EventRow> rows = mapper.listRecentEvents(tenantId, limit);
            List<AgentEvent> events = rows.stream()
                    .map(row -> new AgentEvent(
                            row.eventName(),
                            row.source(),
                            readJson(row.dataJson(), MAP_TYPE, Map.of()),
                            row.occurredAt() == null ? Instant.now() : row.occurredAt().toInstant(),
                            row.correlationId()))
                    .toList();
            return Optional.of(events);
        } catch (DataAccessException ex) {
            log.warn("[AgentTelemetryStore] Read events failed, fallback to memory: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    public void saveTrace(AgentTrace trace) {
        if (!enabled || trace == null) {
            return;
        }
        try {
            AgentTrace.TerminalSnapshot snap = trace.snapshot();
            mapper.upsertTrace(
                    trace.traceId(),
                    trace.conversationId(),
                    trace.userInput(),
                    trace.userId(),
                    trace.tenantId(),
                    snap.status().name(),
                    toOffset(trace.startTime()),
                    toOffset(snap.endTime()),
                    snap.finalResponse(),
                    writeJson(trace.agentSteps(), "[]"),
                    writeJson(trace.toolSteps(), "[]"),
                    trace.sequence());
        } catch (DataAccessException ex) {
            log.warn("[AgentTelemetryStore] Persist trace failed, fallback to memory: {}", ex.getMessage());
        }
    }

    public Optional<List<AgentTrace>> recentTraces(String conversationId, String userId, String tenantId, int limit) {
        if (!enabled) {
            return Optional.empty();
        }
        try {
            String conv = conversationId == null || conversationId.isEmpty() ? null : conversationId;
            List<AgentTelemetryMapper.TraceRow> rows = mapper.listRecentTraces(conv, userId, tenantId, limit);
            return Optional.of(rows.stream().map(this::toTrace).toList());
        } catch (DataAccessException ex) {
            log.warn("[AgentTelemetryStore] Read traces failed, fallback to memory: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    public Optional<AgentTrace> findTrace(String traceId, String userId, String tenantId) {
        if (!enabled) {
            return Optional.empty();
        }
        try {
            AgentTelemetryMapper.TraceRow row = mapper.findTrace(traceId, userId, tenantId);
            return Optional.ofNullable(row).map(this::toTrace);
        } catch (DataAccessException ex) {
            log.warn("[AgentTelemetryStore] Find trace failed, fallback to memory: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private AgentTrace toTrace(AgentTelemetryMapper.TraceRow row) {
        TraceStatus status;
        try {
            status = TraceStatus.valueOf(row.status());
        } catch (RuntimeException ex) {
            status = TraceStatus.IN_PROGRESS;
        }
        return AgentTrace.rehydrate(
                row.traceId(),
                row.conversationId(),
                row.userInput(),
                row.userId(),
                row.tenantId(),
                row.startTime() == null ? Instant.now() : row.startTime().toInstant(),
                row.seq(),
                status,
                row.endTime() == null ? null : row.endTime().toInstant(),
                row.finalResponse(),
                readJson(row.agentStepsJson(), AGENT_STEPS_TYPE, List.of()),
                readJson(row.toolStepsJson(), TOOL_STEPS_TYPE, List.of()));
    }

    private static OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private String writeJson(Object value, String fallback) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception ex) {
            return fallback;
        }
    }

    private <T> T readJson(String raw, TypeReference<T> type, T fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            T parsed = json.readValue(raw, type);
            return parsed == null ? fallback : parsed;
        } catch (Exception ex) {
            return fallback;
        }
    }
}
