package com.ainativeerp.model.agent.vo;

import java.time.Duration;
import java.time.Instant;

import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.model.agent.TraceStatus;

/**
 * GET /api/agent/AgentTrace 列表项投影，字段与 .NET AgentTraceController.GetRecentTraces 一致。
 */
public record AgentTraceSummaryView(
        String traceId,
        String conversationId,
        String userInput,
        TraceStatus status,
        Instant startTime,
        Instant endTime,
        Double totalDurationMs,
        int agentCount,
        int toolCount) {

    public static AgentTraceSummaryView of(AgentTrace trace) {
        AgentTrace.TerminalSnapshot snap = trace.snapshot();
        Duration total = snap.endTime() == null ? null : Duration.between(trace.startTime(), snap.endTime());
        return new AgentTraceSummaryView(
                trace.traceId(),
                trace.conversationId(),
                trace.userInput(),
                snap.status(),
                trace.startTime(),
                snap.endTime(),
                AgentDurations.toMilliseconds(total),
                trace.agentSteps().size(),
                trace.toolSteps().size());
    }
}
