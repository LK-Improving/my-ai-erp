package com.ainativeerp.service.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.ainativeerp.config.AiProperties;
import com.ainativeerp.model.agent.AgentTrace;
import com.ainativeerp.model.agent.TraceStatus;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;
import com.ainativeerp.service.chat.ChatService;
import com.ainativeerp.service.chat.ChatStreamService;
import com.ainativeerp.service.chat.ChatToolCatalog;
import com.ainativeerp.service.chat.ConversationHistoryStore;
import com.ainativeerp.service.chat.ResolvedChatIdentity;
import com.ainativeerp.service.chat.SpringAiChatAssistant;
import com.ainativeerp.service.tool.ReadOnlyToolHandler;
import com.ainativeerp.service.tool.ToolExecutionRuntime;
import com.ainativeerp.service.tool.ToolPermissionGuard;
import com.ainativeerp.service.tool.ToolRegistry;
import com.ainativeerp.service.tool.ToolResults;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

class AgentTraceServiceTest {

    @Test
    void recordsAgentAndToolStepsAndCompletesTrace() {
        AgentTraceService service = new AgentTraceService();

        AgentTrace trace = service.startTrace("conv-1", "查库存");
        assertThat(trace.traceId()).hasSize(32);
        assertThat(trace.status()).isEqualTo(TraceStatus.IN_PROGRESS);

        service.recordToolCall(trace, "query_inventory", "ChatAssistant", Duration.ofMillis(12), true, null);
        service.recordAgentInvocation(trace, "ChatAssistant", Duration.ofMillis(45), true, null);
        service.completeTrace(trace, "库存共有 10 件");

        AgentTrace loaded = service.getTrace(trace.traceId());
        assertThat(loaded).isNotNull();
        assertThat(loaded.status()).isEqualTo(TraceStatus.COMPLETED);
        assertThat(loaded.finalResponse()).isEqualTo("库存共有 10 件");
        assertThat(loaded.totalDuration()).isNotNull();
        assertThat(loaded.agentSteps()).hasSize(1);
        assertThat(loaded.agentSteps().get(0).agentName()).isEqualTo("ChatAssistant");
        assertThat(loaded.agentSteps().get(0).duration()).isEqualTo(Duration.ofMillis(45));
        assertThat(loaded.toolSteps()).hasSize(1);
        assertThat(loaded.toolSteps().get(0).toolName()).isEqualTo("query_inventory");
        assertThat(loaded.toolSteps().get(0).duration()).isEqualTo(Duration.ofMillis(12));
    }

    @Test
    void failTraceMarksStatusFailedAndFormatsFinalResponse() {
        AgentTraceService service = new AgentTraceService();
        AgentTrace trace = service.startTrace("conv-err", "失败测试");

        service.failTrace(trace, "模型超时");

        assertThat(trace.status()).isEqualTo(TraceStatus.FAILED);
        assertThat(trace.finalResponse()).isEqualTo("执行失败: 模型超时");
        assertThat(trace.endTime()).isNotNull();
    }

    @Test
    void filtersByConversationIdAndBoundsCapacityTo200() {
        AgentTraceService service = new AgentTraceService();
        String firstId = null;
        for (int i = 1; i <= 215; i++) {
            AgentTrace trace = service.startTrace(i % 2 == 0 ? "conv-even" : "conv-odd", "q-" + i);
            if (i == 1) {
                firstId = trace.traceId();
            }
        }

        assertThat(service.getTrace(firstId)).isNull();
        List<AgentTrace> all = service.getRecentTraces(null, 300);
        assertThat(all).hasSize(AgentTraceService.MAX_TRACES);
        assertThat(all.get(0).userInput()).isEqualTo("q-215");

        List<AgentTrace> even = service.getRecentTraces("conv-even", 5);
        assertThat(even).hasSize(5);
        assertThat(even).allSatisfy(t -> assertThat(t.conversationId()).isEqualTo("conv-even"));
        assertThat(service.getRecentTraces(null, 0)).isEmpty();
    }

