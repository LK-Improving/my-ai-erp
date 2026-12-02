package com.ainativeerp.service.production;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.ainativeerp.exception.ProductionFailures;
import com.ainativeerp.mapper.production.ProductionMapper;
import com.ainativeerp.model.masterdata.vo.MasterDataPage;
import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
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
class ProductionConfiguration {

    @Bean
    ProductionService productionService(
            ProductionMapper production, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        return new ProductionService(production, allowList, objectMapper);
    }
}

public class ProductionService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final ProductionMapper production;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;

    public ProductionService(ProductionMapper production, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this.production = production;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
    }

    public static String documentNo(String prefix, LocalDateTime when, int suffix) {
        if (suffix < 1000 || suffix > 9998) {
            throw new IllegalArgumentException("suffix");
        }
        return prefix + DAY.format(when) + suffix;
    }

    @Transactional
    public MasterDataResponse<JsonNode> createBom(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        String name = text(body, "bomName");
        if (name == null || name.isBlank()) {
            throw new ProductionFailures.BadRequest("BOM名称不能为空");
        }
        String code = text(body, "bomCode");
        LocalDateTime createdAt = utcNow();
        if (code == null || code.isBlank()) {
            code = documentNo("BOM", LocalDateTime.now(), suffix());
        }
        String id = UUID.randomUUID().toString();
        List<BomItemDraft> items = drafts(body);
        production.insertBom(
                id,
                code,
                name,
                createdAt,
                dateOr(body, "effectiveDate", createdAt),
                parseTimestamp(text(body, "expiryDate"), "expiryDate"),
                flag(body, "isActive"),
                requiredUuid(body, "parentProductId"),
                text(body, "remark"),
                text(body, "version") == null ? "1.0" : text(body, "version"));
        insertBomItems(id, createdAt, items);
        return MasterDataResponse.ok(bomView(id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> updateBom(String username, String tenantId, String id, JsonNode body) {
        authorize(username, tenantId);
        String bomId = pathUuid(id);
        List<BomItemDraft> items = drafts(body);
        LocalDateTime updatedAt = utcNow();
        if (production.updateBom(
                bomId,
                text(body, "bomName"),
                text(body, "version"),
                parseTimestamp(text(body, "effectiveDate"), "effectiveDate"),
                parseTimestamp(text(body, "expiryDate"), "expiryDate"),
                flag(body, "isActive"),
                text(body, "remark"),
                updatedAt) != 1) {
            throw missing(bomId);
        }
        if (!items.isEmpty()) {
            production.retireBomItems(bomId, updatedAt);
            insertBomItems(bomId, updatedAt, items);
        }
        return MasterDataResponse.ok(bomView(bomId));
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> bom(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(bomView(pathUuid(id)));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createProductionOrder(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        LocalDateTime createdAt = utcNow();
        String id = UUID.randomUUID().toString();
        production.insertProductionOrder(
                id,
                optionalUuid(body, "bomId"),
                createdAt,
                parseTimestamp(text(body, "endDate"), "endDate"),
                documentNo("MO", LocalDateTime.now(), suffix()),
                money(body, "plannedQuantity"),
                requiredUuid(body, "productId"),
                text(body, "remark"),
                optionalUuid(body, "routingId"),
                optionalUuid(body, "salesOrderId"),
                dateOr(body, "startDate", createdAt),
                text(body, "workCenter"));
        return MasterDataResponse.ok(productionOrderView(id), "生产订单创建成功");
    }

    @Transactional
    public MasterDataResponse<JsonNode> releaseProductionOrder(String username, String tenantId, String id) {
        return moveProductionOrder(username, tenantId, id, 0, "只有草稿状态的生产订单才能下达", "已发布");
    }

    @Transactional
    public MasterDataResponse<JsonNode> completeProductionOrder(String username, String tenantId, String id) {
        return moveProductionOrder(username, tenantId, id, 2, "只有生产中的订单才能完成", "已完工");
    }

    @Transactional
    public MasterDataResponse<JsonNode> cancelProductionOrder(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String orderId = pathUuid(id);
        Integer status = production.productionOrderStatus(orderId);
        if (status == null) {
            throw missing(orderId);
        }
        if (status == 3 || status == 4) {
            throw new ProductionFailures.Conflict("已完成或已关闭的订单不能取消");
        }
        if (production.cancelProductionOrder(orderId, status, utcNow()) != 1) {
            throw new ProductionFailures.Conflict("已完成或已关闭的订单不能取消");
        }
        return MasterDataResponse.ok(productionOrderView(orderId), "已取消");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> productionOrder(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(productionOrderView(pathUuid(id)));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createWorkOrder(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        LocalDateTime createdAt = utcNow();
        String id = UUID.randomUUID().toString();
        production.insertWorkOrder(
                id,
                text(body, "assignedTo"),
                createdAt,
                parseTimestamp(text(body, "endDate"), "endDate"),
                text(body, "operationName"),
                money(body, "plannedQuantity"),
                requiredUuid(body, "productionOrderId"),
                text(body, "remark"),
                optionalUuid(body, "routingOperationId"),
                parseTimestamp(text(body, "startDate"), "startDate"),
                text(body, "workCenter"),
                documentNo("WO", LocalDateTime.now(), suffix()));
        return MasterDataResponse.ok(workOrderView(id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> startWorkOrder(String username, String tenantId, String id) {
        return moveWorkOrder(username, tenantId, id, 0, "只有待执行的工单才能开始", "已开工");
    }

    @Transactional
    public MasterDataResponse<JsonNode> reportWorkOrder(String username, String tenantId, String id, JsonNode body) {
        authorize(username, tenantId);
        String workOrderId = pathUuid(id);
        Integer status = production.workOrderStatus(workOrderId);
        if (status == null) {
            throw missing(workOrderId);
        }
        if (status != 1) {
            throw new ProductionFailures.Conflict("只有执行中的工单才能报工");
        }
        LocalDateTime now = utcNow();
        BigDecimal reportQuantity = money(body, "reportQuantity");
        BigDecimal qualifiedQuantity = money(body, "qualifiedQuantity");
        BigDecimal defectiveQuantity = money(body, "defectiveQuantity");
        if (production.applyWorkReport(workOrderId, reportQuantity, qualifiedQuantity, defectiveQuantity, now) != 1) {
            throw new ProductionFailures.Conflict("只有执行中的工单才能报工");
        }
        production.insertWorkReport(
                UUID.randomUUID().toString(),
                now,
                defectiveQuantity,
                qualifiedQuantity,
                text(body, "remark"),
                reportQuantity,
                now,
                text(body, "reportedBy"),
                workOrderId);
        return MasterDataResponse.ok(workOrderView(workOrderId));
    }

    @Transactional
    public MasterDataResponse<JsonNode> completeWorkOrder(String username, String tenantId, String id) {
        return moveWorkOrder(username, tenantId, id, 1, "只有执行中的工单才能完成", "已完工");
    }

    @Transactional
    public MasterDataResponse<JsonNode> cancelWorkOrder(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String workOrderId = pathUuid(id);
        Integer status = production.workOrderStatus(workOrderId);
        if (status == null) {
            throw missing(workOrderId);
        }
        if (status == 2) {
            throw new ProductionFailures.Conflict("已完成的工单不能取消");
        }
        if (production.cancelWorkOrder(workOrderId, status, utcNow()) != 1) {
            throw new ProductionFailures.Conflict("已完成的工单不能取消");
        }
        return MasterDataResponse.ok(workOrderView(workOrderId), "已取消");
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> workOrders(
            String username, String tenantId, String productionOrderId, String status, String assignedTo,
            String pageIndex, String pageSize) {
        authorize(username, tenantId);
        Window window = Window.of(pageIndex, pageSize);
        String orderId = blankToNullUuid(productionOrderId, "productionOrderId");
        Integer parsedStatus = parseInteger(status, "status");
        String assignee = blankToNull(assignedTo);
        long total = production.countWorkOrders(orderId, parsedStatus, assignee);
        return MasterDataPage.ok(
                readList(production.selectWorkOrders(orderId, parsedStatus, assignee, window.offset, window.pageSize)),
                total,
                window.pageIndex,
                window.pageSize);
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> workOrder(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(workOrderView(pathUuid(id)));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createMaterialIssue(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        LocalDateTime createdAt = utcNow();
        String id = UUID.randomUUID().toString();
        List<IssueItemDraft> items = issueDrafts(body);
        production.insertMaterialIssue(
                id,
                createdAt,
                dateOr(body, "issueDate", createdAt),
                documentNo("MI", LocalDateTime.now(), suffix()),
                text(body, "issuedBy"),
                requiredUuid(body, "productionOrderId"),
                text(body, "remark"));
        for (IssueItemDraft item : items) {
            production.insertMaterialIssueItem(
                    UUID.randomUUID().toString(),
                    item.batchNo,
                    createdAt,
                    item.issuedQuantity,
                    id,
                    item.productId,
                    item.remark,
                    item.requiredQuantity);
        }
        return MasterDataResponse.ok(materialIssueView(id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> completeMaterialIssue(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String issueId = pathUuid(id);
        Integer status = production.materialIssueStatus(issueId);
        if (status == null) {
            throw missing(issueId);
        }
        if (status != 0) {
            throw new ProductionFailures.Conflict("只有草稿状态的领料单才能完成");
        }
        if (production.completeMaterialIssue(issueId, utcNow()) != 1) {
            throw new ProductionFailures.Conflict("只有草稿状态的领料单才能完成");
        }
        return MasterDataResponse.ok(materialIssueView(issueId), "领料完成");
    }

    @Transactional
    public MasterDataResponse<JsonNode> cancelMaterialIssue(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String issueId = pathUuid(id);
        Integer status = production.materialIssueStatus(issueId);
        if (status == null) {
            throw missing(issueId);
        }
        if (status == 2) {
            throw new ProductionFailures.Conflict("已完成的领料单不能取消");
        }
        if (production.cancelMaterialIssue(issueId, status, utcNow()) != 1) {
            throw new ProductionFailures.Conflict("已完成的领料单不能取消");
        }
        return MasterDataResponse.ok(materialIssueView(issueId), "已取消");
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> materialIssues(
            String username, String tenantId, String productionOrderId, String status, String pageIndex, String pageSize) {
        authorize(username, tenantId);
        Window window = Window.of(pageIndex, pageSize);
        String orderId = blankToNullUuid(productionOrderId, "productionOrderId");
        Integer parsedStatus = parseInteger(status, "status");
        long total = production.countMaterialIssues(orderId, parsedStatus);
        return MasterDataPage.ok(
                readList(production.selectMaterialIssues(orderId, parsedStatus, window.offset, window.pageSize)),
                total,
                window.pageIndex,
                window.pageSize);
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> materialIssue(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(materialIssueView(pathUuid(id)));
    }

    private MasterDataResponse<JsonNode> moveProductionOrder(
            String username, String tenantId, String id, int expected, String conflict, String message) {
        authorize(username, tenantId);
        String orderId = pathUuid(id);
        Integer status = production.productionOrderStatus(orderId);
        if (status == null) {
            throw missing(orderId);
        }
        if (status != expected) {
            throw new ProductionFailures.Conflict(conflict);
        }
        LocalDateTime now = utcNow();
        int updated = expected == 0
                ? production.releaseProductionOrder(orderId, now)
                : production.completeProductionOrder(orderId, now);
        if (updated != 1) {
            throw new ProductionFailures.Conflict(conflict);
        }
        return MasterDataResponse.ok(productionOrderView(orderId), message);
    }

    private MasterDataResponse<JsonNode> moveWorkOrder(
            String username, String tenantId, String id, int expected, String conflict, String message) {
        authorize(username, tenantId);
        String workOrderId = pathUuid(id);
        Integer status = production.workOrderStatus(workOrderId);
        if (status == null) {
            throw missing(workOrderId);
        }
        if (status != expected) {
            throw new ProductionFailures.Conflict(conflict);
        }
        LocalDateTime now = utcNow();
        int updated = expected == 0
                ? production.startWorkOrder(workOrderId, now)
                : production.completeWorkOrder(workOrderId, now);
        if (updated != 1) {
            throw new ProductionFailures.Conflict(conflict);
        }
        return MasterDataResponse.ok(workOrderView(workOrderId), message);
    }

    private void insertBomItems(String bomId, LocalDateTime createdAt, List<BomItemDraft> items) {
        for (BomItemDraft item : items) {
            production.insertBomItem(
                    UUID.randomUUID().toString(),
                    bomId,
                    item.componentProductId,
                    createdAt,
                    item.quantity,
                    item.remark,
                    item.scrapRate,
                    item.sequence);
        }
    }

    private JsonNode bomView(String id) {
        ObjectNode node = object(production.findBom(id), id);
        node.set("items", readArray(production.findBomItems(id)));
        return node;
    }

    private JsonNode productionOrderView(String id) {
        ObjectNode node = object(production.findProductionOrder(id), id);
        node.set("items", readArray(production.findProductionOrderItems(id)));
        node.set("workOrders", readArray(production.findOrderWorkOrders(id)));
        return node;
    }

    private JsonNode workOrderView(String id) {
        ObjectNode node = object(production.findWorkOrder(id), id);
        node.set("reports", readArray(production.findWorkReports(id)));
        return node;
    }

    private JsonNode materialIssueView(String id) {
        ObjectNode node = object(production.findMaterialIssue(id), id);
        node.set("items", readArray(production.findMaterialIssueItems(id)));
        return node;
    }

    private List<BomItemDraft> drafts(JsonNode body) {
        JsonNode items = body == null ? null : body.get("items");
        if (items == null || items.isNull() || items.isEmpty()) {
            return List.of();
        }
        if (!items.isArray()) {
            throw new ProductionFailures.BadRequest("items 必须是数组");
        }
        List<BomItemDraft> drafts = new ArrayList<>();
        int index = 0;
        for (JsonNode item : items) {
            if (item == null || !item.isObject()) {
                throw new ProductionFailures.BadRequest("items 必须是对象");
            }
            drafts.add(new BomItemDraft(
                    requiredUuid(item, "componentProductId"),
                    money(item, "quantity"),
                    money(item, "scrapRate"),
                    sequence(item, index),
                    text(item, "remark")));
            index++;
        }
        return drafts;
    }

    private List<IssueItemDraft> issueDrafts(JsonNode body) {
        JsonNode items = body == null ? null : body.get("items");
        if (items == null || items.isNull() || items.isEmpty()) {
            return List.of();
        }
        if (!items.isArray()) {
            throw new ProductionFailures.BadRequest("items 必须是数组");
        }
        List<IssueItemDraft> drafts = new ArrayList<>();
        for (JsonNode item : items) {
            if (item == null || !item.isObject()) {
                throw new ProductionFailures.BadRequest("items 必须是对象");
            }
            drafts.add(new IssueItemDraft(
                    requiredUuid(item, "productId"),
                    money(item, "requiredQuantity"),
                    money(item, "issuedQuantity"),
                    text(item, "batchNo"),
                    text(item, "remark")));
        }
        return drafts;
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new ProductionFailures.AccessDenied();
        }
    }

    private static ProductionFailures.NotFound missing(String id) {
        return new ProductionFailures.NotFound("找不到记录：" + id);
    }

    private ObjectNode object(String json, String id) {
        if (json == null || json.isBlank()) {
            throw missing(id);
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!(node instanceof ObjectNode object)) {
                throw new IllegalStateException("production row is not an object");
            }
            return object;
        } catch (ProductionFailures.NotFound ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("production row is not json", ex);
        }
    }

    private ArrayNode readArray(String json) {
        if (json == null || json.isBlank()) {
            return objectMapper.createArrayNode();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node instanceof ArrayNode array) {
                return array;
            }
            return objectMapper.createArrayNode();
        } catch (Exception ex) {
            throw new IllegalStateException("production list is not json", ex);
        }
    }

    private List<JsonNode> readList(String json) {
        List<JsonNode> items = new ArrayList<>();
        readArray(json).forEach(items::add);
        return items;
    }

    private static int suffix() {
        return ThreadLocalRandom.current().nextInt(1000, 9999);
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static String requiredUuid(JsonNode body, String field) {
        String value = text(body, field);
        if (value == null || value.isBlank()) {
            throw new ProductionFailures.BadRequest(field + " 不能为空");
        }
        return uuid(value, field);
    }

    private static String optionalUuid(JsonNode body, String field) {
        String value = text(body, field);
        if (value == null || value.isBlank()) {
            return "";
        }
        return uuid(value, field);
    }

    private static String blankToNullUuid(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return uuid(raw, field);
    }

    private static String pathUuid(String raw) {
        return uuid(raw, "id");
    }

    private static String uuid(String raw, String field) {
        try {
            return UUID.fromString(raw.trim()).toString();
        } catch (RuntimeException ex) {
            throw new ProductionFailures.BadRequest(field + " 不是有效标识");
        }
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

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static boolean flag(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return false;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        throw new ProductionFailures.BadRequest(field + " 不是有效布尔值");
    }

    private static BigDecimal money(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return new BigDecimal("0.00");
        }
        try {
            return new BigDecimal(node.asText()).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            throw new ProductionFailures.BadRequest(field + " 不是有效数量");
        }
    }

    private static int sequence(JsonNode item, int index) {
        JsonNode node = item.get("sequence");
        if (node == null || node.isNull()) {
            return (index + 1) * 10;
        }
        try {
            int value = Integer.parseInt(node.asText());
            return value > 0 ? value : (index + 1) * 10;
        } catch (NumberFormatException ex) {
            throw new ProductionFailures.BadRequest("sequence 不是有效序号");
        }
    }

    private static LocalDateTime dateOr(JsonNode body, String field, LocalDateTime fallback) {
        LocalDateTime parsed = parseTimestamp(text(body, field), field);
        return parsed == null ? fallback : parsed;
    }

    private static LocalDateTime parseTimestamp(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException ignored) {
            // 继续尝试带时区或纯日期。
        }
        try {
            return OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // 继续尝试纯日期。
        }
        try {
            return LocalDate.parse(value).atStartOfDay();
        } catch (DateTimeParseException ex) {
            throw new ProductionFailures.BadRequest(name + " 不是有效日期");
        }
    }

    private static Integer parseInteger(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(raw.trim());
        } catch (NumberFormatException ex) {
            throw new ProductionFailures.BadRequest(name + " 不是有效数字");
        }
    }

    private record BomItemDraft(
            String componentProductId, BigDecimal quantity, BigDecimal scrapRate, int sequence, String remark) {
    }

    private record IssueItemDraft(
            String productId, BigDecimal requiredQuantity, BigDecimal issuedQuantity, String batchNo, String remark) {
    }

    private record Window(int pageIndex, int pageSize, long offset) {

        static Window of(String pageIndexRaw, String pageSizeRaw) {
            int index = positive(pageIndexRaw, 1, "pageIndex");
            int size = positive(pageSizeRaw, 20, "pageSize");
            return new Window(index, size, (long) (index - 1) * size);
        }

        private static int positive(String raw, int defaultValue, String name) {
            if (raw == null || raw.isBlank()) {
                return defaultValue;
            }
            final long parsed;
            try {
                parsed = Long.parseLong(raw.trim());
            } catch (NumberFormatException ex) {
                throw new ProductionFailures.BadRequest(name + " 必须大于 0");
            }
            if (parsed < 1 || parsed > Integer.MAX_VALUE) {
                throw new ProductionFailures.BadRequest(name + " 必须大于 0");
            }
            return (int) parsed;
        }
    }
}
