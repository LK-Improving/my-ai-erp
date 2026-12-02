package com.ainativeerp.model.agent;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Agent 领域事件，字段与 .NET AgentEvent 对齐。
 */
public record AgentEvent(
        String eventName,
        String source,
        Map<String, Object> data,
        Instant timestamp,
        String correlationId) {

    public AgentEvent {
        eventName = eventName == null ? "" : eventName;
        source = source == null ? "" : source;
        data = data == null || data.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(data));
        timestamp = timestamp == null ? Instant.now() : timestamp;
    }
}
