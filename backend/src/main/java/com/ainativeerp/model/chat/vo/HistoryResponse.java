package com.ainativeerp.model.chat.vo;

import java.util.List;

/** GET /api/chat/history/{conversationId} 的响应。 */
public record HistoryResponse(boolean success, String conversationId, List<ConversationMessageVO> messages) {
}