    @Test
    void chatWithReadOnlyToolRecordsAgentAndToolStepsInTrace() throws Exception {
        AgentTraceService traceService = new AgentTraceService();
        ToolRegistry registry = new ToolRegistry();
        ReadOnlyToolHandler inventoryHandler = new ReadOnlyToolHandler() {
            @Override
            public String toolName() {
                return "query_inventory";
            }

            @Override
            public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
                return ToolResults.success(
                        "query_inventory", traceId, List.of(Map.of("productName", "螺栓", "quantityOnHand", 10)),
                        "库存查询成功", "返回 1 行");
            }
        };
        ToolExecutionRuntime runtime = new ToolExecutionRuntime(
                registry, new ToolPermissionGuard(), List.of(inventoryHandler), traceService);

        AiProperties properties = new AiProperties();
        properties.getChat().setProvider("DeepSeek");
        properties.getChat().setApiKey("synthetic-key");
        properties.getChat().setModel("deepseek-chat");

        ChatModel scriptedModel = new ChatModel() {
            private int step = 0;

            @Override
            public ChatResponse call(Prompt prompt) {
                if (step++ == 0) {
                    AssistantMessage toolCall = AssistantMessage.builder()
                            .content("")
                            .toolCalls(List.of(new AssistantMessage.ToolCall(
                                    "call-1", "function", "query_inventory", "{}")))
                            .build();
                    return new ChatResponse(List.of(new Generation(toolCall)));
                }
                return new ChatResponse(List.of(new Generation(new AssistantMessage("当前库存 10 件螺栓"))));
            }
        };

        var constructor = SpringAiChatAssistant.class.getDeclaredConstructor(
                AiProperties.class,
                ToolExecutionRuntime.class,
                ChatToolCatalog.class,
                ObjectMapper.class,
                ChatModel.class);
        constructor.setAccessible(true);
        SpringAiChatAssistant assistant = constructor.newInstance(
                properties, runtime, new ChatToolCatalog(registry), new ObjectMapper(), scriptedModel);

        ConversationHistoryStore historyStore = Mockito.mock(ConversationHistoryStore.class);
        Mockito.when(historyStore.history(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt()))
                .thenReturn(List.of());

        ChatService chatService = new ChatService(assistant, historyStore, traceService);
        ResolvedChatIdentity identity = new ResolvedChatIdentity(
                "alice", "tenant-a", new ToolIdentity("alice", "tenant-a", "Admin", List.of("*")));

        var response = chatService.send(identity, "帮我查螺栓库存", "conv-tool-1");

        assertThat(response.success()).isTrue();
        assertThat(response.message()).isEqualTo("当前库存 10 件螺栓");

