package com.ainativeerp.service.purchase;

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

import com.ainativeerp.exception.PurchaseFailures;
import com.ainativeerp.mapper.inventory.InventoryMapper;
import com.ainativeerp.mapper.purchase.PurchaseMapper;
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
class PurchaseConfiguration {

    @Bean
    PurchaseService purchaseService(
            PurchaseMapper purchase, InventoryMapper inventory, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        return new PurchaseService(purchase, inventory, allowList, objectMapper);
    }
}

public class PurchaseService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final LocalDateTime MIN_TIMESTAMP = LocalDateTime.of(1, 1, 1, 0, 0);

    private final PurchaseMapper purchase;
    private final InventoryMapper inventory;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;

    public PurchaseService(PurchaseMapper purchase, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this(purchase, null, allowList, objectMapper);
    }

    public PurchaseService(
            PurchaseMapper purchase, InventoryMapper inventory, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this.purchase = purchase;
        this.inventory = inventory;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
    }

    public static String documentNo(String prefix, LocalDateTime when, int suffix) {
        if (suffix < 1000 || suffix > 9998) {
            throw new IllegalArgumentException("suffix");
        }
        return prefix + DAY.format(when) + suffix;
    }

    /** .NET Random.Next(1000, 9999)，上界不含 9999，与 documentNo 的 1000–9998 一致。 */
    public static String supplierCode(LocalDateTime when, int suffix) {
        return documentNo("SUP", when, suffix);
    }

    @Transactional
    public MasterDataResponse<JsonNode> createSupplier(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        String supplierName = text(body, "supplierName");
        if (supplierName == null) {
            throw new PurchaseFailures.BadRequest("供应商名称不能为空");
        }
        String supplierCode = text(body, "supplierCode");
        if (supplierCode == null) {
            supplierCode = supplierCode(LocalDateTime.now(), suffix());
        }
        String id = UUID.randomUUID().toString();
        LocalDateTime createdAt = utcNow();
        purchase.insertSupplier(
                id,
                createdAt,
                supplierCode,
                supplierName,
                blank(text(body, "contactPerson")),
                blank(text(body, "contactPhone")),
                blank(text(body, "contactEmail")),
                blank(text(body, "address")),
                blank(text(body, "taxNumber")),
                blank(text(body, "bankAccount")),
                blank(text(body, "bankName")),
                money(body, "creditLimit"),
                integerOrZero(body, "paymentTerms"),
                integerOrZero(body, "level"),
                integerOrZero(body, "status"));
        return MasterDataResponse.ok(object(purchase.findSupplier(id), id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> updateSupplier(String username, String tenantId, String id, JsonNode body) {
        authorize(username, tenantId);
        String supplierId = pathUuid(id);
        if (purchase.updateSupplier(
                supplierId,
                text(body, "supplierName"),
                text(body, "contactPerson"),
                text(body, "contactPhone"),
                text(body, "contactEmail"),
                text(body, "address"),
                text(body, "taxNumber"),
                text(body, "bankAccount"),
                text(body, "bankName"),
                money(body, "creditLimit"),
                integerOrZero(body, "paymentTerms"),
                integerOrZero(body, "level"),
                integerOrZero(body, "status"),
                utcNow()) != 1) {
            throw missing(supplierId);
        }
        return MasterDataResponse.ok(object(purchase.findSupplier(supplierId), supplierId));
    }

    @Transactional
    public MasterDataResponse<JsonNode> deleteSupplier(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String supplierId = pathUuid(id);
        if (purchase.deleteSupplier(supplierId, utcNow()) != 1) {
            throw missing(supplierId);
        }
        return MasterDataResponse.ok(null, "删除成功");
    }

    @Transactional
    public MasterDataResponse<JsonNode> createPurchaseOrder(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        List<OrderItemDraft> items = orderItems(body, true);
        LocalDateTime createdAt = utcNow();
        String id = UUID.randomUUID().toString();
        OrderAmounts amounts = calculateOrderAmounts(body, items);
        BigDecimal total = amounts.total;
        BigDecimal tax = amounts.tax;
        BigDecimal discount = amounts.discount;
        purchase.insertPurchaseOrder(
                id,
                createdAt,
                text(body, "currency") == null ? "CNY" : text(body, "currency"),
                discount,
                parseTimestamp(text(body, "expectedDeliveryDate"), "expectedDeliveryDate"),
                total.add(tax).subtract(discount),
                createdAt,
                documentNo("PO", LocalDateTime.now(), suffix()),
                text(body, "remark"),
                optionalUuid(body, "salesOrderId"),
                requiredUuid(body, "supplierId", "供应商不能为空"),
                tax,
                total);
        insertOrderItems(id, createdAt, items);
        return MasterDataResponse.ok(purchaseOrderView(id), "采购订单创建成功");
    }

    @Transactional
    public MasterDataResponse<JsonNode> updatePurchaseOrder(String username, String tenantId, String id, JsonNode body) {
        authorize(username, tenantId);
        String orderId = pathUuid(id);
        List<OrderItemDraft> items = orderItems(body, false);
        Integer status = purchase.purchaseOrderStatus(orderId);
        if (status == null) {
            throw missing(orderId);
        }
        if (status != 0) {
            throw new PurchaseFailures.Conflict("只有草稿状态的采购订单才能修改");
        }
        LocalDateTime updatedAt = utcNow();
        BigDecimal total = money(body, "totalAmount");
        BigDecimal tax = money(body, "taxAmount");
        BigDecimal discount = money(body, "discountAmount");
        if (purchase.updatePurchaseOrder(
                orderId,
                optionalUuid(body, "supplierId"),
                parseTimestamp(text(body, "expectedDeliveryDate"), "expectedDeliveryDate"),
                total,
                tax,
                discount,
                total.add(tax).subtract(discount),
                text(body, "currency"),
                text(body, "remark"),
                updatedAt) != 1) {
            throw new PurchaseFailures.Conflict("只有草稿状态的采购订单才能修改");
        }
        if (!items.isEmpty()) {
            purchase.retirePurchaseOrderItems(orderId, updatedAt);
            insertOrderItems(orderId, updatedAt, items);
        }
        return MasterDataResponse.ok(purchaseOrderView(orderId), "采购订单更新成功");
    }

    @Transactional
    public MasterDataResponse<JsonNode> submitPurchaseOrder(String username, String tenantId, String id) {
        return movePurchaseOrder(username, tenantId, id, 0, "只有草稿状态的采购订单才能提交", "已提交审批");
    }

    @Transactional
    public MasterDataResponse<JsonNode> approvePurchaseOrder(String username, String tenantId, String id) {
        return movePurchaseOrder(username, tenantId, id, 1, "只有待审批的采购订单才能审批", "审批通过");
    }

    @Transactional
    public MasterDataResponse<JsonNode> cancelPurchaseOrder(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String orderId = pathUuid(id);
        Integer status = purchase.purchaseOrderStatus(orderId);
        if (status == null) {
            throw missing(orderId);
        }
        if (status == 4 || status == 5) {
            throw new PurchaseFailures.Conflict("已全部收货或已关闭的订单不能取消");
        }
        if (purchase.cancelPurchaseOrder(orderId, status, utcNow()) != 1) {
            throw new PurchaseFailures.Conflict("已全部收货或已关闭的订单不能取消");
        }
        return MasterDataResponse.ok(purchaseOrderView(orderId), "已取消");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> purchaseOrder(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(purchaseOrderView(pathUuid(id)));
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> purchaseOrderByNo(String username, String tenantId, String orderNo) {
        authorize(username, tenantId);
        if (orderNo == null || orderNo.isBlank()) {
            throw new PurchaseFailures.BadRequest("orderNo 不能为空");
        }
        String orderId = purchase.purchaseOrderIdByNo(orderNo);
        if (orderId == null || orderId.isBlank()) {
            throw new PurchaseFailures.NotFound("找不到记录：" + orderNo);
        }
        return MasterDataResponse.ok(purchaseOrderView(orderId));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createPurchaseReceipt(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        List<ReceiptItemDraft> items = receiptItems(body);
        String orderId = requiredUuid(body, "purchaseOrderId", "purchaseOrderId 不能为空");
        Integer status = purchase.purchaseOrderStatus(orderId);
        if (status == null) {
            throw missing(orderId);
        }
        if (status != 2 && status != 3) {
            throw new PurchaseFailures.Conflict("只有已审批或部分收货的采购订单才能收货");
        }
        LocalDateTime createdAt = utcNow();
        String id = UUID.randomUUID().toString();
        String warehouse = text(body, "warehouseCode");
        String operator = text(body, "operator");
        purchase.insertPurchaseReceipt(
                id,
                createdAt,
                operator == null ? "System" : operator,
                orderId,
                dateOrMin(body, "receiptDate"),
                documentNo("RC", LocalDateTime.now(), suffix()),
                text(body, "remark"),
                warehouse == null ? "WH001" : warehouse);
        for (ReceiptItemDraft item : items) {
            purchase.insertPurchaseReceiptItem(
                    UUID.randomUUID().toString(),
                    item.batchNo,
                    createdAt,
                    item.defectiveQuantity,
                    item.productId,
                    item.purchaseOrderItemId,
                    item.qualifiedQuantity,
                    item.quantity,
                    id);
        }
        return MasterDataResponse.ok(receiptView(id), "收货单创建成功");
    }

    @Transactional
    public MasterDataResponse<JsonNode> completePurchaseReceipt(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String receiptId = pathUuid(id);
        Integer status = purchase.purchaseReceiptStatus(receiptId);
        if (status == null) {
            throw missing(receiptId);
        }
        if (status != 0 && status != 2) {
            throw new PurchaseFailures.Conflict("只有待收货或部分收货的收货单才能完成");
        }
        LocalDateTime updatedAt = utcNow();
        if (purchase.completePurchaseReceipt(receiptId, updatedAt) != 1) {
            throw new PurchaseFailures.Conflict("只有待收货或部分收货的收货单才能完成");
        }
        postReceipt(receiptId, updatedAt);
        String orderId = purchase.purchaseReceiptOrderId(receiptId);
        if (orderId != null && !orderId.isBlank()) {
            purchase.refreshPurchaseOrderReceiptStatus(orderId, updatedAt);
        }
        return MasterDataResponse.ok(receiptView(receiptId), "收货完成");
    }

    private void postReceipt(String receiptId, LocalDateTime updatedAt) {
        JsonNode lines = readArray(purchase.receiptPostingLines(receiptId));
        if (lines.isEmpty()) {
            throw new PurchaseFailures.Conflict("收货单没有明细");
        }
        String warehouseCode = lines.get(0).path("warehouseCode").asText("");
        String warehouseId = purchase.warehouseId(warehouseCode);
        if (warehouseId == null || warehouseId.isBlank()) {
            throw new PurchaseFailures.Conflict("仓库编码不存在: " + warehouseCode);
        }
        for (JsonNode line : lines) {
            BigDecimal quantity = decimal(line, "quantity");
            BigDecimal qualified = decimal(line, "qualifiedQuantity");
            requireWhole(quantity, "收货数量");
            requireWhole(qualified, "合格数量");
            if (qualified.compareTo(quantity) > 0) {
                throw new PurchaseFailures.Conflict("合格数量不能超过收货数量");
            }
            String orderItemId = line.path("orderItemId").asText();
            if (purchase.addReceivedQuantity(orderItemId, quantity, updatedAt) != 1) {
                throw new PurchaseFailures.Conflict("收货数量超过采购订单剩余数量");
            }
            if (qualified.signum() > 0) {
                receiveStock(line, warehouseId, qualified, updatedAt);
            }
        }
    }

    private void receiveStock(JsonNode line, String warehouseId, BigDecimal qualified, LocalDateTime updatedAt) {
        if (inventory == null) {
            throw new IllegalStateException("库存服务未配置");
        }
        String productId = line.path("productId").asText();
        int delta = qualified.intValueExact();
        String balanceJson = inventory.findBalance(productId, warehouseId);
        if (balanceJson == null || balanceJson.isBlank()) {
            inventory.insertBalance(UUID.randomUUID().toString(), updatedAt, updatedAt, productId, delta, warehouseId);
        } else {
            ObjectNode balance = object(balanceJson, warehouseId);
            int onHand = balance.path("quantityOnHand").asInt();
            if ((long) onHand + delta > Integer.MAX_VALUE) {
                throw new PurchaseFailures.Conflict("库存余额超出整数范围");
            }
            if (inventory.addOnHand(balance.path("id").asText(), delta, onHand, updatedAt) != 1) {
                throw new PurchaseFailures.Conflict("库存余额已变化，请重试");
            }
        }
        inventory.insertTransaction(
                UUID.randomUUID().toString(), updatedAt, line.path("operator").asText("System"), productId,
                qualified, line.path("receiptNo").asText(""), "PurchaseReceipt", "采购入库", updatedAt,
                "IN" + UUID.randomUUID().toString().substring(0, 8), 0, BigDecimal.ZERO, warehouseId);
    }

    private static BigDecimal decimal(JsonNode line, String field) {
        JsonNode value = line.get(field);
        if (value == null || value.isNull() || !value.isNumber() && !value.isTextual()) {
            throw new PurchaseFailures.BadRequest(field + " 不是有效数量");
        }
        try {
            return new BigDecimal(value.asText());
        } catch (NumberFormatException ex) {
            throw new PurchaseFailures.BadRequest(field + " 不是有效数量");
        }
    }

    private static void requireWhole(BigDecimal value, String field) {
        if (value.signum() < 0 || value.stripTrailingZeros().scale() > 0) {
            throw new PurchaseFailures.Conflict(field + " 必须是非负整数");
        }
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> purchaseReceipts(
            String username, String tenantId, String purchaseOrderId, String status, String pageIndex, String pageSize) {
        authorize(username, tenantId);
        Window window = Window.of(pageIndex, pageSize);
        String orderId = blankToNullUuid(purchaseOrderId, "purchaseOrderId");
        Integer parsedStatus = parseInteger(status, "status");
        long total = purchase.countPurchaseReceipts(orderId, parsedStatus);
        return MasterDataPage.ok(
                readList(purchase.selectPurchaseReceipts(orderId, parsedStatus, window.offset, window.pageSize)),
                total,
                window.pageIndex,
                window.pageSize);
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> purchaseReceipt(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(receiptView(pathUuid(id)));
    }

    private MasterDataResponse<JsonNode> movePurchaseOrder(
            String username, String tenantId, String id, int expected, String conflict, String message) {
        authorize(username, tenantId);
        String orderId = pathUuid(id);
        Integer status = purchase.purchaseOrderStatus(orderId);
        if (status == null) {
            throw missing(orderId);
        }
        if (status != expected) {
            throw new PurchaseFailures.Conflict(conflict);
        }
        LocalDateTime now = utcNow();
        int updated = expected == 0
                ? purchase.submitPurchaseOrder(orderId, now)
                : purchase.approvePurchaseOrder(orderId, now);
        if (updated != 1) {
            throw new PurchaseFailures.Conflict(conflict);
        }
        return MasterDataResponse.ok(purchaseOrderView(orderId), message);
    }

    private void insertOrderItems(String orderId, LocalDateTime createdAt, List<OrderItemDraft> items) {
        for (OrderItemDraft item : items) {
            purchase.insertPurchaseOrderItem(
                    UUID.randomUUID().toString(),
                    createdAt,
                    item.quantity.multiply(item.unitPrice).setScale(2, RoundingMode.HALF_UP),
                    item.productId,
                    orderId,
                    item.quantity,
                    item.remark,
                    item.taxRate,
                    item.unitPrice);
        }
    }

    private JsonNode purchaseOrderView(String id) {
        ObjectNode node = object(purchase.findPurchaseOrder(id), id);
        node.set("items", readArray(purchase.findPurchaseOrderItems(id)));
        return node;
    }

    private JsonNode receiptView(String id) {
        ObjectNode node = object(purchase.findPurchaseReceipt(id), id);
        node.set("items", readArray(purchase.findPurchaseReceiptItems(id)));
        return node;
    }

    private List<OrderItemDraft> orderItems(JsonNode body, boolean required) {
        JsonNode items = body == null ? null : body.get("items");
        if (items == null || items.isNull() || items.isEmpty()) {
            if (required) {
                throw new PurchaseFailures.BadRequest("采购订单至少要有一条明细");
            }
            return List.of();
        }
        if (!items.isArray()) {
            throw new PurchaseFailures.BadRequest("items 必须是数组");
        }
        List<OrderItemDraft> drafts = new ArrayList<>();
        for (JsonNode item : items) {
            if (item == null || !item.isObject()) {
                throw new PurchaseFailures.BadRequest("items 必须是对象");
            }
            drafts.add(new OrderItemDraft(
                    requiredUuid(item, "productId", "productId 不能为空"),
                    required ? nonNegative(item, "quantity", true) : money(item, "quantity"),
                    required ? nonNegative(item, "unitPrice", true) : money(item, "unitPrice"),
                    required ? nonNegative(item, "taxRate", false) : money(item, "taxRate"),
                    text(item, "remark")));
        }
        return drafts;
    }

    private OrderAmounts calculateOrderAmounts(JsonNode body, List<OrderItemDraft> items) {
        List<BigDecimal> lineAmounts = items.stream()
                .map(item -> item.quantity.multiply(item.unitPrice).setScale(2, RoundingMode.HALF_UP))
                .toList();
        BigDecimal lineTotal = lineAmounts.stream().reduce(new BigDecimal("0.00"), BigDecimal::add);
        BigDecimal discount = nonNegative(body, "discountAmount", true);
        BigDecimal total = hasValue(body, "totalAmount") ? nonNegative(body, "totalAmount", true) : lineTotal;
        if (discount.compareTo(lineTotal) > 0 || discount.compareTo(total) > 0) {
            throw new PurchaseFailures.BadRequest("折扣金额不能超过订单金额或明细金额");
        }

        BigDecimal calculatedTax = new BigDecimal("0.00");
        if (lineTotal.signum() > 0) {
            // Largest remainder allocation in cents; ties go to the earlier item.
            BigDecimal totalCents = lineTotal.movePointRight(2);
            BigDecimal discountCents = discount.movePointRight(2);
            List<BigDecimal> shares = new ArrayList<>();
            List<BigDecimal> remainders = new ArrayList<>();
            BigDecimal allocated = BigDecimal.ZERO;
            for (BigDecimal lineAmount : lineAmounts) {
                BigDecimal[] division = discountCents.multiply(lineAmount.movePointRight(2))
                        .divideAndRemainder(totalCents);
                shares.add(division[0]);
                remainders.add(division[1]);
                allocated = allocated.add(division[0]);
            }
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                order.add(i);
            }
            order.sort((a, b) -> remainders.get(b).compareTo(remainders.get(a)));
            int remaining = discountCents.subtract(allocated).intValueExact();
            for (int i = 0; i < remaining; i++) {
                int index = order.get(i);
                shares.set(index, shares.get(index).add(BigDecimal.ONE));
            }
            for (int i = 0; i < items.size(); i++) {
                BigDecimal taxable = lineAmounts.get(i).subtract(shares.get(i).movePointLeft(2));
                calculatedTax = calculatedTax.add(taxable.multiply(items.get(i).taxRate)
                        .setScale(2, RoundingMode.HALF_UP));
            }
        }
        BigDecimal tax = hasValue(body, "taxAmount") ? nonNegative(body, "taxAmount", true) : calculatedTax;
        return new OrderAmounts(total, tax, discount);
    }

    private static boolean hasValue(JsonNode body, String field) {
        return body != null && body.hasNonNull(field);
    }

    private static BigDecimal nonNegative(JsonNode body, String field, boolean roundToCents) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return new BigDecimal("0.00");
        }
        try {
            BigDecimal value = new BigDecimal(node.asText());
            if (value.signum() < 0) {
                throw new PurchaseFailures.BadRequest(field + " 不能为负数");
            }
            return roundToCents ? value.setScale(2, RoundingMode.HALF_UP) : value;
        } catch (NumberFormatException ex) {
            throw new PurchaseFailures.BadRequest(field + " 不是有效金额");
        }
    }

    private List<ReceiptItemDraft> receiptItems(JsonNode body) {
        JsonNode items = body == null ? null : body.get("items");
        if (items == null || items.isNull() || !items.isArray() || items.isEmpty()) {
            throw new PurchaseFailures.BadRequest("收货单至少要有一条明细");
        }
        List<ReceiptItemDraft> drafts = new ArrayList<>();
        for (JsonNode item : items) {
            if (item == null || !item.isObject()) {
                throw new PurchaseFailures.BadRequest("items 必须是对象");
            }
            drafts.add(new ReceiptItemDraft(
                    requiredUuid(item, "purchaseOrderItemId", "purchaseOrderItemId 不能为空"),
                    requiredUuid(item, "productId", "productId 不能为空"),
                    money(item, "quantity"),
                    money(item, "qualifiedQuantity"),
                    money(item, "defectiveQuantity"),
                    text(item, "batchNo")));
        }
        return drafts;
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new PurchaseFailures.AccessDenied();
        }
    }

    private static PurchaseFailures.NotFound missing(String id) {
        return new PurchaseFailures.NotFound("找不到记录：" + id);
    }

    private ObjectNode object(String json, String id) {
        if (json == null || json.isBlank()) {
            throw missing(id);
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!(node instanceof ObjectNode object)) {
                throw new IllegalStateException("purchase row is not an object");
            }
            return object;
        } catch (PurchaseFailures.NotFound ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("purchase row is not json", ex);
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
            throw new IllegalStateException("purchase list is not json", ex);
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
            throw new PurchaseFailures.BadRequest(emptyMessage);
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
            throw new PurchaseFailures.BadRequest(field + " 不是有效标识");
        }
    }

    private static String blank(String value) {
        return value == null ? "" : value;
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

    private static BigDecimal money(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return new BigDecimal("0.00");
        }
        try {
            return new BigDecimal(node.asText()).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            throw new PurchaseFailures.BadRequest(field + " 不是有效金额");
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
            throw new PurchaseFailures.BadRequest(field + " 不是有效数字");
        }
    }

    private static LocalDateTime dateOrMin(JsonNode body, String field) {
        LocalDateTime parsed = parseTimestamp(text(body, field), field);
        return parsed == null ? MIN_TIMESTAMP : parsed;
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
            throw new PurchaseFailures.BadRequest(name + " 不是有效日期");
        }
    }

    private static Integer parseInteger(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(raw.trim());
        } catch (NumberFormatException ex) {
            throw new PurchaseFailures.BadRequest(name + " 不是有效数字");
        }
    }

    private record OrderAmounts(BigDecimal total, BigDecimal tax, BigDecimal discount) {
    }

    private record OrderItemDraft(
            String productId, BigDecimal quantity, BigDecimal unitPrice, BigDecimal taxRate, String remark) {
    }

    private record ReceiptItemDraft(
            String purchaseOrderItemId,
            String productId,
            BigDecimal quantity,
            BigDecimal qualifiedQuantity,
            BigDecimal defectiveQuantity,
            String batchNo) {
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
                throw new PurchaseFailures.BadRequest(name + " 必须大于 0");
            }
            if (parsed < 1 || parsed > Integer.MAX_VALUE) {
                throw new PurchaseFailures.BadRequest(name + " 必须大于 0");
            }
            return (int) parsed;
        }
    }
}
