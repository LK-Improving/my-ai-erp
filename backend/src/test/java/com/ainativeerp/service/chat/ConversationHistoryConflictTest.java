package com.ainativeerp.service.chat;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ainativeerp.mapper.chat.ConversationMessageMapper;
import com.ainativeerp.mapper.chat.ConversationSessionMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ConversationHistoryConflictTest {

    @Mock
    private ConversationSessionMapper sessions;

    @Mock
    private ConversationMessageMapper messages;

    @Test
    void occupiedConversationIdDoesNotWriteAnOrphanMessage() {
        when(sessions.findOwned("conv-1", "bob", "tenant-b")).thenReturn(null);
        when(sessions.insert(anyString(), anyString(), anyString(), anyString(), anyString(), any(), any()))
                .thenReturn(0);
        DatabaseConversationHistoryStore store = new DatabaseConversationHistoryStore(sessions, messages);

        assertThatThrownBy(() -> store.addMessage("conv-1", "user", "后来的消息", "bob", "tenant-b"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("已被其他用户占用");
        verify(messages, never()).insert(any(), any(), any(), any(), any(), any());
    }
}
