package com.ainativeerp.service.inventory;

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

import com.ainativeerp.exception.InventoryFailures;
import com.ainativeerp.mapper.inventory.InventoryMapper;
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
class InventoryConfiguration {

    @Bean
    InventoryService inventoryService(InventoryMapper inventory, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        return new InventoryService(inventory, allowList, objectMapper);
    }
}

public class InventoryService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final int TRANSFER = 2;
    private static final int ADJUSTMENT = 3;

    private final InventoryMapper inventory;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;

    public InventoryService(InventoryMapper inventory, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this.inventory = inventory;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
    }

    public static String warehouseCode(LocalDateTime when, int suffix) {
        if (suffix < 100 || suffix > 998) {
            throw new IllegalArgumentException("suffix");
        }
        return "WH" + DAY.format(when) + suffix;
    }

    public static String transactionNo(LocalDateTime when, int suffix) {
        if (suffix < 1000 || suffix > 9998) {
            throw new IllegalArgumentException("suffix");
        }
        return "TXN" + CLOCK.format(when) + suffix;
    }

    public static String documentNo(String prefix, LocalDateTime when, int suffix) {
        if (suffix < 1000 || suffix > 9998) {
            throw new IllegalArgumentException("suffix");
        }
        return prefix + DAY.format(when) + suffix;
    }

    @Transactional
    public MasterDataResponse<JsonNode> createWarehouse(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        String name = text(body, "warehouseName");
        if (name == null) {
            throw new InventoryFailures.BadRequest("仓库名称不能为空");
        }
        String code = text(body, "warehouseCode");
        if (code == null) {
            code = warehouseCode(LocalDateTime.now(), ThreadLocalRandom.current().nextInt(100, 999));
        }
        String id = UUID.randomUUID().toString();
        inventory.insertWarehouse(
                id, text(body, "address"), utcNow(), flag(body, "isActive"), text(body, "manager"),
                text(body, "phone"), integerOrZero(body, "type"), code, name);
        return MasterDataResponse.ok(object(inventory.findWarehouse(id), id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> updateWarehouse(String username, String tenantId, String id, JsonNode body) {
        authorize(username, tenantId);
        String warehouseId = pathUuid(id);
        if (inventory.updateWarehouse(
                warehouseId,
                text(body, "warehouseName"),
                text(body, "address"),
                text(body, "manager"),
                text(body, "phone"),
                integerOrZero(body, "type"),
                flag(body, "isActive"),
                utcNow()) != 1) {
            throw missing(warehouseId);
        }
        return MasterDataResponse.ok(object(inventory.findWarehouse(warehouseId), warehouseId));
    }

    @Transactional
    public MasterDataResponse<JsonNode> deleteWarehouse(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String warehouseId = pathUuid(id);
        if (inventory.deleteWarehouse(warehouseId, utcNow()) != 1) {
            throw missing(warehouseId);
        }
        return MasterDataResponse.ok(null, "删除成功");
    }

    @Transactional
    public MasterDataResponse<JsonNode> createTransaction(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        LocalDateTime createdAt = utcNow();
        String id = UUID.randomUUID().toString();
        String operator = text(body, "operator");
        inventory.insertTransaction(
                id,
                createdAt,
                operator == null ? "System" : operator,
                requiredUuid(body, "productId", "productId 不能为空"),
                money(body, "quantity"),
                text(body, "referenceNo"),
                text(body, "referenceType"),
                text(body, "remark"),
                dateOr(body, "transactionDate", createdAt),
                transactionNo(LocalDateTime.now(), suffix()),
                integerOrZero(body, "type"),
                money(body, "unitCost"),
                optionalUuid(body, "warehouseId"));
        return MasterDataResponse.ok(object(inventory.findTransaction(id), id));
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> transaction(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(object(inventory.findTransaction(pathUuid(id)), pathUuid(id)));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createMovement(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        String fromId = requiredUuid(body, "fromWarehouseId", "fromWarehouseId 不能为空");
        String toId = requiredUuid(body, "toWarehouseId", "toWarehouseId 不能为空");
        if (fromId.equals(toId)) {
            throw new InventoryFailures.BadRequest("源仓库和目标仓库不能相同");
        }
        List<MovementItemDraft> items = movementItems(body);
        LocalDateTime createdAt = utcNow();
        String id = UUID.randomUUID().toString();
        String operator = text(body, "operator");
        inventory.insertMovement(
                id,
                createdAt,
                fromId,
                dateOr(body, "movementDate", createdAt),
                documentNo("MV", LocalDateTime.now(), suffix()),
                operator == null ? "System" : operator,
                text(body, "remark"),
                toId);
        for (MovementItemDraft item : items) {
            inventory.insertMovementItem(UUID.randomUUID().toString(), createdAt, id, item.productId, item.quantity);
        }
        return MasterDataResponse.ok(movementView(id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> shipMovement(String username, String tenantId, String id) {
        return moveMovement(username, tenantId, id, 0, "只有草稿状态的调拨单才能发货", "已发货");
    }

    @Transactional
    public MasterDataResponse<JsonNode> completeMovement(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String movementId = pathUuid(id);
        Integer status = inventory.movementStatus(movementId);
        if (status == null) {
            throw missing(movementId);
        }
        if (status != 1) {
            throw new InventoryFailures.Conflict("只有运输中的调拨单才能完成");
        }
        ObjectNode header = object(inventory.findMovement(movementId), movementId);
        ArrayNode items = readArray(inventory.findMovementItems(movementId));
        if (items.isEmpty()) {
            throw new InventoryFailures.Conflict("调拨单没有明细，无法完成");
        }
        // 已有调拨明细允许小数，完成前必须先检查所有出入库变动。
        for (JsonNode item : items) {
            BigDecimal quantity = new BigDecimal(item.get("quantity").asText());
            stockDelta(quantity);
            stockDelta(quantity.negate());
        }
        LocalDateTime now = utcNow();
        String fromId = header.get("fromWarehouseId").asText();
        String toId = header.get("toWarehouseId").asText();
        String operator = text(header, "operator");
        String movementNo = text(header, "movementNo");
        for (JsonNode item : items) {
            BigDecimal quantity = new BigDecimal(item.get("quantity").asText());
            String productId = item.get("productId").asText();
            applyStock(productId, fromId, quantity.negate(), TRANSFER, "InventoryMovement", movementNo, operator,
                    "调拨出库 → " + toId, now);
            applyStock(productId, toId, quantity, TRANSFER, "InventoryMovement", movementNo, operator,
                    "调拨入库 ← " + fromId, now);
        }
        if (inventory.completeMovement(movementId, now) != 1) {
            throw new InventoryFailures.Conflict("只有运输中的调拨单才能完成");
        }
        return MasterDataResponse.ok(movementView(movementId), "调拨完成");
    }

    @Transactional
    public MasterDataResponse<JsonNode> cancelMovement(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String movementId = pathUuid(id);
        Integer status = inventory.movementStatus(movementId);
        if (status == null) {
            throw missing(movementId);
        }
        if (status == 2) {
            throw new InventoryFailures.Conflict("已完成的调拨单不能取消");
        }
        if (inventory.cancelMovement(movementId, status, utcNow()) != 1) {
            throw new InventoryFailures.Conflict("已完成的调拨单不能取消");
        }
        return MasterDataResponse.ok(movementView(movementId), "已取消");
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> movements(
            String username, String tenantId, String fromWarehouseId, String toWarehouseId, String status,
            String pageIndex, String pageSize) {
        authorize(username, tenantId);
        Window window = Window.of(pageIndex, pageSize);
        String fromId = blankToNullUuid(fromWarehouseId, "fromWarehouseId");
        String toId = blankToNullUuid(toWarehouseId, "toWarehouseId");
        Integer parsedStatus = parseInteger(status, "status");
        long total = inventory.countMovements(fromId, toId, parsedStatus);
        return MasterDataPage.ok(
                readList(inventory.selectMovements(fromId, toId, parsedStatus, window.offset, window.pageSize)),
                total, window.pageIndex, window.pageSize);
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> movement(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(movementView(pathUuid(id)));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createCount(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        List<CountItemDraft> items = countItems(body);
        LocalDateTime createdAt = utcNow();
        String id = UUID.randomUUID().toString();
        String operator = text(body, "operator");
        inventory.insertCount(
                id,
                dateOr(body, "countDate", createdAt),
                documentNo("CNT", LocalDateTime.now(), suffix()),
                createdAt,
                operator == null ? "System" : operator,
                text(body, "remark"),
                optionalUuid(body, "warehouseId"));
        for (CountItemDraft item : items) {
            inventory.insertCountItem(
                    UUID.randomUUID().toString(), item.actualQuantity, item.bookQuantity, id, createdAt,
                    item.actualQuantity.subtract(item.bookQuantity), item.productId, item.remark);
        }
        return MasterDataResponse.ok(countView(id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> startCount(String username, String tenantId, String id) {
        return moveCount(username, tenantId, id, 0, "只有草稿状态的盘点单才能开始", "盘点已开始");
    }

    @Transactional
    public MasterDataResponse<JsonNode> completeCount(String username, String tenantId, String id) {
        return moveCount(username, tenantId, id, 1, "只有盘点中的盘点单才能完成", "盘点完成");
    }

    @Transactional
    public MasterDataResponse<JsonNode> approveCount(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String countId = pathUuid(id);
        Integer status = inventory.countStatus(countId);
        if (status == null) {
            throw missing(countId);
        }
        if (status != 2) {
            throw new InventoryFailures.Conflict("只有已完成的盘点单才能审批");
        }
        ObjectNode header = object(inventory.findCount(countId), countId);
        JsonNode warehouse = header.get("warehouseId");
        if (warehouse == null || warehouse.isNull() || warehouse.asText().isBlank()) {
            throw new InventoryFailures.Conflict("盘点单未指定仓库，无法调整库存");
        }
        ArrayNode items = readArray(inventory.findCountItems(countId));
        // 盘点单保留小数，只校验实际用于更新整数余额的差异。
        for (JsonNode item : items) {
            stockDelta(new BigDecimal(item.get("difference").asText()));
        }
        LocalDateTime now = utcNow();
        String warehouseId = warehouse.asText();
        String operator = text(header, "operator");
        String countNo = text(header, "countNo");
        for (JsonNode item : items) {
            BigDecimal difference = new BigDecimal(item.get("difference").asText());
            if (difference.compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            applyStock(
                    item.get("productId").asText(),
                    warehouseId,
                    difference,
                    ADJUSTMENT,
                    "InventoryCount",
                    countNo,
                    operator,
                    "盘点调整 账面=" + item.get("bookQuantity").asText() + " 实盘=" + item.get("actualQuantity").asText(),
                    now);
        }
        if (inventory.approveCount(countId, now) != 1) {
            throw new InventoryFailures.Conflict("只有已完成的盘点单才能审批");
        }
        return MasterDataResponse.ok(countView(countId), "盘点已审批");
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> counts(
            String username, String tenantId, String warehouseId, String status, String pageIndex, String pageSize) {
        authorize(username, tenantId);
        Window window = Window.of(pageIndex, pageSize);
        String parsedWarehouse = blankToNullUuid(warehouseId, "warehouseId");
        Integer parsedStatus = parseInteger(status, "status");
        long total = inventory.countCounts(parsedWarehouse, parsedStatus);
        return MasterDataPage.ok(
                readList(inventory.selectCounts(parsedWarehouse, parsedStatus, window.offset, window.pageSize)),
                total, window.pageIndex, window.pageSize);
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> count(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(countView(pathUuid(id)));
    }

    private void applyStock(
            String productId, String warehouseId, BigDecimal quantityDelta, int type, String referenceType,
            String referenceNo, String operator, String remark, LocalDateTime when) {
        if (quantityDelta.compareTo(BigDecimal.ZERO) == 0) {
            return;
        }
        int delta = stockDelta(quantityDelta);
        String balanceJson = inventory.findBalance(productId, warehouseId);
        if (balanceJson == null || balanceJson.isBlank()) {
            if (delta < 0) {
                throw new InventoryFailures.Conflict(
                        "仓库 " + warehouseId + " 产品 " + productId + " 无库存余额，无法出库 " + Math.abs((long) delta));
            }
            inventory.insertBalance(UUID.randomUUID().toString(), when, when, productId, delta, warehouseId);
        } else {
            ObjectNode balance = object(balanceJson, warehouseId);
            int onHand = balance.get("quantityOnHand").asInt();
            long updated = (long) onHand + delta;
            if (updated > Integer.MAX_VALUE) {
                throw new InventoryFailures.Conflict("库存余额超出整数范围：当前 " + onHand + "，变动 " + delta);
            }
            if (updated < 0) {
                throw new InventoryFailures.Conflict(
                        "仓库 " + warehouseId + " 产品 " + productId + " 库存不足：当前 " + onHand + "，变动 " + delta);
            }
            if (inventory.addOnHand(balance.get("id").asText(), delta, onHand, when) != 1) {
                throw new InventoryFailures.Conflict(
                        "仓库 " + warehouseId + " 产品 " + productId + " 库存不足：当前 " + onHand + "，变动 " + delta);
            }
        }
        String txnOperator = operator == null || operator.isBlank() ? "System" : operator;
        inventory.insertTransaction(
                UUID.randomUUID().toString(),
                when,
                txnOperator,
                productId,
                quantityDelta.setScale(2, RoundingMode.HALF_UP),
                referenceNo,
                referenceType,
                remark,
                when,
                transactionNo(when, suffix()),
                type,
                new BigDecimal("0.00"),
                warehouseId);
    }

    private static int stockDelta(BigDecimal quantity) {
        try {
            return quantity.intValueExact();
        } catch (ArithmeticException ex) {
            throw new InventoryFailures.Conflict("库存变动数量必须是整数且在整数范围内：" + quantity.toPlainString());
        }
    }

    private MasterDataResponse<JsonNode> moveMovement(
            String username, String tenantId, String id, int expected, String conflict, String message) {
        authorize(username, tenantId);
        String movementId = pathUuid(id);
        Integer status = inventory.movementStatus(movementId);
        if (status == null) {
            throw missing(movementId);
        }
        if (status != expected) {
            throw new InventoryFailures.Conflict(conflict);
        }
        if (inventory.shipMovement(movementId, utcNow()) != 1) {
            throw new InventoryFailures.Conflict(conflict);
        }
        return MasterDataResponse.ok(movementView(movementId), message);
    }

    private MasterDataResponse<JsonNode> moveCount(
            String username, String tenantId, String id, int expected, String conflict, String message) {
        authorize(username, tenantId);
        String countId = pathUuid(id);
        Integer status = inventory.countStatus(countId);
        if (status == null) {
            throw missing(countId);
        }
        if (status != expected) {
            throw new InventoryFailures.Conflict(conflict);
        }
        LocalDateTime now = utcNow();
        int updated = expected == 0 ? inventory.startCount(countId, now) : inventory.completeCount(countId, now);
        if (updated != 1) {
            throw new InventoryFailures.Conflict(conflict);
        }
        return MasterDataResponse.ok(countView(countId), message);
    }

    private JsonNode movementView(String id) {
        ObjectNode node = object(inventory.findMovement(id), id);
        node.set("items", readArray(inventory.findMovementItems(id)));
        return node;
    }

    private JsonNode countView(String id) {
        ObjectNode node = object(inventory.findCount(id), id);
        node.set("items", readArray(inventory.findCountItems(id)));
        return node;
    }

    private List<MovementItemDraft> movementItems(JsonNode body) {
        JsonNode items = body == null ? null : body.get("items");
        if (items == null || items.isNull() || !items.isArray() || items.isEmpty()) {
            throw new InventoryFailures.BadRequest("调拨单必须包含至少一个明细项");
        }
        List<MovementItemDraft> drafts = new ArrayList<>();
        for (JsonNode item : items) {
            if (item == null || !item.isObject()) {
                throw new InventoryFailures.BadRequest("items 必须是对象");
            }
            drafts.add(new MovementItemDraft(
                    requiredUuid(item, "productId", "productId 不能为空"), money(item, "quantity")));
        }
        return drafts;
    }

    private List<CountItemDraft> countItems(JsonNode body) {
        JsonNode items = body == null ? null : body.get("items");
        if (items == null || items.isNull() || items.isEmpty()) {
            return List.of();
        }
        if (!items.isArray()) {
            throw new InventoryFailures.BadRequest("items 必须是数组");
        }
        List<CountItemDraft> drafts = new ArrayList<>();
        for (JsonNode item : items) {
            if (item == null || !item.isObject()) {
                throw new InventoryFailures.BadRequest("items 必须是对象");
            }
            drafts.add(new CountItemDraft(
                    requiredUuid(item, "productId", "productId 不能为空"),
                    money(item, "bookQuantity"),
                    money(item, "actualQuantity"),
                    text(item, "remark")));
        }
        return drafts;
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new InventoryFailures.AccessDenied();
        }
    }

    private static InventoryFailures.NotFound missing(String id) {
        return new InventoryFailures.NotFound("找不到记录：" + id);
    }

    private ObjectNode object(String json, String id) {
        if (json == null || json.isBlank()) {
            throw missing(id);
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!(node instanceof ObjectNode object)) {
                throw new IllegalStateException("inventory row is not an object");
            }
            return object;
        } catch (InventoryFailures.NotFound ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("inventory row is not json", ex);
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
            throw new IllegalStateException("inventory list is not json", ex);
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

    private static String requiredUuid(JsonNode body, String field, String emptyMessage) {
        String value = text(body, field);
        if (value == null || value.isBlank()) {
            throw new InventoryFailures.BadRequest(emptyMessage);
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
            throw new InventoryFailures.BadRequest(field + " 不是有效标识");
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

    private static boolean flag(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return false;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        throw new InventoryFailures.BadRequest(field + " 不是有效布尔值");
    }

    private static BigDecimal money(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return new BigDecimal("0.00");
        }
        try {
            return new BigDecimal(node.asText()).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            throw new InventoryFailures.BadRequest(field + " 不是有效数量");
        }
    }

    private static int integerOrZero(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return 0;
        }
        try {
            return Integer.parseInt(node.asText());
        } catch (NumberFormatException ex) {
            throw new InventoryFailures.BadRequest(field + " 不是有效数字");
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
            throw new InventoryFailures.BadRequest(name + " 不是有效日期");
        }
    }

    private static Integer parseInteger(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(raw.trim());
        } catch (NumberFormatException ex) {
            throw new InventoryFailures.BadRequest(name + " 不是有效数字");
        }
    }

    private record MovementItemDraft(String productId, BigDecimal quantity) {
    }

    private record CountItemDraft(
            String productId, BigDecimal bookQuantity, BigDecimal actualQuantity, String remark) {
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
                throw new InventoryFailures.BadRequest(name + " 必须大于 0");
            }
            if (parsed < 1 || parsed > Integer.MAX_VALUE) {
                throw new InventoryFailures.BadRequest(name + " 必须大于 0");
            }
            return (int) parsed;
        }
    }
}
