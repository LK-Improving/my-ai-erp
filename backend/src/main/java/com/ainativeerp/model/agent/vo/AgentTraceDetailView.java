package com.ainativeerp.model.agent.vo;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.ainativeerp.model.agent.AgentStep;
import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.model.agent.ToolCallStep;
import com.ainativeerp.model.agent.TraceStatus;

/**
 * GET /api/agent/AgentTrace/{traceId} 详情投影，保留 .NET 字段并补充毫秒耗时便于观测。
 */
public record AgentTraceDetailView(
        String traceId,
        String conversationId,
        String userInput,
        String finalResponse,
        Instant startTime,
        Instant endTime,
        String totalDuration,
        Double totalDurationMs,
        List<AgentStepView> agentSteps,
        List<ToolCallStepView> toolSteps,
        TraceStatus status) {

    public static AgentTraceDetailView of(AgentTrace trace) {
        AgentTrace.TerminalSnapshot snap = trace.snapshot();
        Duration total = snap.endTime() == null ? null : Duration.between(trace.startTime(), snap.endTime());
        return new AgentTraceDetailView(
                trace.traceId(),
                trace.conversationId(),
                trace.userInput(),
                snap.finalResponse(),
                trace.startTime(),
                snap.endTime(),
                AgentDurations.toTimeSpan(total),
                AgentDurations.toMilliseconds(total),
                trace.agentSteps().stream().map(AgentStepView::of).toList(),
                trace.toolSteps().stream().map(ToolCallStepView::of).toList(),
                snap.status());
    }

    public record AgentStepView(
            String agentName,
            Instant startTime,
            Instant endTime,
            String duration,
            Double durationMs,
            boolean success,
            String errorMessage) {

        static AgentStepView of(AgentStep step) {
            return new AgentStepView(
                    step.agentName(),
                    step.startTime(),
                    step.endTime(),
                    AgentDurations.toTimeSpan(step.duration()),
                    AgentDurations.toMilliseconds(step.duration()),
                    step.success(),
                    step.errorMessage());
        }
    }

    public record ToolCallStepView(
            String toolName,
            String agentName,
            Instant startTime,
            Instant endTime,
            String duration,
            Double durationMs,
            boolean success,
            String errorMessage) {

        static ToolCallStepView of(ToolCallStep step) {
            return new ToolCallStepView(
                    step.toolName(),
                    step.agentName(),
                    step.startTime(),
                    step.endTime(),
                    AgentDurations.toTimeSpan(step.duration()),
                    AgentDurations.toMilliseconds(step.duration()),
                    step.success(),
                    step.errorMessage());
        }
    }
}
