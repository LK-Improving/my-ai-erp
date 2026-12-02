package com.ainativeerp.service.chat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.exception.ChatFailures;
import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.model.chat.vo.ChatSendResponse;
import com.ainativeerp.model.chat.vo.ConversationMessageVO;
import com.ainativeerp.model.chat.vo.ConversationSessionVO;
import com.ainativeerp.service.agent.AgentTraceContext;
import com.ainativeerp.service.agent.AgentTraceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * 聊天与会话业务。非流式 send 走「历史 → 模型 + 只读工具 → 回答 → 持久化」，
 * 会话与历史读写全部使用解析后的 JWT 用户与租户。
 */
@Service
@Profile("postgres & sales-pilot")
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final int HISTORY_LIMIT = 10;
    private static final String AGENT_NAME = "ChatAssistant";

    private final ChatAssistant assistant;
    private final ConversationHistoryStore historyStore;
    private final AgentTraceService traceService;

    public ChatService(ChatAssistant assistant, ConversationHistoryStore historyStore) {
        this(assistant, historyStore, null);
    }

    @Autowired
    public ChatService(
            ChatAssistant assistant,
            ConversationHistoryStore historyStore,
            AgentTraceService traceService) {
        this.assistant = assistant;
        this.historyStore = historyStore;
        this.traceService = traceService;
    }

    public ChatSendResponse send(ResolvedChatIdentity identity, String message, String conversationId) {
        String cid = hasText(conversationId) ? conversationId : UUID.randomUUID().toString();
        String text = message == null ? "" : message;
        AgentTrace trace = traceService == null
                ? null
                : traceService.startTrace(cid, text, identity.userId(), identity.tenantId());
        try (AgentTraceContext.Scope ignored = AgentTraceContext.open(trace, AGENT_NAME)) {
            List<ChatTurn> history = historyStore
                    .history(cid, identity.userId(), identity.tenantId(), HISTORY_LIMIT)
                    .stream()
                    .map(item -> new ChatTurn(item.role(), item.content()))
                    .toList();

            long started = System.nanoTime();
            String answer;
            try {
                answer = assistant.answer(identity.toolIdentity(), history, text);
                recordAgent(trace, started, true, null);
            } catch (RuntimeException ex) {
                recordAgent(trace, started, false, ex.getMessage());
                throw ex;
            }

            historyStore.addExchange(cid, text, answer, identity.userId(), identity.tenantId());
            if (traceService != null) {
                traceService.completeTrace(trace, answer);
            }

            return new ChatSendResponse(
                    true, cid, answer, Instant.now(), List.of("您可以继续询问更多业务问题"), null);
        } catch (ChatFailures.ModelUnavailable ex) {
            log.warn("[Chat][{}] Model unavailable: {}", cid, ex.getMessage());
            if (traceService != null) {
                traceService.failTrace(trace, ex.getMessage());
            }
            return new ChatSendResponse(false, cid, "", Instant.now(), null, ex.getMessage());
        } catch (RuntimeException ex) {
            log.error("[Chat][{}] Execution failed", cid, ex);
            String error = "Agent执行失败: " + ex.getMessage();
            if (traceService != null) {
                traceService.failTrace(trace, ex.getMessage());
            }
            return new ChatSendResponse(
                    false, cid, "", Instant.now(), null, error);
        }
    }

    private void recordAgent(AgentTrace trace, long startedNanos, boolean success, String error) {
        if (traceService != null) {
            traceService.recordAgentInvocation(
                    trace, AGENT_NAME, Duration.ofNanos(System.nanoTime() - startedNanos), success, error);
        }
    }

    public List<ConversationMessageVO> history(
            ResolvedChatIdentity identity, String conversationId, int maxMessages) {
        return historyStore.history(conversationId, identity.userId(), identity.tenantId(), maxMessages);
    }

    public void clearHistory(ResolvedChatIdentity identity, String conversationId) {
        historyStore.clearHistory(conversationId, identity.userId(), identity.tenantId());
    }

    public List<ConversationSessionVO> listSessions(
            ResolvedChatIdentity identity, String source, int limit) {
        return historyStore.listSessions(identity.userId(), identity.tenantId(), source, limit);
    }

    public ConversationSessionVO getSession(ResolvedChatIdentity identity, String conversationId) {
        return historyStore.getSession(conversationId, identity.userId(), identity.tenantId());
    }

    public ConversationSessionVO createSession(
            ResolvedChatIdentity identity, String title, String source, String conversationId) {
        return historyStore.createSession(
                identity.userId(), identity.tenantId(), title, source, conversationId);
    }

    public ConversationSessionVO updateTitle(
            ResolvedChatIdentity identity, String conversationId, String title) {
        return historyStore.updateTitle(conversationId, title, identity.userId(), identity.tenantId());
    }

    public boolean deleteSession(ResolvedChatIdentity identity, String conversationId) {
        return historyStore.deleteSession(conversationId, identity.userId(), identity.tenantId());
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
