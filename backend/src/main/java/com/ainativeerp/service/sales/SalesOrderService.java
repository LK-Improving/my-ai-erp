package com.ainativeerp.service.sales;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.ainativeerp.exception.SalesOrderFailures;
import com.ainativeerp.mapper.sales.SalesOrderMapper;
import com.ainativeerp.model.sales.entity.SalesOrderRow;
import com.ainativeerp.model.sales.vo.SalesOrderVO;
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
@Profile("postgres & sales-pilot")
class SalesOrderConfiguration {

    @Bean
    SalesOrderReader salesOrderReader(SalesOrderMapper mapper) {
        return new SalesOrderReader(mapper);
    }

    @Bean
    SalesOrderService salesOrderService(
            SalesPilotAllowList allowList, SalesOrderReader reader, SalesOrderMapper orders) {
        return new SalesOrderService(allowList, reader, orders);
    }
}

public class SalesOrderService {

    private static final BigDecimal TAX_RATE = new BigDecimal("0.13");
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final SalesPilotAllowList allowList;
    private final SalesOrderReader reader;
    private final SalesOrderMapper orders;

    public SalesOrderService(SalesPilotAllowList allowList, SalesOrderReader reader, SalesOrderMapper orders) {
        this.allowList = allowList;
        this.reader = reader;
        this.orders = orders;
    }

    public List<SalesOrderVO> list(String username, String tenantId, String startDate, String endDate) {
        UUID tenant = authorize(username, tenantId);
        DateRange range = dates(startDate, endDate);
        return SalesOrderVO.from(reader.list(tenant.toString(), range.start(), range.end()), tenant);
    }

    public static String orderNumber(LocalDateTime when, UUID entropy) {
        String suffix = entropy.toString().replace("-", "").substring(0, 6).toUpperCase(Locale.ROOT);
        return "SO-" + DAY.format(when) + "-" + suffix;
    }

    public static BigDecimal tax(BigDecimal total, BigDecimal discount) {
        return total.subtract(discount).multiply(TAX_RATE).setScale(2, RoundingMode.HALF_EVEN);
    }

