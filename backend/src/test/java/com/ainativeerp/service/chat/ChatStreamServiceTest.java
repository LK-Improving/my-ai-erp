package com.ainativeerp.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.model.agent.TraceStatus;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.service.agent.AgentTraceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ChatStreamServiceTest {

    @Mock
    private ConversationHistoryStore historyStore;

    private AgentTraceService traceService;
    private ResolvedChatIdentity identity;

    @BeforeEach
    void setUp() {
        traceService = new AgentTraceService();
        identity = new ResolvedChatIdentity(
                "alice", "tenant-a", new ToolIdentity("alice", "tenant-a", "Admin", List.of("*")));
        when(historyStore.history(anyString(), eq("alice"), eq("tenant-a"), anyInt())).thenReturn(List.of());
    }

    @Test
    void cancelJustBeforeCommitDoesNotPersistAssistantOrEmitDone() {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        ChatAssistant assistant = new ChatAssistant() {
            @Override
            public String answer(ToolIdentity id, List<ChatTurn> history, String userInput) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void streamAnswer(
                    ToolIdentity id,
                    List<ChatTurn> history,
                    String userInput,
                    Consumer<String> onToken,
                    BooleanSupplier stop) {
                onToken.accept("完整");
                onToken.accept("回答");
                // 所有 token 发出后、assistant 落库提交点前客户端断开
                cancelled.set(true);
            }
        };
        ChatStreamService service = new ChatStreamService(assistant, historyStore, traceService);
        List<String> events = new ArrayList<>();

        assertThatThrownBy(() -> service.stream(identity, "问题", "conv-before", cancelled::get, recordingListener(events, false)))
                .isInstanceOf(ChatStreamCancelled.class);

        verify(historyStore).addMessage("conv-before", "user", "问题", "alice", "tenant-a");
        verify(historyStore, never()).addMessage(eq("conv-before"), eq("assistant"), any(), any(), any());
        assertThat(events).containsExactly("meta:conv-before", "content:完整", "content:回答");

        AgentTrace trace = traceService.getRecentTraces(null, 1).get(0);
        assertThat(trace.status()).isEqualTo(TraceStatus.FAILED);
    }

    @Test
    void disconnectAfterCommitKeepsPersistedAssistantAndCompletedTrace() {
        ChatAssistant assistant = new ChatAssistant() {
            @Override
            public String answer(ToolIdentity id, List<ChatTurn> history, String userInput) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void streamAnswer(
                    ToolIdentity id,
                    List<ChatTurn> history,
                    String userInput,
                    Consumer<String> onToken,
                    BooleanSupplier stop) {
                onToken.accept("已提交回答");
            }
        };
        ChatStreamService service = new ChatStreamService(assistant, historyStore, traceService);
        List<String> events = new ArrayList<>();

        assertThatThrownBy(() -> service.stream(identity, "问题", "conv-after", () -> false, recordingListener(events, true)))
                .isInstanceOf(ChatStreamCancelled.class);

        verify(historyStore).addMessage("conv-after", "user", "问题", "alice", "tenant-a");
        verify(historyStore).addMessage("conv-after", "assistant", "已提交回答", "alice", "tenant-a");
        assertThat(events).containsExactly("meta:conv-after", "content:已提交回答");

        AgentTrace trace = traceService.getRecentTraces(null, 1).get(0);
        assertThat(trace.status()).isEqualTo(TraceStatus.COMPLETED);
    }

    private static ChatStreamService.ChatStreamListener recordingListener(List<String> events, boolean failOnDone) {
        return new ChatStreamService.ChatStreamListener() {
            @Override
            public void meta(String conversationId) {
                events.add("meta:" + conversationId);
            }

            @Override
            public void content(String token) {
                events.add("content:" + token);
            }

            @Override
            public void done(String conversationId) {
                if (failOnDone) {
                    throw new ChatStreamCancelled();
                }
                events.add("done:" + conversationId);
            }

            @Override
            public void error(String message) {
                events.add("error:" + message);
            }
        };
    }
}
