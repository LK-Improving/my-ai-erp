package com.ainativeerp.controller.chat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import com.ainativeerp.model.chat.vo.ConversationMessageVO;
import com.ainativeerp.model.chat.vo.ConversationSessionVO;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.service.chat.ChatAssistant;
import com.ainativeerp.service.chat.ChatStreamCancelled;
import com.ainativeerp.service.chat.ChatTurn;
import com.ainativeerp.service.chat.ConversationHistoryStore;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * 聊天端点测试替身：不连库、不调模型，仍保留按用户+租户隔离的会话语义。
 */
@TestConfiguration
public class ChatTestDoubles {

    @Bean
    @Primary
    EchoAssistant echoAssistant() {
        return new EchoAssistant();
    }

    @Bean
    @Primary
    InMemoryHistoryStore inMemoryHistoryStore() {
        return new InMemoryHistoryStore();
    }

    public static final class EchoAssistant implements ChatAssistant {

        private final List<ToolIdentity> identities = new CopyOnWriteArrayList<>();
        private final List<String> inputs = new CopyOnWriteArrayList<>();
        private final List<Integer> historySizes = new CopyOnWriteArrayList<>();
        private final List<String> tokens = new CopyOnWriteArrayList<>();
        private volatile String reply = "已收到";
        private volatile RuntimeException failure;
        private volatile RuntimeException failureAfterFirst;
        private volatile boolean cancelAfterFirst;

        public void reset() {
            identities.clear();
            inputs.clear();
            historySizes.clear();
            tokens.clear();
            reply = "已收到";
            failure = null;
            failureAfterFirst = null;
            cancelAfterFirst = false;
        }

        @Override
        public String answer(ToolIdentity identity, List<ChatTurn> history, String userInput) {
            identities.add(identity);
            inputs.add(userInput);
            historySizes.add(history == null ? 0 : history.size());
            return reply + ": " + userInput;
        }

        @Override
        public void streamAnswer(
                ToolIdentity identity,
                List<ChatTurn> history,
                String userInput,
                Consumer<String> onToken,
                BooleanSupplier cancelled) {
            identities.add(identity);
            inputs.add(userInput);
            historySizes.add(history == null ? 0 : history.size());
            if (failure != null) {
                throw failure;
            }
            List<String> parts = tokens.isEmpty()
                    ? List.of(reply, ": " + (userInput == null ? "" : userInput))
                    : List.copyOf(tokens);
            for (int i = 0; i < parts.size(); i++) {
                if (cancelled != null && cancelled.getAsBoolean()) {
                    throw new ChatStreamCancelled();
                }
                onToken.accept(parts.get(i));
                if (cancelAfterFirst && i == 0) {
                    throw new ChatStreamCancelled();
                }
                if (failureAfterFirst != null && i == 0) {
                    throw failureAfterFirst;
                }
            }
        }

        public void reply(String value) {
            this.reply = value;
        }

        public void tokens(String... parts) {
            tokens.clear();
            tokens.addAll(List.of(parts));
        }

        public void fail(RuntimeException exception) {
            this.failure = exception;
        }

        public void failAfterFirst(RuntimeException exception) {
            this.failureAfterFirst = exception;
        }

        public void cancelAfterFirst() {
            this.cancelAfterFirst = true;
        }

        public List<Integer> historySizes() {
            return historySizes;
        }

        public List<ToolIdentity> identities() {
            return identities;
        }

        public List<String> inputs() {
            return inputs;
        }
    }

    public static final class InMemoryHistoryStore implements ConversationHistoryStore {

        private final Map<String, ConversationSessionVO> sessions = new ConcurrentHashMap<>();
        private final Map<String, List<ConversationMessageVO>> messages = new ConcurrentHashMap<>();

        public void reset() {
            sessions.clear();
            messages.clear();
        }

        @Override
        public List<ConversationMessageVO> history(
                String conversationId, String userId, String tenantId, int maxMessages) {
            List<ConversationMessageVO> all = messages.getOrDefault(conversationId, List.of());
            List<ConversationMessageVO> owned = all.stream()
                    .filter(item -> userId.equals(item.userId()) && tenantId.equals(item.tenantId()))
                    .toList();
            int from = Math.max(0, owned.size() - Math.max(1, maxMessages));
            return owned.subList(from, owned.size());
        }

