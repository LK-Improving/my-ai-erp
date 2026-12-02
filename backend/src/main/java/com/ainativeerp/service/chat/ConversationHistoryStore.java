package com.ainativeerp.service.chat;

import java.util.List;

import com.ainativeerp.model.chat.vo.ConversationMessageVO;
import com.ainativeerp.model.chat.vo.ConversationSessionVO;

/**
 * 会话与历史存储。读写都带 userId 与 tenantId，聊天数据按 JWT 用户与租户隔离。
 * 语义对齐 .NET ConversationHistoryStore：标题截断 50 字并追加省略号，首条用户消息补会话。
 */
public interface ConversationHistoryStore {

    List<ConversationMessageVO> history(String conversationId, String userId, String tenantId, int maxMessages);

    void addMessage(String conversationId, String role, String content, String userId, String tenantId);

    /**
     * 非流式问答在同一事务中原子写入 user 与 assistant 两条消息，避免失败时部分落库。
     */
    default void addExchange(
            String conversationId, String userContent, String assistantContent, String userId, String tenantId) {
        addMessage(conversationId, "user", userContent, userId, tenantId);
        addMessage(conversationId, "assistant", assistantContent, userId, tenantId);
    }

    void clearHistory(String conversationId, String userId, String tenantId);

    List<ConversationSessionVO> listSessions(String userId, String tenantId, String source, int limit);

    ConversationSessionVO getSession(String conversationId, String userId, String tenantId);

    ConversationSessionVO createSession(
            String userId, String tenantId, String title, String source, String conversationId);

    ConversationSessionVO updateTitle(String conversationId, String title, String userId, String tenantId);

    boolean deleteSession(String conversationId, String userId, String tenantId);
}
