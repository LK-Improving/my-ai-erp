package com.ainativeerp.service.knowledge;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.ainativeerp.config.AiProperties;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * 知识库 Embedding 与 Qdrant HTTP 客户端，供检索、状态查询与导入共用。
 * 严格限定在显式配置的独立知识文档集合（ERP_KNOWLEDGE_COLLECTION）内操作，
 * 按 tenantId + documentType=knowledge_article 做租户隔离，绝不触碰 .NET 意图库集合。
 */
@Component
@Profile("postgres & sales-pilot")
public class KnowledgeVectorClient {

    public static final String ARTICLE_TYPE = "knowledge_article";

    private final AiProperties properties;
    private final RestClient http;

    public KnowledgeVectorClient(AiProperties properties) {
        this.properties = properties;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    public boolean isCollectionConfigured() {
        String collection = properties.getQdrant().getKnowledgeCollection();
        return collection != null && !collection.isBlank();
    }

    public String collectionName() {
        return properties.getQdrant().getKnowledgeCollection();
    }

    public int batchSize() {
        int configured = properties.getEmbedding().getBatchSize();
        return configured <= 0 ? 32 : configured;
    }

    public List<Double> embed(String text) {
        var config = properties.getEmbedding();
        boolean ollama = "Ollama".equalsIgnoreCase(config.getProvider());
        if (!ollama && (config.getApiKey() == null || config.getApiKey().isBlank())) {
            throw new IllegalStateException("Embedding 密钥未配置");
        }
        var request = http.post().uri(config.getEndpoint()).contentType(MediaType.APPLICATION_JSON);
        if (!ollama) {
            request.headers(headers -> headers.setBearerAuth(config.getApiKey()));
        }
        JsonNode response = request.body(Map.of("model", config.getModel(), ollama ? "prompt" : "input", text))
                .retrieve().body(JsonNode.class);
        if (response == null) {
            throw new IllegalStateException("Embedding 响应为空");
        }
        JsonNode vector = ollama ? response.path("embedding") : response.path("data").path(0).path("embedding");
        if (!vector.isArray() || vector.isEmpty() || vector.size() != config.getDimensions()) {
            throw new IllegalStateException("Embedding 向量维度不匹配");
        }
        List<Double> values = new ArrayList<>(vector.size());
        for (JsonNode element : vector) {
            if (!element.isNumber() || !Double.isFinite(element.asDouble())) {
                throw new IllegalStateException("Embedding 向量包含非法数值");
            }
            values.add(element.asDouble());
        }
        return values;
    }

    public List<SearchHit> search(String tenantId, List<Double> vector, int topK, double minScore) {
        var filter = tenantArticleFilter(tenantId);
        JsonNode response = http.post()
                .uri(collectionUrl() + "/points/search")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "vector", vector,
                        "limit", topK,
                        "filter", filter,
                        "score_threshold", minScore,
                        "with_payload", List.of("tenantId", "documentType", "title", "content"),
                        "with_vector", false))
                .retrieve()
                .body(JsonNode.class);
        if (response == null || !response.path("result").isArray()) {
            throw new IllegalStateException("Qdrant 检索响应格式异常");
        }
        List<SearchHit> hits = new ArrayList<>();
        for (JsonNode point : response.path("result")) {
            JsonNode payload = point.path("payload");
            if (!tenantId.equals(payload.path("tenantId").asText())
                    || !ARTICLE_TYPE.equals(payload.path("documentType").asText())
                    || !point.path("score").isNumber()) {
                continue;
            }
            double score = point.path("score").asDouble();
            String title = payload.path("title").textValue();
            String content = payload.path("content").textValue();
            if (!Double.isFinite(score) || score < minScore || title == null || title.isBlank()
                    || content == null || content.isBlank()) {
                continue;
            }
            hits.add(new SearchHit(title, content, score));
            if (hits.size() == topK) {
                break;
            }
        }
        return List.copyOf(hits);
    }

    public void ensureCollection() {
        try {
            http.get().uri(collectionUrl()).retrieve().toBodilessEntity();
            return;
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode() != HttpStatusCode.valueOf(404)) {
                throw ex;
            }
        }
        http.put()
                .uri(collectionUrl())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("vectors", Map.of(
                        "size", properties.getEmbedding().getDimensions(),
                        "distance", "Cosine")))
                .retrieve()
                .toBodilessEntity();
    }

    public void deleteTenantArticles(String tenantId) {
        try {
            http.post()
                    .uri(collectionUrl() + "/points/delete?wait=true")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("filter", tenantArticleFilter(tenantId)))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode() != HttpStatusCode.valueOf(404)) {
                throw ex;
            }
        }
    }

    public void upsertArticles(String tenantId, List<UpsertPoint> points) {
        if (points == null || points.isEmpty()) {
            return;
        }
        List<Map<String, Object>> encoded = new ArrayList<>(points.size());
        for (UpsertPoint point : points) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("tenantId", tenantId);
            payload.put("documentType", ARTICLE_TYPE);
            payload.put("title", point.title());
            payload.put("content", point.content());

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", point.id());
            item.put("vector", point.vector());
            item.put("payload", payload);
            encoded.add(item);
        }
        http.put()
                .uri(collectionUrl() + "/points?wait=true")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("points", encoded))
                .retrieve()
                .toBodilessEntity();
    }

    public long countTenantArticles(String tenantId) {
        try {
            JsonNode response = http.post()
                    .uri(collectionUrl() + "/points/count")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("filter", tenantArticleFilter(tenantId), "exact", true))
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || !response.path("result").path("count").isNumber()) {
                throw new IllegalStateException("Qdrant 计数响应格式异常");
            }
            return response.path("result").path("count").asLong();
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode() == HttpStatusCode.valueOf(404)) {
                return 0L;
            }
            throw ex;
        }
    }

    private String collectionUrl() {
        String base = properties.getQdrant().getEndpoint().strip().replaceFirst("/+$", "");
        return base + "/collections/" + properties.getQdrant().getKnowledgeCollection();
    }

    private static Map<String, Object> tenantArticleFilter(String tenantId) {
        return Map.of("must", List.of(
                Map.of("key", "tenantId", "match", Map.of("value", tenantId)),
                Map.of("key", "documentType", "match", Map.of("value", ARTICLE_TYPE))));
    }

    public record SearchHit(String title, String content, double score) {
    }

    public record UpsertPoint(String id, List<Double> vector, String title, String content) {
    }
}
