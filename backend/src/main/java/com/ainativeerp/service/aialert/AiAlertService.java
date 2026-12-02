package com.ainativeerp.service.aialert;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.exception.AiAlertFailures;
import com.ainativeerp.mapper.aialert.AiAlertMapper;
import com.ainativeerp.model.aialert.AlertRuleRow;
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
class AiAlertConfiguration {

    @Bean
    AiAlertService aiAlertService(AiAlertMapper alerts, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        return new AiAlertService(alerts, allowList, objectMapper, Clock.systemUTC());
    }
}

/**
 * AI 预警检查、列表、确认和解决。规则类型按 .NET：inventory、sales、purchase。
 * 低库存按 在库减预留 计算；.NET 源码用的是实体上的 QuantityAvailable，语义相同。
 */
public class AiAlertService {

    private final AiAlertMapper alerts;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AiAlertService(
            AiAlertMapper alerts, SalesPilotAllowList allowList, ObjectMapper objectMapper, Clock clock) {
        this.alerts = alerts;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public ArrayNode checkAll(String username, String tenantId, String queryTenantId) {
        authorize(username, tenantId);
        LocalDateTime now = utcNow();
        ArrayNode results = objectMapper.createArrayNode();
        for (AlertRuleRow rule : alerts.enabledRules(uuidOrNull(queryTenantId))) {
            ObjectNode result = checkRule(rule, now);
            alerts.markChecked(rule.getId().toString(), now, result.path("isTriggered").asBoolean() ? 1 : 0);
            results.add(result);
        }
        return results;
    }

    public ObjectNode checkOne(String username, String tenantId, String ruleId) {
        authorize(username, tenantId);
        AlertRuleRow rule = alerts.rule(uuid(ruleId));
        if (rule == null) {
            throw new IllegalStateException("预警规则不存在: " + ruleId);
        }
        return checkRule(rule, utcNow());
    }

    public ObjectNode list(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        String filterTenant = uuidOrNull(text(body, "tenantId"));
        String alertType = blankToNull(text(body, "alertType"));
        String alertLevel = blankToNull(text(body, "alertLevel"));
        String status = blankToNull(text(body, "status"));
        int pageIndex = integerOr(body, "pageIndex", 0);
        int pageSize = integerOr(body, "pageSize", 20);
        long offset = (long) pageIndex * pageSize;
        long total = alerts.countRecords(filterTenant, alertType, alertLevel, status);
        ArrayNode items = objectMapper.createArrayNode();
        for (String row : nullSafe(alerts.selectRecords(filterTenant, alertType, alertLevel, status, offset, pageSize))) {
            items.add(readNode(row));
        }
        ObjectNode result = objectMapper.createObjectNode();
        result.set("items", items);
        result.put("totalCount", total);
        result.put("pageIndex", pageIndex);
        result.put("pageSize", pageSize);
        return result;
    }

    @Transactional
    public void acknowledge(String username, String tenantId, String alertId) {
        authorize(username, tenantId);
        if (alerts.acknowledge(uuid(alertId), "system", utcNow()) == 0) {
            throw new IllegalStateException("预警记录不存在: " + alertId);
        }
    }

    @Transactional
    public void resolve(String username, String tenantId, String alertId, String notes) {
        authorize(username, tenantId);
        if (alerts.resolve(uuid(alertId), "system", notes, utcNow()) == 0) {
            throw new IllegalStateException("预警记录不存在: " + alertId);
        }
    }

    private ObjectNode checkRule(AlertRuleRow rule, LocalDateTime now) {
        ObjectNode result = objectMapper.createObjectNode();
        result.put("ruleId", rule.getId().toString());
        result.put("ruleName", rule.getRuleName());
        result.put("isTriggered", false);
        result.put("message", "");
        ArrayNode alertList = result.putArray("alerts");
        try {
            String type = rule.getRuleType() == null ? "" : rule.getRuleType().toLowerCase();
            switch (type) {
                case "inventory" -> checkInventory(rule, result, alertList, now);
                case "sales" -> checkSales(rule, result, alertList, now);
                case "purchase" -> checkPurchase(rule, result, alertList, now);
                default -> result.put("message", "未知的预警类型");
            }
        } catch (RuntimeException ex) {
            result.put("message", "检查失败: " + ex.getMessage());
        }
        return result;
    }

    private void checkInventory(AlertRuleRow rule, ObjectNode result, ArrayNode alertList, LocalDateTime now) {
        List<String> rows = nullSafe(alerts.lowStock());
        if (rows.isEmpty()) {
            result.put("message", "库存正常");
            return;
        }
        result.put("isTriggered", true);
        result.put("message", "发现 " + rows.size() + " 个产品库存低于安全库存");
        int limit = Math.min(10, rows.size());
        for (int i = 0; i < limit; i++) {
            JsonNode row = readNode(rows.get(i));
            String productName = row.path("productName").asText("");
            int current = row.path("currentStock").asInt(0);
            int safety = row.path("safetyStock").asInt(0);
            String title = "库存预警: " + productName;
            String content = "当前库存: " + current + ", 安全库存: " + safety + ", 缺口: " + (safety - current);
            ObjectNode data = objectMapper.createObjectNode();
            data.put("productId", row.path("productId").asText(""));
            data.put("currentStock", current);
            data.put("safetyStock", safety);
            data.put("shortage", safety - current);
            alertList.add(alertDetail(title, content, rule.getAlertLevel(), data));
            alerts.insertRecord(
                    UUID.randomUUID().toString(), rule.getId().toString(), rule.getRuleName(), rule.getRuleType(),
                    rule.getAlertLevel(), title, content, data.toString(), rule.getTenantId(), now);
        }
    }

    private void checkSales(AlertRuleRow rule, ObjectNode result, ArrayNode alertList, LocalDateTime now) {
        long stale = alerts.staleDraftSalesOrders(now.minusDays(7));
        if (stale == 0) {
            result.put("message", "销售订单正常");
            return;
        }
        result.put("isTriggered", true);
        result.put("message", "发现 " + stale + " 个草稿订单超过7天未处理");
        String content = "有 " + stale + " 个草稿订单超过7天未处理，请及时跟进";
        alertList.add(alertDetail("销售订单预警", content, rule.getAlertLevel(), null));
        alerts.insertRecord(
                UUID.randomUUID().toString(), rule.getId().toString(), rule.getRuleName(), rule.getRuleType(),
                rule.getAlertLevel(), "销售订单预警", content, null, rule.getTenantId(), now);
    }

    private void checkPurchase(AlertRuleRow rule, ObjectNode result, ArrayNode alertList, LocalDateTime now) {
        long overdue = alerts.overduePurchaseOrders(now.minusDays(30));
        if (overdue == 0) {
            result.put("message", "采购订单正常");
            return;
        }
        result.put("isTriggered", true);
        result.put("message", "发现 " + overdue + " 个采购订单逾期未交货");
        String content = "有 " + overdue + " 个采购订单超过30天未交货，请跟进供应商";
        alertList.add(alertDetail("采购订单预警", content, rule.getAlertLevel(), null));
        alerts.insertRecord(
                UUID.randomUUID().toString(), rule.getId().toString(), rule.getRuleName(), rule.getRuleType(),
                rule.getAlertLevel(), "采购订单预警", content, null, rule.getTenantId(), now);
    }

    private ObjectNode alertDetail(String title, String content, String level, ObjectNode data) {
        ObjectNode alert = objectMapper.createObjectNode();
        alert.put("title", title);
        alert.put("content", content);
        alert.put("level", level == null ? "Medium" : level);
        if (data == null) {
            alert.putNull("data");
        } else {
            alert.set("data", data);
        }
        return alert;
    }

    private JsonNode readNode(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            throw new IllegalStateException("预警行不是有效 JSON", ex);
        }
    }

    private static List<String> nullSafe(List<String> rows) {
        return rows == null ? List.of() : rows;
    }

    private static String text(JsonNode body, String field) {
        if (body == null || body.isNull()) {
            return null;
        }
        JsonNode node = body.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        return node.asText();
    }

    private static int integerOr(JsonNode body, String field, int defaultValue) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(node.asText());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String uuidOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim()).toString();
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String uuid(String raw) {
        try {
            return UUID.fromString(raw.trim()).toString();
        } catch (RuntimeException ex) {
            throw new IllegalStateException("标识不是有效 UUID: " + raw);
        }
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new AiAlertFailures.AccessDenied();
        }
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }
}
