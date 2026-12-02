package com.ainativeerp.model.agent.vo;

import java.util.List;

import com.ainativeerp.model.agent.AgentEvent;

/**
 * GET /api/agent/AgentEvent 响应体。
 */
public record AgentEventListResponse(boolean success, int count, List<AgentEvent> items) {
}
