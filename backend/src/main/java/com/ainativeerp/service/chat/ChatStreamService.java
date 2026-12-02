package com.ainativeerp.service.chat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.ainativeerp.exception.ChatFailures;
import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.service.agent.AgentTraceContext;
import com.ainativeerp.service.agent.AgentTraceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * 流式聊天。开流前写入用户消息；工具轮次不产生事件；最终回答逐 token 推送。
 * 只有正常结束才写 assistant。取消或异常留下用户消息，不写半条回答。
 */
@Service
@Profile("postgres & sales-pilot")
public class ChatStreamService {

    private static final Logger log = LoggerFactory.getLogger(ChatStreamService.class);
    private static final int HISTORY_LIMIT = 10;
    private static final String AGENT_NAME = "ChatAssistant";

    private final ChatAssistant assistant;
    private final ConversationHistoryStore historyStore;
    private final AgentTraceService traceService;

    public ChatStreamService(ChatAssistant assistant, ConversationHistoryStore historyStore) {
        this(assistant, historyStore, null);
    }

    @Autowired
    public ChatStreamService(
            ChatAssistant assistant,
            ConversationHistoryStore historyStore,
            AgentTraceService traceService) {
        this.assistant = assistant;
        this.historyStore = historyStore;
        this.traceService = traceService;
    }

    public void stream(
            ResolvedChatIdentity identity,
            String message,
            String conversationId,
            BooleanSupplier cancelled,
            ChatStreamListener listener) {
        BooleanSupplier stop = cancelled == null ? () -> false : cancelled;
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
            historyStore.addMessage(cid, "user", text, identity.userId(), identity.tenantId());
            ensureActive(stop);
            listener.meta(cid);

            StringBuilder answer = new StringBuilder();
            long started = System.nanoTime();
            boolean traceCompleted = false;
            try {
                try {
                    assistant.streamAnswer(identity.toolIdentity(), history, text, token -> {
                        ensureActive(stop);
                        if (token == null || token.isEmpty()) {
                            return;
                        }
                        answer.append(token);
                        listener.content(token);
                    }, stop);
                    recordAgent(trace, started, true, null);
                } catch (ChatStreamCancelled ex) {
                    recordAgent(trace, started, false, "客户端已取消");
                    throw ex;
                } catch (RuntimeException ex) {
                    recordAgent(trace, started, false, traceErrorMessage(ex));
                    throw ex;
                }

                ensureActive(stop);
                historyStore.addMessage(cid, "assistant", answer.toString(), identity.userId(), identity.tenantId());
                if (traceService != null) {
                    traceService.completeTrace(trace, answer.toString());
                }
                traceCompleted = true;
                listener.done(cid);
            } catch (ChatStreamCancelled ex) {
                if (traceService != null && !traceCompleted) {
                    traceService.failTrace(trace, "客户端已取消");
                }
                log.info("[Chat][{}] stream cancelled", cid);
                throw ex;
            } catch (RuntimeException ex) {
                String error = errorMessage(ex);
                if (traceService != null && !traceCompleted) {
                    traceService.failTrace(trace, traceErrorMessage(ex));
                }
                log.error("[Chat][{}] stream failed", cid, ex);
                try {
                    listener.error(error);
                } catch (ChatStreamCancelled closed) {
                    log.info("[Chat][{}] stream closed before error event", cid);
                }
            }
        } catch (ChatStreamCancelled ex) {
            if (traceService != null && trace != null && trace.endTime() == null) {
                traceService.failTrace(trace, "客户端已取消");
            }
            throw ex;
        } catch (RuntimeException ex) {
            if (traceService != null && trace != null && trace.endTime() == null) {
                traceService.failTrace(trace, traceErrorMessage(ex));
            }
            throw ex;
        }
    }

    private void recordAgent(AgentTrace trace, long startedNanos, boolean success, String error) {
        if (traceService != null) {
            traceService.recordAgentInvocation(
                    trace, AGENT_NAME, Duration.ofNanos(System.nanoTime() - startedNanos), success, error);
        }
    }

    private static void ensureActive(BooleanSupplier cancelled) {
        if (cancelled != null && cancelled.getAsBoolean()) {
            throw new ChatStreamCancelled();
        }
    }

    private static String errorMessage(RuntimeException ex) {
        if (ex instanceof ChatFailures.ModelUnavailable) {
            return ex.getMessage();
        }
        return "Agent执行失败: " + ex.getMessage();
    }

    private static String traceErrorMessage(RuntimeException ex) {
        return ex.getMessage();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** 控制器把这些回调写成 SSE。写失败时应抛出 {@link ChatStreamCancelled}。 */
    public interface ChatStreamListener {
        void meta(String conversationId);

        void content(String token);

        void done(String conversationId);

        void error(String message);
    }
}
