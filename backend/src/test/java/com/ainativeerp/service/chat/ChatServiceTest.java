package com.ainativeerp.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;

import com.ainativeerp.exception.ChatFailures;
import com.ainativeerp.model.chat.vo.ChatSendResponse;
import com.ainativeerp.model.chat.vo.ConversationMessageVO;
import com.ainativeerp.model.chat.vo.ConversationSessionVO;
import com.ainativeerp.model.tool.ToolIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private ChatAssistant assistant;

    @Mock
    private ConversationHistoryStore historyStore;

    private ChatService chatService;
    private ResolvedChatIdentity identity;

    @BeforeEach
    void setUp() {
        chatService = new ChatService(assistant, historyStore);
        identity = new ResolvedChatIdentity(
                "alice", "tenant-a", new ToolIdentity("alice", "tenant-a", "Admin", List.of("*")));
    }

    @Test
    void sendPersistsUserAndAssistantAndPassesHistory() {
        when(historyStore.history("conv-1", "alice", "tenant-a", 10)).thenReturn(List.of(
                new ConversationMessageVO("user", "上一句", "alice", "tenant-a", LocalDateTime.now())));
        when(assistant.answer(any(ToolIdentity.class), anyList(), eq("查库存"))).thenReturn("库存 10 件");

        ChatSendResponse response = chatService.send(identity, "查库存", "conv-1");

        assertThat(response.success()).isTrue();
        assertThat(response.conversationId()).isEqualTo("conv-1");
        assertThat(response.message()).isEqualTo("库存 10 件");
        assertThat(response.suggestions()).isNotEmpty();
        assertThat(response.errorMessage()).isNull();

        verify(historyStore).addExchange("conv-1", "查库存", "库存 10 件", "alice", "tenant-a");
        verify(historyStore, never()).addMessage(any(), any(), any(), any(), any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ChatTurn>> historyCaptor = ArgumentCaptor.forClass(List.class);
        verify(assistant).answer(any(ToolIdentity.class), historyCaptor.capture(), eq("查库存"));
        assertThat(historyCaptor.getValue()).containsExactly(new ChatTurn("user", "上一句"));
    }

    @Test
    void modelFailureReturnsErrorAndDoesNotPersist() {
        when(historyStore.history(any(), any(), any(), eq(10))).thenReturn(List.of());
        when(assistant.answer(any(ToolIdentity.class), anyList(), any()))
                .thenThrow(new ChatFailures.ModelUnavailable("缺少对话模型 API 密钥（DEEPSEEK_API_KEY）"));

        ChatSendResponse response = chatService.send(identity, "你好", "conv-2");

        assertThat(response.success()).isFalse();
        assertThat(response.conversationId()).isEqualTo("conv-2");
        assertThat(response.errorMessage()).contains("DEEPSEEK_API_KEY");
        verify(historyStore, never()).addExchange(any(), any(), any(), any(), any());
        verify(historyStore, never()).addMessage(any(), any(), any(), any(), any());
    }

    @Test
    void atomicExchangeFailureReturnsErrorWithoutSplitWrites() {
        when(historyStore.history(any(), any(), any(), eq(10))).thenReturn(List.of());
        when(assistant.answer(any(ToolIdentity.class), anyList(), any())).thenReturn("ok");
        org.mockito.Mockito.doThrow(new IllegalStateException("db write failed"))
                .when(historyStore).addExchange("conv-tx", "hi", "ok", "alice", "tenant-a");

        ChatSendResponse response = chatService.send(identity, "hi", "conv-tx");

        assertThat(response.success()).isFalse();
        assertThat(response.errorMessage()).contains("db write failed");
        verify(historyStore).addExchange("conv-tx", "hi", "ok", "alice", "tenant-a");
        verify(historyStore, never()).addMessage(any(), any(), any(), any(), any());
    }

    @Test
    void blankConversationIdGeneratesUuid() {
        when(historyStore.history(any(), any(), any(), eq(10))).thenReturn(List.of());
        when(assistant.answer(any(ToolIdentity.class), anyList(), any())).thenReturn("ok");

        ChatSendResponse response = chatService.send(identity, "hi", " ");

        assertThat(response.conversationId()).isNotBlank();
        assertThat(response.conversationId()).hasSize(36);
    }

    @Test
    void conversationOperationsDelegateWithJwtIdentity() {
        ConversationSessionVO session = new ConversationSessionVO(
                "conv-3", "标题", "alice", "tenant-a", "assistant", LocalDateTime.now(), LocalDateTime.now());
        when(historyStore.listSessions("alice", "tenant-a", "assistant", 50)).thenReturn(List.of(session));
        when(historyStore.getSession("conv-3", "alice", "tenant-a")).thenReturn(session);
        when(historyStore.createSession("alice", "tenant-a", "标题", "assistant", null)).thenReturn(session);
        when(historyStore.updateTitle("conv-3", "新标题", "alice", "tenant-a")).thenReturn(session);
        when(historyStore.deleteSession("conv-3", "alice", "tenant-a")).thenReturn(true);

        assertThat(chatService.listSessions(identity, "assistant", 50)).containsExactly(session);
        assertThat(chatService.getSession(identity, "conv-3")).isEqualTo(session);
        assertThat(chatService.createSession(identity, "标题", "assistant", null)).isEqualTo(session);
        assertThat(chatService.updateTitle(identity, "conv-3", "新标题")).isEqualTo(session);
        assertThat(chatService.deleteSession(identity, "conv-3")).isTrue();
    }
}
