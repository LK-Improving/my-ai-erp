package com.ainativeerp.model.agent.vo;

/**
 * POST /api/agent/AgentEvent/trigger 以及 400/404 错误的统一消息响应体。
 */
public record AgentMessageResponse(boolean success, String message) {
}
