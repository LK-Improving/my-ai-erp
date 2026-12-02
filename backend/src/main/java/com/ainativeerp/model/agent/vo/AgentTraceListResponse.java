package com.ainativeerp.model.agent.vo;

import java.util.List;

/**
 * GET /api/agent/AgentTrace 响应体。
 */
public record AgentTraceListResponse(boolean success, int count, List<AgentTraceSummaryView> items) {
}
