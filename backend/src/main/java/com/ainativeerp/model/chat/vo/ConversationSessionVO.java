package com.ainativeerp.model.chat.vo;

import java.time.LocalDateTime;

/**
 * 会话摘要，字段与 .NET ConversationSessionInfo 一致。
 */
public record ConversationSessionVO(
        String conversationId,
        String title,
        String userId,
        String tenantId,
        String source,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
