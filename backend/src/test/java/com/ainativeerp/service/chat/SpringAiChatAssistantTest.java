package com.ainativeerp.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import com.ainativeerp.config.AiProperties;
import com.ainativeerp.exception.ChatFailures;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;
import com.ainativeerp.service.tool.ReadOnlyToolHandler;
import com.ainativeerp.service.tool.ToolExecutionRuntime;
import com.ainativeerp.service.tool.ToolPermissionGuard;
import com.ainativeerp.service.tool.ToolRegistry;
import com.ainativeerp.service.tool.ToolResults;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

class SpringAiChatAssistantTest {

    private static final ToolIdentity IDENTITY =
            new ToolIdentity("alice", "tenant-a", "Admin", List.of("*"));

    @Test
    void runsReadOnlyToolAndFeedsResultBackToModel() {
        AtomicInteger executions = new AtomicInteger();
        ReadOnlyToolHandler handler = new ReadOnlyToolHandler() {
            @Override
            public String toolName() {
                return "query_inventory";
            }

            @Override
            public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
                executions.incrementAndGet();
                return ToolResults.success(
                        "query_inventory", traceId, List.of(Map.of("productName", "螺栓", "quantityOnHand", 10)),
                        "库存查询成功", "返回 1 行");
            }
        };
        SpringAiChatAssistant assistant = assistant(
                new StubChatModel(
                        toolCallResponse("call-1", "query_inventory", "{}"),
                        textResponse("库存共有 10 件螺栓")),
                handler);

        String answer = assistant.answer(IDENTITY, List.of(new ChatTurn("user", "之前问过")), "查库存");

        assertThat(answer).isEqualTo("库存共有 10 件螺栓");
        assertThat(executions).hasValue(1);
        StubChatModel model = (StubChatModel) assistantModel;
        assertThat(model.prompts).hasSize(2);
        List<Message> second = model.prompts.get(1).getInstructions();
        assertThat(second).anyMatch(ToolResponseMessage.class::isInstance);
        ToolResponseMessage toolMessage = second.stream()
                .filter(ToolResponseMessage.class::isInstance)
                .map(ToolResponseMessage.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(toolMessage.getResponses()).hasSize(1);
        assertThat(toolMessage.getResponses().get(0).name()).isEqualTo("query_inventory");
        assertThat(toolMessage.getResponses().get(0).responseData()).contains("quantityOnHand").contains("10");
    }

    @Test
    void streamsFinalAnswerTokensAfterSilentToolRound() {
        AtomicInteger executions = new AtomicInteger();
        ReadOnlyToolHandler handler = new ReadOnlyToolHandler() {
            @Override
            public String toolName() {
                return "query_inventory";
            }

            @Override
            public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
                executions.incrementAndGet();
                return ToolResults.success("query_inventory", traceId, List.of(), "库存查询成功", "返回 0 行");
            }
        };
        ScriptedStreamModel model = new ScriptedStreamModel(
                List.of(toolCallResponse("call-1", "query_inventory", "{\"q\":\"螺栓\"}")),
                List.of(textResponse("库存"), textResponse("共有"), textResponse("10")));
        SpringAiChatAssistant assistant = assistant(model, handler);
        List<String> tokens = new ArrayList<>();

        assistant.streamAnswer(IDENTITY, List.of(), "查库存", tokens::add);

