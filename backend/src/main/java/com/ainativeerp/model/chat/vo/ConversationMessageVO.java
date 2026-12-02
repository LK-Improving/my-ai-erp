package com.ainativeerp.model.chat.vo;

import java.time.LocalDateTime;

/**
 * 历史消息，字段与 .NET AgentMessage 一致；时间列映射为 createdAt 的 timestamp。
 */
public record ConversationMessageVO(
        String role,
        String content,
        String userId,
        String tenantId,
        LocalDateTime timestamp) {
}
