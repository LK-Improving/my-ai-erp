package com.ainativeerp.model.agent;

import java.time.Duration;
import java.time.Instant;

/**
 * Agent 调用步骤，与 .NET AgentStep 对齐。
 */
public record AgentStep(
        String agentName,
        Instant startTime,
        Instant endTime,
        boolean success,
        String errorMessage) {

    public AgentStep {
        agentName = agentName == null ? "" : agentName;
        startTime = startTime == null ? Instant.now() : startTime;
    }

    public Duration duration() {
        return endTime == null ? null : Duration.between(startTime, endTime);
    }
}
