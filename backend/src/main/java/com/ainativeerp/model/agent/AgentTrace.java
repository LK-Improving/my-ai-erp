package com.ainativeerp.model.agent;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 单次 Agent 执行追踪，与 .NET AgentTrace 对齐。
 * 线程安全：步骤集合使用 CopyOnWriteArrayList，终态打包为单一不可变 volatile 快照，避免并发撕裂读。
 */
public final class AgentTrace {

    /**
     * 追踪终态的不可变快照，确保并发观测时 status / endTime / finalResponse 原子一致。
     */
    public record TerminalSnapshot(TraceStatus status, Instant endTime, String finalResponse) {
        static final TerminalSnapshot IN_PROGRESS = new TerminalSnapshot(TraceStatus.IN_PROGRESS, null, null);
    }

    private final String traceId;
    private final String conversationId;
    private final String userInput;
    private final String userId;
    private final String tenantId;
    private final Instant startTime;
    private final long sequence;
    private final List<AgentStep> agentSteps = new CopyOnWriteArrayList<>();
    private final List<ToolCallStep> toolSteps = new CopyOnWriteArrayList<>();

    private volatile TerminalSnapshot state = TerminalSnapshot.IN_PROGRESS;

    public AgentTrace(String conversationId, String userInput, Instant startTime, long sequence) {
        this(conversationId, userInput, null, null, startTime, sequence);
    }

    public AgentTrace(
            String conversationId,
            String userInput,
            String userId,
            String tenantId,
            Instant startTime,
            long sequence) {
        this(UUID.randomUUID().toString().replace("-", ""),
                conversationId, userInput, userId, tenantId, startTime, sequence);
    }

    private AgentTrace(
            String traceId,
            String conversationId,
            String userInput,
            String userId,
            String tenantId,
            Instant startTime,
            long sequence) {
        this.traceId = traceId == null || traceId.isBlank()
                ? UUID.randomUUID().toString().replace("-", "")
                : traceId;
        this.conversationId = conversationId == null ? "" : conversationId;
        this.userInput = userInput == null ? "" : userInput;
        this.userId = userId == null ? "" : userId;
        this.tenantId = tenantId == null ? "" : tenantId;
        this.startTime = startTime == null ? Instant.now() : startTime;
        this.sequence = sequence;
    }

    public static AgentTrace rehydrate(
            String traceId,
            String conversationId,
            String userInput,
            String userId,
            String tenantId,
            Instant startTime,
            long sequence,
            TraceStatus status,
            Instant endTime,
            String finalResponse,
            List<AgentStep> agentSteps,
            List<ToolCallStep> toolSteps) {
        AgentTrace trace = new AgentTrace(traceId, conversationId, userInput, userId, tenantId, startTime, sequence);
        if (agentSteps != null) {
            trace.agentSteps.addAll(agentSteps);
        }
        if (toolSteps != null) {
            trace.toolSteps.addAll(toolSteps);
        }
        trace.state = new TerminalSnapshot(status == null ? TraceStatus.IN_PROGRESS : status, endTime, finalResponse);
        return trace;
    }

    public String traceId() {
        return traceId;
    }

    public String conversationId() {
        return conversationId;
    }

    public String userInput() {
        return userInput;
    }

    public String userId() {
        return userId;
    }

    public String tenantId() {
        return tenantId;
    }

    public TerminalSnapshot snapshot() {
        return state;
    }

    public String finalResponse() {
        return state.finalResponse();
    }

    public Instant startTime() {
        return startTime;
    }

    public Instant endTime() {
        return state.endTime();
    }

    public long sequence() {
        return sequence;
    }

    public Duration totalDuration() {
        Instant finished = state.endTime();
        return finished == null ? null : Duration.between(startTime, finished);
    }

    public List<AgentStep> agentSteps() {
        return List.copyOf(agentSteps);
    }

    public List<ToolCallStep> toolSteps() {
        return List.copyOf(toolSteps);
    }

    public TraceStatus status() {
        return state.status();
    }

    public void addAgentStep(AgentStep step) {
        agentSteps.add(step);
    }

    public void addToolStep(ToolCallStep step) {
        toolSteps.add(step);
    }

    public void complete(String response, Instant finishedAt) {
        Instant end = finishedAt == null ? Instant.now() : finishedAt;
        this.state = new TerminalSnapshot(TraceStatus.COMPLETED, end, response);
    }

    public void fail(String errorMessage, Instant finishedAt) {
        Instant end = finishedAt == null ? Instant.now() : finishedAt;
        String formatted = "执行失败: " + (errorMessage == null ? "" : errorMessage);
        this.state = new TerminalSnapshot(TraceStatus.FAILED, end, formatted);
    }
}