        List<AgentTrace> traces = traceService.getRecentTraces("conv-tool-1", 10);
        assertThat(traces).hasSize(1);
        AgentTrace trace = traces.get(0);
        assertThat(trace.status()).isEqualTo(TraceStatus.COMPLETED);
        assertThat(trace.userInput()).isEqualTo("帮我查螺栓库存");
        assertThat(trace.finalResponse()).isEqualTo("当前库存 10 件螺栓");
        assertThat(trace.totalDuration()).isNotNull();
        assertThat(trace.agentSteps()).hasSize(1);
        assertThat(trace.agentSteps().get(0).agentName()).isEqualTo("ChatAssistant");
        assertThat(trace.agentSteps().get(0).success()).isTrue();
        assertThat(trace.agentSteps().get(0).duration()).isNotNull();
        assertThat(trace.toolSteps()).hasSize(1);
        assertThat(trace.toolSteps().get(0).toolName()).isEqualTo("query_inventory");
        assertThat(trace.toolSteps().get(0).agentName()).isEqualTo("ChatAssistant");
        assertThat(trace.toolSteps().get(0).success()).isTrue();
        assertThat(trace.toolSteps().get(0).duration()).isNotNull();
        assertThat(AgentTraceContext.current()).isNull();
    }

    @Test
    void streamFailureMarksTraceFailedAndCleansContext() {
        AgentTraceService traceService = new AgentTraceService();
        ConversationHistoryStore historyStore = Mockito.mock(ConversationHistoryStore.class);
        Mockito.when(historyStore.history(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt()))
                .thenReturn(List.of());

        ChatStreamService streamService = new ChatStreamService(new com.ainativeerp.service.chat.ChatAssistant() {
            @Override
            public String answer(ToolIdentity identity, List<com.ainativeerp.service.chat.ChatTurn> history, String userInput) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void streamAnswer(
                    ToolIdentity identity,
                    List<com.ainativeerp.service.chat.ChatTurn> history,
                    String userInput,
                    java.util.function.Consumer<String> onToken,
                    java.util.function.BooleanSupplier cancelled) {
                throw new IllegalStateException("upstream timeout");
            }
        }, historyStore, traceService);

        ResolvedChatIdentity identity = new ResolvedChatIdentity(
                "alice", "tenant-a", new ToolIdentity("alice", "tenant-a", "Admin", List.of("*")));

        streamService.stream(identity, "流式失败", "conv-stream-fail", () -> false, new ChatStreamService.ChatStreamListener() {
            @Override
            public void meta(String conversationId) {}

            @Override
            public void content(String token) {}

            @Override
            public void done(String conversationId) {}

            @Override
            public void error(String message) {}
        });

        List<AgentTrace> traces = traceService.getRecentTraces("conv-stream-fail", 5);
        assertThat(traces).hasSize(1);
        assertThat(traces.get(0).status()).isEqualTo(TraceStatus.FAILED);
        assertThat(traces.get(0).finalResponse()).isEqualTo("执行失败: upstream timeout");
        assertThat(traces.get(0).agentSteps()).hasSize(1);
        assertThat(traces.get(0).agentSteps().get(0).success()).isFalse();
        assertThat(AgentTraceContext.current()).isNull();
    }

    @Test
    void streamCancelledAfterModelCompletesDoesNotRecordDuplicateAgentStep() {
        AgentTraceService traceService = new AgentTraceService();
        ConversationHistoryStore historyStore = Mockito.mock(ConversationHistoryStore.class);
        Mockito.when(historyStore.history(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt()))
                .thenReturn(List.of());

        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
        ChatStreamService streamService = new ChatStreamService(new com.ainativeerp.service.chat.ChatAssistant() {
            @Override
            public String answer(
                    ToolIdentity identity, List<com.ainativeerp.service.chat.ChatTurn> history, String userInput) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void streamAnswer(
                    ToolIdentity identity,
                    List<com.ainativeerp.service.chat.ChatTurn> history,
                    String userInput,
                    java.util.function.Consumer<String> onToken,
                    java.util.function.BooleanSupplier stop) {
                onToken.accept("已完成输出");
                cancelled.set(true);
            }
        }, historyStore, traceService);

        ResolvedChatIdentity identity = new ResolvedChatIdentity(
                "alice", "tenant-a", new ToolIdentity("alice", "tenant-a", "Admin", List.of("*")));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> streamService.stream(
                        identity,
                        "尾部取消",
                        "conv-tail-cancel",
                        cancelled::get,
                        new ChatStreamService.ChatStreamListener() {
                            @Override
                            public void meta(String conversationId) {}

                            @Override
                            public void content(String token) {}

                            @Override
                            public void done(String conversationId) {}

                            @Override
                            public void error(String message) {}
                        }))
                .isInstanceOf(com.ainativeerp.service.chat.ChatStreamCancelled.class);

        List<AgentTrace> traces = traceService.getRecentTraces("conv-tail-cancel", 5, "alice", "tenant-a");
        assertThat(traces).hasSize(1);
        assertThat(traces.get(0).status()).isEqualTo(TraceStatus.FAILED);
        assertThat(traces.get(0).agentSteps()).hasSize(1);
        assertThat(traces.get(0).agentSteps().get(0).success()).isTrue();
    }

    @Test
    void streamDoneWriteFailureAfterPersistenceKeepsCompletedTrace() {
        AgentTraceService traceService = new AgentTraceService();
        ConversationHistoryStore historyStore = Mockito.mock(ConversationHistoryStore.class);
        Mockito.when(historyStore.history(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt()))
                .thenReturn(List.of());

        ChatStreamService streamService = new ChatStreamService(new com.ainativeerp.service.chat.ChatAssistant() {
            @Override
            public String answer(
                    ToolIdentity identity, List<com.ainativeerp.service.chat.ChatTurn> history, String userInput) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void streamAnswer(
                    ToolIdentity identity,
                    List<com.ainativeerp.service.chat.ChatTurn> history,
                    String userInput,
                    java.util.function.Consumer<String> onToken,
                    java.util.function.BooleanSupplier stop) {
                onToken.accept("完整回复");
            }
        }, historyStore, traceService);

        ResolvedChatIdentity identity = new ResolvedChatIdentity(
                "alice", "tenant-a", new ToolIdentity("alice", "tenant-a", "Admin", List.of("*")));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> streamService.stream(
                        identity,
                        "done写失败",
                        "conv-done-fail",
                        () -> false,
                        new ChatStreamService.ChatStreamListener() {
                            @Override
                            public void meta(String conversationId) {}

                            @Override
                            public void content(String token) {}

                            @Override
                            public void done(String conversationId) {
                                throw new com.ainativeerp.service.chat.ChatStreamCancelled();
                            }

                            @Override
                            public void error(String message) {}
                        }))
                .isInstanceOf(com.ainativeerp.service.chat.ChatStreamCancelled.class);

        List<AgentTrace> traces = traceService.getRecentTraces("conv-done-fail", 5, "alice", "tenant-a");
        assertThat(traces).hasSize(1);
        assertThat(traces.get(0).status()).isEqualTo(TraceStatus.COMPLETED);
        assertThat(traces.get(0).finalResponse()).isEqualTo("完整回复");
        assertThat(traces.get(0).agentSteps()).hasSize(1);
        assertThat(traces.get(0).agentSteps().get(0).success()).isTrue();
    }

    @Test
    void streamPersistenceFailureDoesNotDuplicateAgentStepOrPrefix() {
        AgentTraceService traceService = new AgentTraceService();
        ConversationHistoryStore historyStore = Mockito.mock(ConversationHistoryStore.class);
        Mockito.when(historyStore.history(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt()))
                .thenReturn(List.of());
        Mockito.doThrow(new IllegalStateException("db down"))
                .when(historyStore)
                .addMessage(Mockito.eq("conv-db-fail"), Mockito.eq("assistant"), Mockito.any(), Mockito.any(), Mockito.any());

        ChatStreamService streamService = new ChatStreamService(new com.ainativeerp.service.chat.ChatAssistant() {
            @Override
            public String answer(
                    ToolIdentity identity, List<com.ainativeerp.service.chat.ChatTurn> history, String userInput) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void streamAnswer(
                    ToolIdentity identity,
                    List<com.ainativeerp.service.chat.ChatTurn> history,
                    String userInput,
                    java.util.function.Consumer<String> onToken,
                    java.util.function.BooleanSupplier stop) {
                onToken.accept("回复内容");
            }
        }, historyStore, traceService);

        ResolvedChatIdentity identity = new ResolvedChatIdentity(
                "alice", "tenant-a", new ToolIdentity("alice", "tenant-a", "Admin", List.of("*")));

        streamService.stream(identity, "落库失败", "conv-db-fail", () -> false, new ChatStreamService.ChatStreamListener() {
            @Override
            public void meta(String conversationId) {}

            @Override
            public void content(String token) {}

            @Override
            public void done(String conversationId) {}

            @Override
            public void error(String message) {}
        });

        List<AgentTrace> traces = traceService.getRecentTraces("conv-db-fail", 5, "alice", "tenant-a");
        assertThat(traces).hasSize(1);
        assertThat(traces.get(0).status()).isEqualTo(TraceStatus.FAILED);
        assertThat(traces.get(0).finalResponse()).isEqualTo("执行失败: db down");
        assertThat(traces.get(0).agentSteps()).hasSize(1);
        assertThat(traces.get(0).agentSteps().get(0).success()).isTrue();
    }
}
