package com.ainativeerp.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/**
 * 验证模型配置绑定、默认值与 .NET 对齐，以及非法 provider 在启动时失败。
 * 大多用 ApplicationContextRunner 直接驱动 AiConfiguration；环境变量名映射那条启动完整应用并加载 application.yml。
 */
class AiPropertiesTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(AiConfiguration.class);

    @Test
    void defaultsMatchDotNetAppSettings() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            AiProperties properties = context.getBean(AiProperties.class);

            AiProperties.Chat chat = properties.getChat();
            assertThat(chat.getProvider()).isEqualTo("DeepSeek");
            assertThat(chat.getEndpoint()).isEqualTo("https://api.deepseek.com/chat/completions");
            assertThat(chat.getModel()).isEqualTo("deepseek-chat");
            assertThat(chat.getTimeoutSeconds()).isEqualTo(60);
            assertThat(chat.getTemperature()).isEqualTo(0.7);
            assertThat(chat.getMaxTokens()).isEqualTo(2000);
            assertThat(chat.getApiKey()).isEmpty();
            assertThat(chat.isConfigOk()).isFalse();

            assertThat(properties.getEmbedding().getProvider()).isEqualTo("Ollama");
            assertThat(properties.getEmbedding().getBatchSize()).isEqualTo(32);
            assertThat(properties.getEmbedding().getDimensions()).isEqualTo(768);

            assertThat(properties.getOllama().getEndpoint()).isEqualTo("http://localhost:11434");
            assertThat(properties.getOllama().getModel()).isEqualTo("nomic-embed-text");

            assertThat(properties.getQdrant().getEndpoint()).isEqualTo("http://localhost:6333");
            assertThat(properties.getQdrant().getGrpcEndpoint()).isEqualTo("http://localhost:6334");
            assertThat(properties.getQdrant().getCollectionName()).isEqualTo("erp_intent_knowledge");
        });
    }

    @Test
    void bindsOverrideValuesLikeDotNetEnvironmentVariables() {
        runner.withPropertyValues(
                        "erp.ai.chat.provider=OpenAI",
                        "erp.ai.chat.endpoint=https://api.openai.com/v1/chat/completions",
                        "erp.ai.chat.model=gpt-4o",
                        "erp.ai.chat.api-key=sk-synthetic",
                        "erp.ai.chat.timeout-seconds=30",
                        "erp.ai.chat.temperature=0.2",
                        "erp.ai.chat.max-tokens=1024",
                        "erp.ai.embedding.provider=SiliconFlow",
                        "erp.ai.embedding.endpoint=https://api.siliconflow.cn/v1/embeddings",
                        "erp.ai.embedding.model=BAAI/bge-m3",
                        "erp.ai.embedding.batch-size=64",
                        "erp.ai.embedding.dimensions=1024")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    AiProperties properties = context.getBean(AiProperties.class);

                    AiProperties.Chat chat = properties.getChat();
                    assertThat(chat.getProvider()).isEqualTo("OpenAI");
                    assertThat(chat.getEndpoint()).isEqualTo("https://api.openai.com/v1/chat/completions");
                    assertThat(chat.getModel()).isEqualTo("gpt-4o");
                    assertThat(chat.getTimeoutSeconds()).isEqualTo(30);
                    assertThat(chat.getTemperature()).isEqualTo(0.2);
                    assertThat(chat.getMaxTokens()).isEqualTo(1024);
                    assertThat(chat.getApiKey()).isEqualTo("sk-synthetic");
                    assertThat(chat.isConfigOk()).isTrue();

                    assertThat(properties.getEmbedding().getProvider()).isEqualTo("SiliconFlow");
                    assertThat(properties.getEmbedding().getModel()).isEqualTo("BAAI/bge-m3");
                    assertThat(properties.getEmbedding().getBatchSize()).isEqualTo(64);
                    assertThat(properties.getEmbedding().getDimensions()).isEqualTo(1024);
                });
    }

    @Test
    void blankProviderFallsBackToDotNetDefault() {
        runner.withPropertyValues("erp.ai.chat.provider=", "erp.ai.embedding.provider=")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    AiProperties properties = context.getBean(AiProperties.class);
                    assertThat(properties.getChat().getProvider()).isEqualTo("DeepSeek");
                    assertThat(properties.getEmbedding().getProvider()).isEqualTo("Ollama");
                });
    }

    @Test
    void unknownChatProviderFailsStartupWithValue() {
        runner.withPropertyValues("erp.ai.chat.provider=Bogus")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("erp.ai.chat.provider")
                            .hasStackTraceContaining("Bogus");
                });
    }

    @Test
    void unknownEmbeddingProviderFailsStartupWithValue() {
        runner.withPropertyValues("erp.ai.embedding.provider=Bogus")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("erp.ai.embedding.provider")
                            .hasStackTraceContaining("Bogus");
                });
    }

    @Test
    void blankChatModelAndEndpointFallBackLikeDotNet() {
        runner.withPropertyValues("erp.ai.chat.model=", "erp.ai.chat.endpoint=")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    AiProperties.Chat chat = context.getBean(AiProperties.class).getChat();
                    assertThat(chat.getProvider()).isEqualTo("DeepSeek");
                    assertThat(chat.getModel()).isEqualTo("deepseek-chat");
                    assertThat(chat.getEndpoint()).isEqualTo("https://api.deepseek.com");
                });
    }

    /**
     * 直接设置 .NET 同名环境变量名（CHAT_PROVIDER、CHAT_MODEL、DEEPSEEK_API_KEY、EMBEDDING_*），
     * 经 application.yml 的 ${VAR:default} 解析。若占位符键名与 .NET 不一致，这条会失败。
     */
    @Test
    void environmentVariableNamesMapThroughApplicationYml() {
        Map<String, Object> env = Map.of(
                "CHAT_PROVIDER", "OpenAI",
                "CHAT_ENDPOINT", "https://api.openai.com/v1/chat/completions",
                "CHAT_MODEL", "gpt-4o",
                "DEEPSEEK_API_KEY", "sk-env-binding-test",
                "EMBEDDING_PROVIDER", "SiliconFlow",
                "EMBEDDING_ENDPOINT", "https://api.siliconflow.cn/v1/embeddings",
                "EMBEDDING_MODEL", "BAAI/bge-m3",
                "EMBEDDING_BATCH_SIZE", "64",
                "EMBEDDING_DIMENSIONS", "1024");

        SpringApplication application = new SpringApplication(AiConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.addInitializers(context -> context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("env-binding-test", env)));

        try (ConfigurableApplicationContext context = application.run()) {
            AiProperties properties = context.getBean(AiProperties.class);

            AiProperties.Chat chat = properties.getChat();
            assertThat(chat.getProvider()).isEqualTo("OpenAI");
            assertThat(chat.getEndpoint()).isEqualTo("https://api.openai.com/v1/chat/completions");
            assertThat(chat.getModel()).isEqualTo("gpt-4o");
            assertThat(chat.getApiKey()).isEqualTo("sk-env-binding-test");
            assertThat(chat.getTimeoutSeconds()).isEqualTo(60);
            assertThat(chat.getTemperature()).isEqualTo(0.7);
            assertThat(chat.getMaxTokens()).isEqualTo(2000);

            assertThat(properties.getEmbedding().getProvider()).isEqualTo("SiliconFlow");
            assertThat(properties.getEmbedding().getEndpoint())
                    .isEqualTo("https://api.siliconflow.cn/v1/embeddings");
            assertThat(properties.getEmbedding().getModel()).isEqualTo("BAAI/bge-m3");
            assertThat(properties.getEmbedding().getBatchSize()).isEqualTo(64);
            assertThat(properties.getEmbedding().getDimensions()).isEqualTo(1024);
        }
    }
}
