package com.ainativeerp.model.agent.vo;

/**
 * GET /api/agent/AgentTrace/{traceId} 响应体。
 */
public record AgentTraceDetailResponse(boolean success, AgentTraceDetailView item) {
}
