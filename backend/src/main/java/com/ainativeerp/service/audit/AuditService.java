package com.ainativeerp.service.audit;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.ainativeerp.exception.AuditFailures;
import com.ainativeerp.mapper.audit.AuditMapper;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot & master-data-pilot")
class AuditConfiguration {

    @Bean
    AuditService auditService(AuditMapper audit, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        return new AuditService(audit, allowList, objectMapper);
    }
}

public class AuditService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int STATISTICS_PAGE_SIZE = 10000;

    private final AuditMapper audit;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;

    public AuditService(AuditMapper audit, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this.audit = audit;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public ObjectNode query(String username, String tenantId, JsonNode body) {
        String callerTenant = authorize(username, tenantId);
        Filter filter = filter(body, callerTenant);
        return page(filter, filter.pageIndex(), filter.pageSize());
    }

    @Transactional(readOnly = true)
    public ObjectNode statistics(String username, String tenantId, String startDate, String endDate) {
        String callerTenant = authorize(username, tenantId);
        Filter filter = new Filter(callerTenant, null, null, null, date(startDate, "startDate"), date(endDate, "endDate"), 0,
                STATISTICS_PAGE_SIZE);
        ObjectNode page = page(filter, 0, STATISTICS_PAGE_SIZE);
        ObjectNode data = (ObjectNode) page.get("data");
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (JsonNode item : data.get("items")) {
            String action = item.path("action").isNull() ? "" : item.path("action").asText("");
            counts.merge(action, 1, Integer::sum);
        }
        ArrayNode statistics = objectMapper.createArrayNode();
        counts.forEach((action, count) -> statistics.addObject().put("action", action).put("count", count));
        ObjectNode payload = objectMapper.createObjectNode();
        payload.set("totalCount", data.get("totalCount"));
        payload.set("statistics", statistics);
        ObjectNode body = objectMapper.createObjectNode();
        body.put("success", true);
        body.set("data", payload);
        return body;
    }

    @Transactional(readOnly = true)
    public ObjectNode find(String username, String tenantId, String id) {
        String callerTenant = authorize(username, tenantId);
        if (uuid(id) == null) {
            return null;
        }
        String json = audit.findById(id, callerTenant);
        if (json == null || json.isBlank()) {
            return null;
        }
        ObjectNode body = objectMapper.createObjectNode();
        body.put("success", true);
        body.set("data", readObject(json));
        return body;
    }

    private ObjectNode page(Filter filter, int pageIndex, int pageSize) {
        long total = audit.count(
                filter.tenantId(), filter.userId(), filter.action(), filter.entityType(), filter.startDate(),
                filter.endDate());
        String json = audit.query(
                filter.tenantId(), filter.userId(), filter.action(), filter.entityType(), filter.startDate(),
                filter.endDate(), (long) pageIndex * pageSize, pageSize);
        ObjectNode data = objectMapper.createObjectNode();
        data.set("items", readArray(json));
        data.put("totalCount", total);
        data.put("pageIndex", pageIndex);
        data.put("pageSize", pageSize);
        ObjectNode body = objectMapper.createObjectNode();
        body.put("success", true);
        body.set("data", data);
        return body;
    }

    private Filter filter(JsonNode body, String callerTenant) {
        JsonNode node = body == null || body.isNull() ? objectMapper.createObjectNode() : body;
        if (!node.isObject()) {
            throw new AuditFailures.BadRequest("请求体必须是 JSON 对象");
        }
        int pageIndex = number(node, "pageIndex", 0);
        int pageSize = number(node, "pageSize", DEFAULT_PAGE_SIZE);
        if (pageIndex < 0 || pageSize < 0) {
            throw new AuditFailures.BadRequest("分页不能小于 0");
        }
        return new Filter(
                callerTenant,
                text(node.get("userId")),
                text(node.get("action")),
                text(node.get("entityType")),
                date(text(node.get("startDate")), "startDate"),
                date(text(node.get("endDate")), "endDate"),
                pageIndex,
                pageSize);
    }

    private JsonNode readObject(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!(node instanceof ObjectNode)) {
                throw new IllegalStateException("audit row is not an object");
            }
            return node;
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("audit row is not json", ex);
        }
    }

    private JsonNode readArray(String json) {
        if (json == null || json.isBlank()) {
            return objectMapper.createArrayNode();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!node.isArray()) {
                throw new IllegalStateException("audit page is not an array");
            }
            return node;
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("audit page is not json", ex);
        }
    }

    private String authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new AuditFailures.AccessDenied();
        }
        String parsed = uuid(tenantId);
        if (parsed == null) {
            throw new AuditFailures.AccessDenied();
        }
        return parsed;
    }

    private static String uuid(String value) {
        if (value == null) {
            return null;
        }
        try {
            String parsed = UUID.fromString(value).toString();
            return parsed.equalsIgnoreCase(value) ? parsed : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String value = node.asText();
        return value.isEmpty() ? null : value;
    }

    private static int number(JsonNode node, String name, int defaultValue) {
        JsonNode value = node.get(name);
        if (value == null || value.isNull() || value.isMissingNode()) {
            return defaultValue;
        }
        if (!value.isIntegralNumber()) {
            throw new AuditFailures.BadRequest(name + " 不是有效数字");
        }
        return value.intValue();
    }

    static LocalDateTime date(String raw, String name) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String text = raw.trim();
        try {
            return LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (DateTimeParseException ignored) {
            // 继续尝试日期或带偏移的形式。
        }
        try {
            return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE).atStartOfDay();
        } catch (DateTimeParseException ignored) {
            // 继续尝试带偏移的形式。
        }
        try {
            return OffsetDateTime.parse(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            throw new AuditFailures.BadRequest(name + " 不是有效日期");
        }
    }

    private record Filter(
            String tenantId,
            String userId,
            String action,
            String entityType,
            LocalDateTime startDate,
            LocalDateTime endDate,
            int pageIndex,
            int pageSize) {
    }
}
