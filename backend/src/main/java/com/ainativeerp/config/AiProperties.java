package com.ainativeerp.config;

import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 模型接入配置。字段默认值与父仓库 .NET appsettings.json 的 Chat/Ollama/Qdrant 一致，
 * Embedding 节在 appsettings.json 里没有，默认值取 .NET 代码和 Compose 的编译期缺省。
 * 缺 API key 不阻止启动；非法 provider 在启动时直接失败。
 */
@ConfigurationProperties(prefix = "erp.ai")
public class AiProperties implements InitializingBean {

    private static final List<String> CHAT_PROVIDERS = List.of("DeepSeek", "OpenAI", "AzureOpenAI", "Ollama");
    private static final List<String> EMBEDDING_PROVIDERS =
            List.of("Ollama", "SiliconFlow", "OpenAI", "OpenAICompatible");

    private Chat chat = new Chat();
    private Embedding embedding = new Embedding();
    private Ollama ollama = new Ollama();
    private Qdrant qdrant = new Qdrant();

    public Chat getChat() {
        return chat;
    }

    public void setChat(Chat chat) {
        this.chat = chat;
    }

    public Embedding getEmbedding() {
        return embedding;
    }

    public void setEmbedding(Embedding embedding) {
        this.embedding = embedding;
    }

    public Ollama getOllama() {
        return ollama;
    }

    public void setOllama(Ollama ollama) {
        this.ollama = ollama;
    }

    public Qdrant getQdrant() {
        return qdrant;
    }

    public void setQdrant(Qdrant qdrant) {
        this.qdrant = qdrant;
    }

    @Override
    public void afterPropertiesSet() {
        chat.setProvider(requireProvider("erp.ai.chat.provider", chat.getProvider(), "DeepSeek", CHAT_PROVIDERS));
        embedding.setProvider(
                requireProvider("erp.ai.embedding.provider", embedding.getProvider(), "Ollama", EMBEDDING_PROVIDERS));
        normalizeChatDefaults(chat);
        String collection = qdrant.getKnowledgeCollection().trim();
        if (!collection.isEmpty() && (!collection.matches("[A-Za-z0-9_-]{1,128}")
                || collection.equalsIgnoreCase(qdrant.getCollectionName().trim()))) {
            throw new IllegalStateException("知识文档集合名必须有效，且与意图库集合不同");
        }
        qdrant.setKnowledgeCollection(collection);
    }

    /**
     * 环境变量存在但为空时，Spring 的 ${VAR:default} 不会回退，会解析成空串。
     * .NET 的 ResolveModel/ResolveBaseUri 对空白分别回退到 deepseek-chat 和提供方基址，这里对齐。
     */
    private static void normalizeChatDefaults(Chat chat) {
        if (chat.getModel() == null || chat.getModel().isBlank()) {
            chat.setModel("deepseek-chat");
        }
        String endpoint = chat.getEndpoint() == null ? "" : chat.getEndpoint().trim();
        chat.setEndpoint(endpoint.isEmpty() ? defaultChatEndpoint(chat.getProvider()) : endpoint);
    }

    private static String defaultChatEndpoint(String provider) {
        String normalized = provider == null ? "" : provider.toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "openai" -> "https://api.openai.com/v1";
            case "ollama" -> "http://localhost:11434/v1";
            case "azureopenai" -> "https://localhost";
            default -> "https://api.deepseek.com";
        };
    }

    /**
     * 空白视为未配置，回退到 .NET 缺省；非空白必须命中允许集合（大小写不敏感），否则启动失败并回报原始值。
     */
    private static String requireProvider(String name, String value, String fallback, List<String> allowed) {
        String candidate = value == null ? "" : value.trim();
        if (candidate.isEmpty()) {
            return fallback;
        }
        for (String allowedValue : allowed) {
            if (allowedValue.equalsIgnoreCase(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException(
                name + " must be one of " + String.join(", ", allowed) + " but was '" + value + "'");
    }

    public static final class Chat {

        private String provider = "DeepSeek";
        private String endpoint = "https://api.deepseek.com/chat/completions";
        private String apiKey = "";
        private String model = "deepseek-chat";
        private int timeoutSeconds = 60;
        private double temperature = 0.7;
        private int maxTokens = 2000;

        /** Ollama 的兼容端点不需要密钥，其余提供方在缺 key 时健康检查不通过。 */
        public boolean requiresApiKey() {
            return !"ollama".equalsIgnoreCase(provider);
        }

        public boolean isConfigOk() {
            return !requiresApiKey() || (apiKey != null && !apiKey.isBlank());
        }

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }

        public String getEndpoint() {
            return endpoint;
        }

        public void setEndpoint(String endpoint) {
            this.endpoint = endpoint;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public int getTimeoutSeconds() {
            return timeoutSeconds;
        }

        public void setTimeoutSeconds(int timeoutSeconds) {
            this.timeoutSeconds = timeoutSeconds;
        }

        public double getTemperature() {
            return temperature;
        }

        public void setTemperature(double temperature) {
            this.temperature = temperature;
        }

        public int getMaxTokens() {
            return maxTokens;
        }

        public void setMaxTokens(int maxTokens) {
            this.maxTokens = maxTokens;
        }
    }

    public static final class Embedding {

        private String provider = "Ollama";
        private String endpoint = "http://localhost:11434/api/embeddings";
        private String apiKey = "";
        private String model = "nomic-embed-text";
        private int batchSize = 32;
        private int dimensions = 768;

        public String getProvider() {
            return provider;
        }

        public void setProvider(String provider) {
            this.provider = provider;
        }

        public String getEndpoint() {
            return endpoint;
        }

        public void setEndpoint(String endpoint) {
            this.endpoint = endpoint;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public int getDimensions() {
            return dimensions;
        }

        public void setDimensions(int dimensions) {
            this.dimensions = dimensions;
        }
    }

    public static final class Ollama {

        private String endpoint = "http://localhost:11434";
        private String model = "nomic-embed-text";

        public String getEndpoint() {
            return endpoint;
        }

        public void setEndpoint(String endpoint) {
            this.endpoint = endpoint;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }
    }

    public static final class Qdrant {

        private String endpoint = "http://localhost:6333";
        private String grpcEndpoint = "http://localhost:6334";
        private String collectionName = "erp_intent_knowledge";
        private String knowledgeCollection = "";

        public String getEndpoint() {
            return endpoint;
        }

        public void setEndpoint(String endpoint) {
            this.endpoint = endpoint;
        }

        public String getGrpcEndpoint() {
            return grpcEndpoint;
        }

        public void setGrpcEndpoint(String grpcEndpoint) {
            this.grpcEndpoint = grpcEndpoint;
        }

        public String getCollectionName() {
            return collectionName;
        }

        public void setCollectionName(String collectionName) {
            this.collectionName = collectionName;
        }

        public String getKnowledgeCollection() {
            return knowledgeCollection;
        }

        public void setKnowledgeCollection(String knowledgeCollection) {
            this.knowledgeCollection = knowledgeCollection;
        }
    }
}
