package com.ainativeerp.service.tool.handler;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;
import com.ainativeerp.service.knowledge.KnowledgeVectorClient;
import com.ainativeerp.service.tool.ReadOnlyToolHandler;
import com.ainativeerp.service.tool.ToolResults;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("postgres & sales-pilot")
public class QueryKnowledgeToolHandler implements ReadOnlyToolHandler {
    private static final UUID EMPTY_TENANT = new UUID(0, 0);
    private static final double MIN_SCORE = 0.5;
    private final KnowledgeVectorClient vectorClient;

    public QueryKnowledgeToolHandler(KnowledgeVectorClient vectorClient) {
        this.vectorClient = vectorClient;
    }

    @Override
    public String toolName() {
        return "query_knowledge";
    }

    @Override
    public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
        String tenantId = identity == null ? null : identity.tenantId();
        UUID tenant = tenantId != null && tenantId.matches("(?i)[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")
                ? UUID.fromString(tenantId) : null;
        if (tenant == null || EMPTY_TENANT.equals(tenant)) {
            return ToolResult.failure(toolName(), traceId, "PERMISSION_DENIED", "知识检索需要有效的租户身份");
        }
        if (!(parameters.get("query") instanceof String raw) || raw.isBlank() || raw.length() > 1000) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "query 必须为 1–1000 字符的检索词");
        }
        int topK;
        try {
            Object value = parameters.get("topK");
            topK = value == null ? 3 : new BigDecimal(value.toString()).intValueExact();
            if (topK < 1 || topK > 5) throw new IllegalArgumentException();
        } catch (IllegalArgumentException | ArithmeticException ex) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "topK 必须为 1–5 的整数");
        }
        if (!vectorClient.isCollectionConfigured()) {
            return ToolResult.failure(toolName(), traceId, "TOOL_NOT_OPEN", "知识文档集合未配置");
        }
        try {
            List<Double> vector = vectorClient.embed(raw.strip());
            List<Hit> results = vectorClient.search(tenant.toString(), vector, topK, MIN_SCORE).stream()
                    .map(hit -> new Hit(limit(hit.title(), 80), limit(hit.content(), 450), hit.score()))
                    .toList();
            String message = results.isEmpty() ? "未找到相关知识" : "找到 " + results.size() + " 条相关知识";
            return ToolResults.success(toolName(), traceId, Map.of("results", results, "resultCount", results.size()), message, null);
        } catch (RuntimeException ex) {
            // 不透传上游响应、地址、凭据或检索词。
            return ToolResult.failure(toolName(), traceId, "KNOWLEDGE_UNAVAILABLE", "知识检索暂不可用，请稍后重试");
        }
    }

    private static String limit(String value, int maxChars) {
        // 先限制 UTF-16 长度并去掉高开销的控制字符，使五条转义后的 JSON 仍落在聊天回填预算内。
        String text = value.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", " ").strip();
        if (text.length() <= maxChars) return text;
        int end = Character.isHighSurrogate(text.charAt(maxChars - 1)) ? maxChars - 1 : maxChars;
        return text.substring(0, end) + "…";
    }

    public record Hit(String title, String content, double score) {}
}
