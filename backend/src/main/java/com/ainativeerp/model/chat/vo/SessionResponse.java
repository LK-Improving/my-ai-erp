package com.ainativeerp.model.chat.vo;

/** 单个会话的响应，用于创建、详情和改名。 */
public record SessionResponse(boolean success, ConversationSessionVO session) {
}