        assertThat(tokens).containsExactly("库存", "共有", "10");
        assertThat(executions).hasValue(1);
        assertThat(model.prompts).hasSize(2);
        assertThat(model.prompts.get(1).getInstructions()).anyMatch(ToolResponseMessage.class::isInstance);
    }

    @Test
    void cancelStopsLaterTokens() {
        ScriptedStreamModel model = new ScriptedStreamModel(
                List.of(textResponse("甲"), textResponse("乙")));
        SpringAiChatAssistant assistant = assistant(model, null);
        List<String> tokens = new ArrayList<>();

        assertThatThrownBy(() -> assistant.streamAnswer(IDENTITY, List.of(), "你好", token -> {
            tokens.add(token);
            if (tokens.size() == 1) {
                throw new ChatStreamCancelled();
            }
        })).isInstanceOf(ChatStreamCancelled.class);

        assertThat(tokens).containsExactly("甲");
    }

    @Test
    void toolRoundPreambleIsDropped() {
        AtomicInteger executions = new AtomicInteger();
        ReadOnlyToolHandler handler = new ReadOnlyToolHandler() {
            @Override
            public String toolName() {
                return "query_inventory";
            }

            @Override
            public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
                executions.incrementAndGet();
                return ToolResults.success("query_inventory", traceId, List.of(), "库存查询成功", "返回 0 行");
            }
        };
        ScriptedStreamModel model = new ScriptedStreamModel(
                List.of(textResponse("我先查一下"), toolCallResponse("call-1", "query_inventory", "{}")),
                List.of(textResponse("库存"), textResponse("10")));
        SpringAiChatAssistant assistant = assistant(model, handler);
        List<String> tokens = new ArrayList<>();

        assistant.streamAnswer(IDENTITY, List.of(), "查库存", tokens::add);

        assertThat(tokens).containsExactly("库存", "10");
        assertThat(executions).hasValue(1);
    }

    @Test
    void cancelDuringToolRoundSkipsToolsAndFinalAnswer() {
        AtomicInteger executions = new AtomicInteger();
        ReadOnlyToolHandler handler = new ReadOnlyToolHandler() {
            @Override
            public String toolName() {
                return "query_inventory";
            }

            @Override
            public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
                executions.incrementAndGet();
                return ToolResults.success("query_inventory", traceId, List.of(), "库存查询成功", "返回 0 行");
            }
        };
        AtomicInteger completedRounds = new AtomicInteger();
        ScriptedStreamModel model = new ScriptedStreamModel(completedRounds,
                List.of(toolCallResponse("call-1", "query_inventory", "{}")),
                List.of(textResponse("不该出现")));
        SpringAiChatAssistant assistant = assistant(model, handler);
        List<String> tokens = new ArrayList<>();

        assertThatThrownBy(() -> assistant.streamAnswer(
                IDENTITY, List.of(), "查库存", tokens::add, () -> completedRounds.get() > 0))
                .isInstanceOf(ChatStreamCancelled.class);

        assertThat(tokens).isEmpty();
        assertThat(executions).hasValue(0);
        assertThat(model.prompts).hasSize(1);
    }

    @Test
    void cancelDisposesBlockedUpstreamFlux() throws Exception {
        AtomicBoolean upstreamCancelled = new AtomicBoolean(false);
        ChatModel hangingModel = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                throw new UnsupportedOperationException("stream only");
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return Flux.<ChatResponse>never().doOnCancel(() -> upstreamCancelled.set(true));
            }
        };
        SpringAiChatAssistant assistant = assistant(hangingModel, null, Duration.ofSeconds(5));
        AtomicBoolean clientGone = new AtomicBoolean(false);
        Thread canceller = new Thread(() -> {
            try {
                Thread.sleep(60);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            clientGone.set(true);
        });
        canceller.start();
        try {
            assertThatThrownBy(() -> assistant.streamAnswer(IDENTITY, List.of(), "阻塞测试", token -> {}, clientGone::get))
                    .isInstanceOf(ChatStreamCancelled.class);
        } finally {
            canceller.join(1000);
        }

        assertThat(upstreamCancelled).isTrue();
    }

    @Test
    void blockedUpstreamFluxTimesOutAndDisposesSubscription() {
        AtomicBoolean upstreamCancelled = new AtomicBoolean(false);
        ChatModel hangingModel = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                throw new UnsupportedOperationException("stream only");
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return Flux.<ChatResponse>never().doOnCancel(() -> upstreamCancelled.set(true));
            }
        };
        SpringAiChatAssistant assistant = assistant(hangingModel, null, Duration.ofMillis(120));

        assertThatThrownBy(() -> assistant.streamAnswer(IDENTITY, List.of(), "超时测试", token -> {}, () -> false))
                .isInstanceOf(ChatFailures.ModelUnavailable.class)
                .hasMessageContaining("超时");

        assertThat(upstreamCancelled).isTrue();
    }

    @Test
    void missingApiKeyFailsWithReadableReason() {
        AiProperties properties = new AiProperties();
        properties.getChat().setProvider("DeepSeek");
        properties.getChat().setApiKey("");

        ToolRegistry registry = new ToolRegistry();
        ToolExecutionRuntime runtime = new ToolExecutionRuntime(
                registry, new ToolPermissionGuard(), List.of());
        SpringAiChatAssistant assistant = new SpringAiChatAssistant(
                properties, runtime, new ChatToolCatalog(registry), new ObjectMapper());

        assertThatThrownBy(() -> assistant.answer(IDENTITY, List.of(), "你好"))
                .isInstanceOf(ChatFailures.ModelUnavailable.class)
                .hasMessageContaining("DEEPSEEK_API_KEY");
    }

    @Test
    void resolvesBaseUrlAndCompletionsPath() {
        assertThat(SpringAiChatAssistant.resolveEndpoint("https://api.deepseek.com/chat/completions"))
                .isEqualTo(new SpringAiChatAssistant.Endpoint("https://api.deepseek.com", "/chat/completions"));
        assertThat(SpringAiChatAssistant.resolveEndpoint("https://api.openai.com/v1"))
                .isEqualTo(new SpringAiChatAssistant.Endpoint("https://api.openai.com/v1", "/chat/completions"));
        assertThat(SpringAiChatAssistant.resolveEndpoint(
                        "https://x.openai.azure.com/openai/deployments/d/chat/completions?api-version=2024-02-01"))
                .isEqualTo(new SpringAiChatAssistant.Endpoint(
                        "https://x.openai.azure.com",
                        "/openai/deployments/d/chat/completions?api-version=2024-02-01"));
    }

    private ChatModel assistantModel;

    private SpringAiChatAssistant assistant(ChatModel model, ReadOnlyToolHandler handler) {
        return assistant(model, handler, null);
    }

    private SpringAiChatAssistant assistant(
            ChatModel model, ReadOnlyToolHandler handler, Duration streamRoundTimeout) {
        assistantModel = model;
        ToolRegistry registry = new ToolRegistry();
        ToolExecutionRuntime runtime = new ToolExecutionRuntime(
                registry, new ToolPermissionGuard(), handler == null ? List.of() : List.of(handler));
        AiProperties properties = new AiProperties();
        properties.getChat().setProvider("DeepSeek");
        properties.getChat().setApiKey("synthetic-key");
        properties.getChat().setModel("deepseek-chat");
        return new SpringAiChatAssistant(
                properties, runtime, new ChatToolCatalog(registry), new ObjectMapper(), model, streamRoundTimeout);
    }

    @Test
    void normalizesJsonNullToolArgumentsToEmptyMap() {
        List<Map<String, Object>> captured = new ArrayList<>();
        ReadOnlyToolHandler handler = new ReadOnlyToolHandler() {
            @Override
            public String toolName() {
                return "query_inventory";
            }

            @Override
            public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
                captured.add(parameters);
                return ToolResults.success("query_inventory", traceId, List.of(), "库存查询成功", "返回 0 行");
            }
        };
        SpringAiChatAssistant assistant = assistant(
                new StubChatModel(
                        toolCallResponse("call-null", "query_inventory", "null"),
                        textResponse("已处理空参数")),
                handler);

        assertThat(assistant.answer(IDENTITY, List.of(), "查库存")).isEqualTo("已处理空参数");
        assertThat(captured).singleElement().satisfies(params -> {
            assertThat(params).isNotNull();
            assertThat(params).isEmpty();
        });
    }

    private static ChatResponse toolCallResponse(String id, String name, String arguments) {
        AssistantMessage message = AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall(id, "function", name, arguments)))
                .build();
        return new ChatResponse(List.of(new Generation(message)));
    }

    private static ChatResponse textResponse(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static final class StubChatModel implements ChatModel {

        private final Deque<ChatResponse> responses = new ArrayDeque<>();
        private final List<Prompt> prompts = new ArrayList<>();

        private StubChatModel(ChatResponse... responses) {
            this.responses.addAll(List.of(responses));
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            return responses.removeFirst();
        }
    }

    private static final class ScriptedStreamModel implements ChatModel {

        private final Deque<List<ChatResponse>> rounds = new ArrayDeque<>();
        private final List<Prompt> prompts = new ArrayList<>();
        private final AtomicInteger completedRounds;

        @SafeVarargs
        private ScriptedStreamModel(List<ChatResponse>... rounds) {
            this(null, rounds);
        }

        @SafeVarargs
        private ScriptedStreamModel(AtomicInteger completedRounds, List<ChatResponse>... rounds) {
            this.completedRounds = completedRounds;
            this.rounds.addAll(List.of(rounds));
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            throw new UnsupportedOperationException("stream only");
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            prompts.add(prompt);
            Flux<ChatResponse> flux = Flux.fromIterable(rounds.removeFirst());
            if (completedRounds == null) {
                return flux;
            }
            return flux.doOnComplete(completedRounds::incrementAndGet);
        }
    }
}
