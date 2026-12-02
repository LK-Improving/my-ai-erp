package com.ainativeerp.service.aialert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.controller.aialert.AiAlertPaths;
import com.ainativeerp.exception.AiAlertFailures;
import com.ainativeerp.mapper.aialert.AiAlertMapper;
import com.ainativeerp.model.aialert.AlertRuleRow;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AiAlertServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String RULE_ID = "22222222-2222-2222-2222-222222222222";
    private static final String ALERT_ID = "33333333-3333-3333-3333-333333333333";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 7, 9, 0, 0);

    private FakeMapper mapper;
    private AiAlertService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        mapper = new FakeMapper();
        json = new ObjectMapper();
        service = new AiAlertService(mapper, SalesPilotAllowList.parse(USER + "@" + TENANT), json,
                Clock.fixed(Instant.parse("2026-07-09T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void pathsOnlyCoverTheFiveEndpoints() {
        assertThat(AiAlertPaths.matches("POST", "/api/AIAlert/check")).isTrue();
        assertThat(AiAlertPaths.matches("POST", "/api/AIAlert/check/" + RULE_ID)).isTrue();
        assertThat(AiAlertPaths.matches("POST", "/api/AIAlert/list")).isTrue();
        assertThat(AiAlertPaths.matches("POST", "/api/AIAlert/" + ALERT_ID + "/acknowledge")).isTrue();
        assertThat(AiAlertPaths.matches("POST", "/api/AIAlert/" + ALERT_ID + "/resolve")).isTrue();
        assertThat(AiAlertPaths.matches("GET", "/api/AIAlert/list")).isFalse();
    }

    @Test
    void deniedCallerTouchesNothing() {
        assertThatThrownBy(() -> service.list("other", TENANT, json.createObjectNode()))
                .isInstanceOf(AiAlertFailures.AccessDenied.class);
        assertThat(mapper.countCalls).isZero();
    }

    @Test
    void inventoryRuleInsertsRecordsAndCountsTheTrigger() {
        mapper.rules = List.of(rule("inventory"));
        mapper.lowStock = List.of(
                "{\"productId\":\"44444444-4444-4444-4444-444444444444\",\"productName\":\"螺栓\","
                        + "\"currentStock\":3,\"safetyStock\":10}");
        ArrayNode results = service.checkAll(USER, TENANT, null);
        JsonNode first = results.get(0);
        assertThat(first.get("isTriggered").asBoolean()).isTrue();
        assertThat(first.get("message").asText()).isEqualTo("发现 1 个产品库存低于安全库存");
        assertThat(first.get("alerts").get(0).get("data").get("shortage").asInt()).isEqualTo(7);
        assertThat(mapper.inserted).hasSize(1);
        assertThat(mapper.inserted.get(0).tenantId).isEqualTo(TENANT);
        assertThat(mapper.inserted.get(0).title).isEqualTo("库存预警: 螺栓");
        assertThat(mapper.checkedIncrements).containsExactly(1);
        assertThat(mapper.checkedAt).containsExactly(NOW);
    }

    @Test
    void healthyInventoryDoesNotTrigger() {
        mapper.rules = List.of(rule("inventory"));
        ArrayNode results = service.checkAll(USER, TENANT, null);
        assertThat(results.get(0).get("isTriggered").asBoolean()).isFalse();
        assertThat(results.get(0).get("message").asText()).isEqualTo("库存正常");
        assertThat(mapper.inserted).isEmpty();
        assertThat(mapper.checkedIncrements).containsExactly(0);
    }

    @Test
    void salesRuleUsesTheSevenDayCutoff() {
        mapper.rule = rule("sales");
        mapper.stale = 3L;
        ObjectNode result = service.checkOne(USER, TENANT, RULE_ID);
        assertThat(result.get("message").asText()).isEqualTo("发现 3 个草稿订单超过7天未处理");
        assertThat(mapper.staleCutoff).isEqualTo(LocalDateTime.of(2026, 7, 2, 0, 0));
        assertThat(mapper.inserted.get(0).title).isEqualTo("销售订单预警");
        assertThat(mapper.inserted.get(0).alertData()).isNull();
    }

    @Test
    void unknownRuleTypeReportsTheMessageWithoutInserting() {
        mapper.rule = rule("finance");
        ObjectNode result = service.checkOne(USER, TENANT, RULE_ID);
        assertThat(result.get("message").asText()).isEqualTo("未知的预警类型");
        assertThat(mapper.inserted).isEmpty();
    }

    @Test
    void listKeepsTheZeroBasedPage() {
        mapper.total = 1L;
        mapper.listRows = List.of("{\"id\":\"" + ALERT_ID + "\",\"status\":\"New\"}");
        ObjectNode body = json.createObjectNode().put("alertType", "sales").put("pageIndex", 2);
        ObjectNode result = service.list(USER, TENANT, body);
        assertThat(result.get("totalCount").asLong()).isEqualTo(1);
        assertThat(result.get("pageIndex").asInt()).isEqualTo(2);
        assertThat(result.get("items")).hasSize(1);
        assertThat(mapper.listOffset).isEqualTo(40L);
    }

    @Test
    void acknowledgeAndResolveFailWhenTheRowIsMissing() {
        mapper.updated = 0;
        assertThatThrownBy(() -> service.acknowledge(USER, TENANT, ALERT_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("预警记录不存在: " + ALERT_ID);
        assertThatThrownBy(() -> service.resolve(USER, TENANT, ALERT_ID, "已处理"))
                .isInstanceOf(IllegalStateException.class);
    }

    private static AlertRuleRow rule(String type) {
        AlertRuleRow rule = new AlertRuleRow();
        rule.setId(UUID.fromString(RULE_ID));
        rule.setTenantId(TENANT);
        rule.setRuleName("库存规则");
        rule.setRuleType(type);
        rule.setAlertLevel("High");
        return rule;
    }

    record Inserted(
            String ruleId, String ruleName, String alertType, String level, String title, String content,
            String alertData, String tenantId) {
    }

    private static final class FakeMapper implements AiAlertMapper {

        private List<AlertRuleRow> rules = List.of();
        private AlertRuleRow rule;
        private List<String> lowStock = List.of();
        private long stale;
        private long overdue;
        private LocalDateTime staleCutoff;
        private long total;
        private List<String> listRows = List.of();
        private long listOffset;
        private int updated = 1;
        private final List<Inserted> inserted = new ArrayList<>();
        private final List<Integer> checkedIncrements = new ArrayList<>();
        private final List<LocalDateTime> checkedAt = new ArrayList<>();
        private int countCalls;

        @Override
        public List<AlertRuleRow> enabledRules(String tenantId) {
            return rules;
        }

        @Override
        public AlertRuleRow rule(String id) {
            return rule;
        }

        @Override
        public int markChecked(String id, LocalDateTime now, int increment) {
            checkedAt.add(now);
            checkedIncrements.add(increment);
            return 1;
        }

        @Override
        public List<String> lowStock() {
            return lowStock;
        }

        @Override
        public long staleDraftSalesOrders(LocalDateTime cutoff) {
            this.staleCutoff = cutoff;
            return stale;
        }

        @Override
        public long overduePurchaseOrders(LocalDateTime cutoff) {
            return overdue;
        }

        @Override
        public int insertRecord(
                String id, String ruleId, String ruleName, String alertType, String level, String title,
                String content, String alertData, String tenantId, LocalDateTime createdAt) {
            inserted.add(new Inserted(ruleId, ruleName, alertType, level, title, content, alertData, tenantId));
            return 1;
        }

        @Override
        public List<String> selectRecords(
                String tenantId, String alertType, String alertLevel, String status, long offset, int limit) {
            this.listOffset = offset;
            return listRows;
        }

        @Override
        public long countRecords(String tenantId, String alertType, String alertLevel, String status) {
            countCalls++;
            return total;
        }

        @Override
        public int acknowledge(String id, String userId, LocalDateTime now) {
            return updated;
        }

        @Override
        public int resolve(String id, String userId, String notes, LocalDateTime now) {
            return updated;
        }
    }
}
