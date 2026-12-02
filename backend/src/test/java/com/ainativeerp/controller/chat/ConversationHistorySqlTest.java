package com.ainativeerp.controller.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.stream.Stream;

import com.ainativeerp.mapper.chat.ConversationMessageMapper;
import com.ainativeerp.mapper.chat.ConversationSessionMapper;
import com.ainativeerp.security.ChatSecurityConfiguration;
import com.ainativeerp.service.chat.DatabaseConversationHistoryStore;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class ConversationHistorySqlTest {

    @Test
    void pathsCoverChatIncludingStream() {
        assertThat(ChatPaths.matches("GET", ChatPaths.HEALTH)).isTrue();
        assertThat(ChatPaths.matches("POST", ChatPaths.SEND)).isTrue();
        assertThat(ChatPaths.matches("GET", ChatPaths.SEND)).isFalse();
        assertThat(ChatPaths.matches("POST", ChatPaths.STREAM)).isTrue();
        assertThat(ChatPaths.matches("GET", ChatPaths.STREAM)).isFalse();
        assertThat(ChatPaths.matches("POST", ChatPaths.ANALYZE_DASHBOARD)).isTrue();
        assertThat(ChatPaths.matches("GET", ChatPaths.ANALYZE_DASHBOARD)).isFalse();
        assertThat(ChatPaths.matches("GET", ChatPaths.HISTORY_PREFIX + "conv-1")).isTrue();
        assertThat(ChatPaths.matches("DELETE", ChatPaths.HISTORY_PREFIX + "conv-1")).isTrue();
        assertThat(ChatPaths.matches("POST", ChatPaths.HISTORY_PREFIX + "conv-1")).isFalse();
        assertThat(ChatPaths.matches("GET", ChatPaths.HISTORY_PREFIX)).isFalse();
        assertThat(ChatPaths.matches("GET", ChatPaths.CONVERSATIONS)).isTrue();
        assertThat(ChatPaths.matches("POST", ChatPaths.CONVERSATIONS)).isTrue();
        assertThat(ChatPaths.matches("DELETE", ChatPaths.CONVERSATIONS)).isFalse();
        assertThat(ChatPaths.matches("GET", ChatPaths.CONVERSATIONS_PREFIX + "conv-1")).isTrue();
        assertThat(ChatPaths.matches("PUT", ChatPaths.CONVERSATIONS_PREFIX + "conv-1")).isTrue();
        assertThat(ChatPaths.matches("DELETE", ChatPaths.CONVERSATIONS_PREFIX + "conv-1")).isTrue();
        assertThat(ChatPaths.matches("POST", ChatPaths.CONVERSATIONS_PREFIX + "conv-1")).isFalse();
        assertThat(ChatPaths.matches("GET", ChatPaths.CONVERSATIONS_PREFIX)).isFalse();
    }

    @Test
    void chatBeansStayInPilotProfile() {
        assertThat(ChatController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot");
        assertThat(ChatStreamController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot");
        assertThat(ChatSecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot");
        assertThat(ConversationSessionMapper.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot");
        assertThat(ConversationMessageMapper.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot");
    }

    @Test
    void everyStatementUsesErpSchemaAndTenantColumns() {
        for (Class<?> mapper : new Class<?>[] {ConversationSessionMapper.class, ConversationMessageMapper.class}) {
            for (Method method : mapper.getDeclaredMethods()) {
                String sql = sql(method);
                if (sql.isBlank()) {
                    continue;
                }
                assertThat(sql).as(mapper.getSimpleName() + "#" + method.getName()).doesNotContain("public.");
                assertThat(sql).containsPattern("erp\\.\"Conversation(Sessions|Messages)\"");
                assertThat(sql).contains("\"UserId\"").contains("\"TenantId\"");
            }
        }
    }

    @Test
    void titlesTruncateAtFiftyCharactersAndFlattenNewlines() {
        assertThat(DatabaseConversationHistoryStore.truncateTitle("  短标题  ")).isEqualTo("短标题");
        String longTitle = "x".repeat(60);
        String truncated = DatabaseConversationHistoryStore.truncateTitle(longTitle);
        assertThat(truncated).hasSize(51);
        assertThat(truncated).endsWith("…");
        assertThat(truncated.substring(0, 50)).isEqualTo("x".repeat(50));
        assertThat(DatabaseConversationHistoryStore.truncateTitle("第一行\r\n第二行")).isEqualTo("第一行  第二行");
    }

    private static String sql(Method method) {
        return Stream.of(
                        select(method),
                        insert(method),
                        update(method),
                        delete(method))
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElse("");
    }

    private static String select(Method method) {
        Select annotation = method.getAnnotation(Select.class);
        return annotation == null ? null : String.join("\n", annotation.value());
    }

    private static String insert(Method method) {
        Insert annotation = method.getAnnotation(Insert.class);
        return annotation == null ? null : String.join("\n", annotation.value());
    }

    private static String update(Method method) {
        Update annotation = method.getAnnotation(Update.class);
        return annotation == null ? null : String.join("\n", annotation.value());
    }

    private static String delete(Method method) {
        Delete annotation = method.getAnnotation(Delete.class);
        return annotation == null ? null : String.join("\n", annotation.value());
    }
}