    @Transactional
    public CreatedOrder create(String username, String tenantId, JsonNode body) {
        UUID tenant = authorize(username, tenantId);
        if (body == null || !body.isObject()) {
            throw new SalesOrderFailures.BadRequest("Invalid sales order payload");
        }
        JsonNode customer = body.get("customerId");
        if (customer == null || customer.isNull() || customer.isMissingNode()) {
            throw new SalesOrderFailures.BadRequest("CustomerId is required");
        }
        String customerId = uuidText(customer);
        if (customerId == null) {
            throw new SalesOrderFailures.BadRequest("Invalid sales order payload");
        }
        if (EMPTY_ID.equals(customerId)) {
            throw new SalesOrderFailures.BadRequest("CustomerId is required");
        }
        JsonNode itemNode = body.get("items");
        if (itemNode != null && !itemNode.isNull() && !itemNode.isArray()) {
            throw new SalesOrderFailures.BadRequest("Invalid sales order payload");
        }
        ArrayNode itemNodes = itemNode == null || itemNode.isNull()
                ? JSON.createArrayNode()
                : (ArrayNode) itemNode;
        if (itemNodes.isEmpty()) {
            throw new SalesOrderFailures.BadRequest("At least one order item is required");
        }
        String customerName = orders.findCustomerName(customerId);
        if (customerName == null) {
            throw new SalesOrderFailures.Conflict("Customer not found: " + customerId);
        }
        List<String> productIds = new ArrayList<>();
        for (JsonNode item : itemNodes) {
            if (item == null || !item.isObject()) {
                throw new SalesOrderFailures.BadRequest("Invalid sales order payload");
            }
            String productId = uuidText(item.get("productId"));
            if (productId == null) {
                throw new SalesOrderFailures.BadRequest("Invalid sales order payload");
            }
            if (!productIds.contains(productId)) {
                productIds.add(productId);
            }
        }
        Map<String, JsonNode> products = products(orders.findProducts(productIds));
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime deliveryDate = dateOrNull(body.get("deliveryDate"));
        boolean submit = body.path("submitForApproval").asBoolean(false);
        String createdBy = username == null || username.isBlank() ? "system" : username;
        UUID orderId = UUID.randomUUID();
        String number = orderNumber(now, UUID.randomUUID());
        List<SalesOrderVO.Item> lines = new ArrayList<>();
        BigDecimal total = money(0);
        BigDecimal discountAmount = money(0);
        BigDecimal gross = money(0);
        List<PendingItem> pending = new ArrayList<>();
        for (JsonNode item : itemNodes) {
            String productId = uuidText(item.get("productId"));
            JsonNode product = products.get(productId);
            if (product == null) {
                throw new SalesOrderFailures.Conflict("Product not found: " + productId);
            }
            int quantity = quantity(item.get("quantity"));
            if (quantity <= 0) {
                throw new SalesOrderFailures.BadRequest("Item quantity must be greater than zero");
            }
            BigDecimal requested = moneyOrZero(item.get("unitPrice"));
            BigDecimal unitPrice = requested.signum() > 0 ? requested : moneyNode(product.get("standardPrice"));
            BigDecimal discount = moneyOrZero(item.get("discount"));
            BigDecimal lineGross = unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_EVEN);
            BigDecimal lineTotal = lineGross.subtract(discount).setScale(2, RoundingMode.HALF_EVEN);
            BigDecimal cost = moneyNode(product.get("costPrice"));
            BigDecimal lineMargin = lineTotal.subtract(cost.multiply(BigDecimal.valueOf(quantity)))
                    .setScale(2, RoundingMode.HALF_EVEN);
            total = total.add(lineGross);
            discountAmount = discountAmount.add(discount);
            gross = gross.add(lineMargin);
            String notes = textOrNull(item.get("notes"));
            lines.add(new SalesOrderVO.Item(
                    UUID.fromString(productId), textOrNull(product.get("name")), quantity, unitPrice, discount, lineTotal));
            pending.add(new PendingItem(
                    productId, quantity, unitPrice, discount, lineTotal, cost, lineMargin, notes,
                    textOrNull(product.get("name")), textOrNull(product.get("code")), textOrNull(product.get("unit"))));
        }
        BigDecimal taxAmount = tax(total, discountAmount);
        BigDecimal net = total.subtract(discountAmount).add(taxAmount).setScale(2, RoundingMode.UNNECESSARY);
        int status = submit ? 1 : 0;
        orders.insertOrder(
                orderId.toString(), now, createdBy, customerId, deliveryDate, discountAmount, gross, net,
                textOrNull(body.get("notes")), now, number, textOrNull(body.get("paymentTerms")),
                textOrNull(body.get("salesPerson")), textOrNull(body.get("shippingAddress")), status, taxAmount,
                tenant.toString(), total);
        for (PendingItem item : pending) {
            orders.insertItem(
                    UUID.randomUUID().toString(), item.costPrice(), now, createdBy, item.discount(), item.grossMargin(),
                    item.lineTotal(), item.notes(), item.productId(), item.quantity(), orderId.toString(),
                    tenant.toString(), item.unitPrice(), item.productName(), item.productCode(), item.unit());
        }
        SalesOrderVO order = new SalesOrderVO(
                orderId, number, UUID.fromString(customerId), customerName, now, deliveryDate,
                SalesOrderVO.statusName(status),
                total, discountAmount, taxAmount, net, gross, textOrNull(body.get("salesPerson")),
                textOrNull(body.get("notes")), List.copyOf(lines));
        return new CreatedOrder(true, order, "销售订单已创建", null);
    }

    @Transactional
    public JsonNode workflow(String username, String tenantId, String orderId, String action) {
        UUID tenant = authorize(username, tenantId);
        UUID id = orderId(orderId);
        String number = orders.findOrderNumber(tenant.toString(), id.toString());
        if (number == null || orders.updateStatus(tenant.toString(), id.toString(), workflowStatus(action),
                LocalDateTime.now(ZoneOffset.UTC)) == 0) {
            throw new SalesOrderFailures.Unavailable(id);
        }
        ObjectNode data = JSON.createObjectNode();
        data.put("orderId", id.toString());
        data.put("orderNumber", number);
        data.put("status", workflowStatus(action));
        data.put("message", "订单" + number + "已" + action);
        ObjectNode body = JSON.createObjectNode();
        body.put("success", true);
        body.set("data", data);
        body.put("message", workflowMessage(action));
        body.putNull("errorCode");
        return body;
    }

    @Transactional
    public JsonNode cancel(String username, String tenantId, String orderId) {
        String tenant = authorize(username, tenantId).toString();
        String id = orderId(orderId).toString();
        String row = orders.lockForCancel(tenant, id);
        if (row == null) {
            throw new SalesOrderFailures.Unavailable(UUID.fromString(id));
        }
        try {
            JsonNode order = JSON.readTree(row);
            int status = order.path("status").asInt(-1);
            if (status != 7) {
                if (status < 0 || status > 2) {
                    throw new SalesOrderFailures.Conflict("订单状态不允许取消");
                }
                String marker = order.path("reservationState").asText("");
                if (!"NONE".equals(marker) && !"RESERVED".equals(marker)) {
                    throw new SalesOrderFailures.Conflict("历史订单预留情况未知，请人工核对");
                }
                JsonNode reservations = JSON.readTree(orders.reservations(tenant, id));
                if (!reservations.isArray() || ("RESERVED".equals(marker) && reservations.isEmpty())
                        || (!"RESERVED".equals(marker) && !reservations.isEmpty())) {
                    throw new SalesOrderFailures.Conflict("订单预留记录异常，请人工核对");
                }
                LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
                for (JsonNode reservation : reservations) {
                    if (orders.release(tenant, reservation.path("balanceId").asText(),
                            reservation.path("quantity").asInt(), now) != 1) {
                        throw new SalesOrderFailures.Conflict("库存预留余额异常，请人工核对");
                    }
                }
                orders.deleteReservations(tenant, id);
                if (orders.cancelOrder(tenant, id, username, now) != 1) {
                    throw new SalesOrderFailures.Conflict("订单状态已变化，请重试");
                }
            }
            ObjectNode data = JSON.createObjectNode();
            data.put("orderId", id);
            data.put("orderNumber", order.path("number").asText());
            data.put("status", 7);
            data.put("message", "订单已取消");
            ObjectNode body = JSON.createObjectNode();
            body.put("success", true);
            body.set("data", data);
            body.put("message", "销售订单已取消");
            body.putNull("errorCode");
            return body;
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("订单预留数据无效", ex);
        }
    }

    public SalesOrderVO.Fulfillment fulfillment(String username, String tenantId, String orderId) {
        UUID tenant = authorize(username, tenantId);
        UUID id = orderId(orderId);
        SalesOrderRow row = reader.fulfillment(tenant.toString(), id.toString());
        SalesOrderVO.Fulfillment status = SalesOrderVO.Fulfillment.from(row, tenant);
        if (status == null) {
            throw new SalesOrderFailures.Unavailable(id);
        }
        return status;
    }

    /**
     * 批准清单是本试点对 Sales.Order.Read 的已确认等价点。
     * 角色、permission 和 unique_name 不能放行。TenantId 必须能绑定订单表的 uniqueidentifier，否则在打开事务前拒绝。
     */
    private UUID authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new SalesOrderFailures.AccessDenied();
        }
        try {
            return UUID.fromString(tenantId);
        } catch (RuntimeException ex) {
            throw new SalesOrderFailures.AccessDenied();
        }
    }

    private static final String EMPTY_ID = "00000000-0000-0000-0000-000000000000";

    private static int workflowStatus(String action) {
        return switch (action) {
            case "submit" -> 1;
            case "approve" -> 2;
            case "reject" -> 8;
            default -> throw new SalesOrderFailures.BadRequest("不支持的审批动作: " + action);
        };
    }

    private static String workflowMessage(String action) {
        return switch (action) {
            case "submit" -> "销售订单已提交";
            case "approve" -> "销售订单已审批";
            case "reject" -> "销售订单已驳回";
            default -> throw new SalesOrderFailures.BadRequest("不支持的审批动作: " + action);
        };
    }

    private static Map<String, JsonNode> products(String json) {
        Map<String, JsonNode> products = new LinkedHashMap<>();
        if (json == null || json.isBlank()) {
            return products;
        }
        try {
            for (JsonNode node : JSON.readTree(json)) {
                products.put(node.path("id").asText(), node);
            }
        } catch (Exception ex) {
            throw new IllegalStateException("product lookup is not json", ex);
        }
        return products;
    }

    private static String uuidText(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        try {
            return UUID.fromString(node.asText()).toString();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static int quantity(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return 0;
        }
        if (!node.isIntegralNumber()) {
            throw new SalesOrderFailures.BadRequest("Invalid sales order payload");
        }
        return node.intValue();
    }

    private static BigDecimal money(int value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.UNNECESSARY);
    }

    private static BigDecimal moneyOrZero(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return money(0);
        }
        return moneyNode(node);
    }

    private static BigDecimal moneyNode(JsonNode node) {
        try {
            return new BigDecimal(node.asText()).setScale(2, RoundingMode.HALF_EVEN);
        } catch (RuntimeException ex) {
            throw new SalesOrderFailures.BadRequest("Invalid sales order payload");
        }
    }

    private static String textOrNull(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        return node.asText();
    }

    private static LocalDateTime dateOrNull(JsonNode node) {
        String text = textOrNull(node);
        if (text == null || text.isBlank()) {
            return null;
        }
        return parseDate(text);
    }

    private static UUID orderId(String orderId) {
        try {
            return UUID.fromString(orderId);
        } catch (RuntimeException ex) {
            throw new SalesOrderFailures.NotFound();
        }
    }

    private static DateRange dates(String startDate, String endDate) {
        return new DateRange(parseDate(startDate), parseDate(endDate));
    }

    private static LocalDateTime parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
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
            throw new SalesOrderFailures.BadDate();
        }
    }

    private record DateRange(LocalDateTime start, LocalDateTime end) {
    }

    public record CreatedOrder(boolean success, SalesOrderVO data, String message, String errorCode) {
    }

    private record PendingItem(
            String productId,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal discount,
            BigDecimal lineTotal,
            BigDecimal costPrice,
            BigDecimal grossMargin,
            String notes,
            String productName,
            String productCode,
            String unit) {
    }
}

class SalesOrderReader {

    private final SalesOrderMapper mapper;

    SalesOrderReader(SalesOrderMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public List<SalesOrderRow> list(String tenantId, LocalDateTime startDate, LocalDateTime endDate) {
        return mapper.selectLines(tenantId, startDate, endDate);
    }

    @Transactional(readOnly = true)
    public SalesOrderRow fulfillment(String tenantId, String orderId) {
        return mapper.selectFulfillment(tenantId, orderId);
    }
}
