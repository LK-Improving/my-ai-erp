package com.ainativeerp.model.agent;

import java.time.Duration;
import java.time.Instant;

/**
 * 工具调用步骤，与 .NET ToolCallStep 对齐。
 */
public record ToolCallStep(
        String toolName,
        String agentName,
        Instant startTime,
        Instant endTime,
        boolean success,
        String errorMessage) {

    public ToolCallStep {
        toolName = toolName == null ? "" : toolName;
        startTime = startTime == null ? Instant.now() : startTime;
    }

    public Duration duration() {
        return endTime == null ? null : Duration.between(startTime, endTime);
    }
}
