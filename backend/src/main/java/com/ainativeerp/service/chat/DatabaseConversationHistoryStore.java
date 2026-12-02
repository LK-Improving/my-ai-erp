package com.ainativeerp.service.chat;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.mapper.chat.ConversationMessageMapper;
import com.ainativeerp.mapper.chat.ConversationSessionMapper;
import com.ainativeerp.model.chat.entity.ConversationSessionRow;
import com.ainativeerp.model.chat.vo.ConversationMessageVO;
import com.ainativeerp.model.chat.vo.ConversationSessionVO;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 基于 erp."ConversationSessions" / erp."ConversationMessages" 的会话存储。
 * 与 .NET 保持标题、来源和补会话规则；差异是所有读写都限定当前用户与租户，跨租户按不存在处理。
 */
@Service
@Profile("postgres & sales-pilot")
public class DatabaseConversationHistoryStore implements ConversationHistoryStore {

    static final int MAX_TITLE_LENGTH = 50;
    static final String DEFAULT_TITLE = "新对话";

    private final ConversationSessionMapper sessions;
    private final ConversationMessageMapper messages;

    public DatabaseConversationHistoryStore(
            ConversationSessionMapper sessions, ConversationMessageMapper messages) {
        this.sessions = sessions;
        this.messages = messages;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ConversationMessageVO> history(
            String conversationId, String userId, String tenantId, int maxMessages) {
        int limit = maxMessages <= 0 ? 20 : maxMessages;
        return messages.recent(conversationId, userId, tenantId, limit).stream()
                .map(row -> new ConversationMessageVO(
                        row.getRole(), row.getContent(), row.getUserId(), row.getTenantId(), row.getCreatedAt()))
                .toList();
    }

    @Override
    @Transactional
    public void addMessage(String conversationId, String role, String content, String userId, String tenantId) {
        LocalDateTime now = utcNow();
        upsertSession(conversationId, role, content, userId, tenantId, now);
        messages.insert(conversationId, role, content == null ? "" : content, userId, tenantId, now);
    }

    @Override
    @Transactional
    public void addExchange(
            String conversationId, String userContent, String assistantContent, String userId, String tenantId) {
        LocalDateTime now = utcNow();
        upsertSession(conversationId, "user", userContent, userId, tenantId, now);
        messages.insert(conversationId, "user", userContent == null ? "" : userContent, userId, tenantId, now);
        messages.insert(
                conversationId, "assistant", assistantContent == null ? "" : assistantContent, userId, tenantId, now);
    }

    private void upsertSession(
            String conversationId, String role, String content, String userId, String tenantId, LocalDateTime now) {
        ConversationSessionRow existing = sessions.findOwned(conversationId, userId, tenantId);
        if (existing == null) {
            int inserted = sessions.insert(
                    conversationId,
                    titleFor(role, content),
                    userId,
                    tenantId,
                    sourceFor(conversationId),
                    now,
                    now);
            if (inserted == 0) {
                throw new IllegalStateException("会话 ID 已被其他用户占用: " + conversationId);
            }
        } else if (DEFAULT_TITLE.equals(existing.getTitle()) && "user".equals(role) && hasText(content)) {
            sessions.updateTitle(conversationId, userId, tenantId, truncateTitle(content), now);
        } else {
            sessions.touch(conversationId, userId, tenantId, now);
        }
    }

    @Override
    @Transactional
    public void clearHistory(String conversationId, String userId, String tenantId) {
        messages.deleteByConversation(conversationId, userId, tenantId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ConversationSessionVO> listSessions(String userId, String tenantId, String source, int limit) {
        int effectiveLimit = limit <= 0 ? 50 : limit;
        return sessions.list(userId, tenantId, blankToNull(source), effectiveLimit).stream()
                .map(DatabaseConversationHistoryStore::toVO)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ConversationSessionVO getSession(String conversationId, String userId, String tenantId) {
        ConversationSessionRow row = sessions.findOwned(conversationId, userId, tenantId);
        return row == null ? null : toVO(row);
    }

    @Override
    @Transactional
    public ConversationSessionVO createSession(
            String userId, String tenantId, String title, String source, String conversationId) {
        String id = hasText(conversationId) ? conversationId : "conv-" + UUID.randomUUID().toString().replace("-", "");
        ConversationSessionRow existing = sessions.findOwned(id, userId, tenantId);
        if (existing != null) {
            return toVO(existing);
        }
        LocalDateTime now = utcNow();
        sessions.insert(
                id,
                hasText(title) ? truncateTitle(title) : DEFAULT_TITLE,
                userId,
                tenantId,
                hasText(source) ? source : "assistant",
                now,
                now);
        ConversationSessionRow created = sessions.findOwned(id, userId, tenantId);
        if (created == null) {
            throw new IllegalStateException("会话 ID 已被其他用户占用: " + id);
        }
        return toVO(created);
    }

    @Override
    @Transactional
    public ConversationSessionVO updateTitle(String conversationId, String title, String userId, String tenantId) {
        if (!hasText(title)) {
            return null;
        }
        int updated = sessions.updateTitle(conversationId, userId, tenantId, truncateTitle(title), utcNow());
        if (updated == 0) {
            return null;
        }
        ConversationSessionRow row = sessions.findOwned(conversationId, userId, tenantId);
        return row == null ? null : toVO(row);
    }

    @Override
    @Transactional
    public boolean deleteSession(String conversationId, String userId, String tenantId) {
        messages.deleteByConversation(conversationId, userId, tenantId);
        return sessions.delete(conversationId, userId, tenantId) > 0;
    }

    /** .NET 写入 DateTime.UtcNow；列是 timestamp，这里同样写 UTC 墙上时间。 */
    private static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    public static String truncateTitle(String text) {
        String trimmed = text.trim().replace("\r", " ").replace("\n", " ");
        if (trimmed.length() <= MAX_TITLE_LENGTH) {
            return trimmed;
        }
        return trimmed.substring(0, MAX_TITLE_LENGTH) + "…";
    }

    private static String titleFor(String role, String content) {
        return "user".equals(role) && hasText(content) ? truncateTitle(content) : DEFAULT_TITLE;
    }

    private static String sourceFor(String conversationId) {
        return conversationId != null && conversationId.toLowerCase(java.util.Locale.ROOT).startsWith("sidebar-")
                ? "sidebar"
                : "assistant";
    }

    private static String blankToNull(String value) {
        return hasText(value) ? value : null;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static ConversationSessionVO toVO(ConversationSessionRow row) {
        return new ConversationSessionVO(
                row.getConversationId(),
                row.getTitle(),
                row.getUserId(),
                row.getTenantId(),
                row.getSource(),
                row.getCreatedAt(),
                row.getUpdatedAt());
    }
}
