package com.ainativeerp.model.agent.vo;

import java.util.List;

/**
 * GET /api/agent/AgentEvent/subscriptions 响应体。
 */
public record AgentSubscriptionListResponse(boolean success, int count, List<String> items) {
}