        @Override
        public void addMessage(
                String conversationId, String role, String content, String userId, String tenantId) {
            LocalDateTime now = LocalDateTime.now();
            ConversationSessionVO session = sessions.get(conversationId);
            if (session == null) {
                String title = "user".equals(role) && content != null && !content.isBlank()
                        ? content
                        : "新对话";
                sessions.put(conversationId, new ConversationSessionVO(
                        conversationId, title, userId, tenantId,
                        conversationId.startsWith("sidebar-") ? "sidebar" : "assistant", now, now));
            } else if (userId.equals(session.userId()) && tenantId.equals(session.tenantId())) {
                String title = "新对话".equals(session.title()) && "user".equals(role)
                        ? content
                        : session.title();
                sessions.put(conversationId, new ConversationSessionVO(
                        session.conversationId(), title, session.userId(), session.tenantId(),
                        session.source(), session.createdAt(), now));
            }
            messages.computeIfAbsent(conversationId, key -> new CopyOnWriteArrayList<>())
                    .add(new ConversationMessageVO(role, content, userId, tenantId, now));
        }

        @Override
        public void clearHistory(String conversationId, String userId, String tenantId) {
            List<ConversationMessageVO> all = messages.get(conversationId);
            if (all == null) {
                return;
            }
            List<ConversationMessageVO> kept = new ArrayList<>();
            for (ConversationMessageVO item : all) {
                if (!(userId.equals(item.userId()) && tenantId.equals(item.tenantId()))) {
                    kept.add(item);
                }
            }
            messages.put(conversationId, new CopyOnWriteArrayList<>(kept));
        }

        @Override
        public List<ConversationSessionVO> listSessions(
                String userId, String tenantId, String source, int limit) {
            return sessions.values().stream()
                    .filter(item -> userId.equals(item.userId()) && tenantId.equals(item.tenantId()))
                    .filter(item -> source == null || source.isBlank() || source.equals(item.source()))
                    .sorted(Comparator.comparing(ConversationSessionVO::updatedAt).reversed())
                    .limit(Math.max(1, limit))
                    .toList();
        }

        @Override
        public ConversationSessionVO getSession(String conversationId, String userId, String tenantId) {
            ConversationSessionVO session = sessions.get(conversationId);
            return owned(session, userId, tenantId) ? session : null;
        }

        @Override
        public ConversationSessionVO createSession(
                String userId, String tenantId, String title, String source, String conversationId) {
            String id = conversationId == null || conversationId.isBlank()
                    ? "conv-" + UUID.randomUUID().toString().replace("-", "")
                    : conversationId;
            ConversationSessionVO existing = sessions.get(id);
            if (existing != null) {
                return owned(existing, userId, tenantId) ? existing : null;
            }
            LocalDateTime now = LocalDateTime.now();
            ConversationSessionVO session = new ConversationSessionVO(
                    id,
                    title == null || title.isBlank() ? "新对话" : title,
                    userId,
                    tenantId,
                    source == null || source.isBlank() ? "assistant" : source,
                    now,
                    now);
            sessions.put(id, session);
            return session;
        }

        @Override
        public ConversationSessionVO updateTitle(
                String conversationId, String title, String userId, String tenantId) {
            ConversationSessionVO session = sessions.get(conversationId);
            if (!owned(session, userId, tenantId)) {
                return null;
            }
            ConversationSessionVO updated = new ConversationSessionVO(
                    session.conversationId(), title, session.userId(), session.tenantId(),
                    session.source(), session.createdAt(), LocalDateTime.now());
            sessions.put(conversationId, updated);
            return updated;
        }

        @Override
        public boolean deleteSession(String conversationId, String userId, String tenantId) {
            ConversationSessionVO session = sessions.get(conversationId);
            if (!owned(session, userId, tenantId)) {
                return false;
            }
            clearHistory(conversationId, userId, tenantId);
            sessions.remove(conversationId);
            return true;
        }

        private static boolean owned(ConversationSessionVO session, String userId, String tenantId) {
            return session != null && userId.equals(session.userId()) && tenantId.equals(session.tenantId());
        }
    }
}
