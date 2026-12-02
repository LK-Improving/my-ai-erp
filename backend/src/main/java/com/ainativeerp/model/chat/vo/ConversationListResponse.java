package com.ainativeerp.model.chat.vo;

import java.util.List;

/** GET /api/chat/conversations 的响应。 */
public record ConversationListResponse(boolean success, List<ConversationSessionVO> sessions) {
}
