package com.ainativeerp.service.fulfillment;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.exception.FulfillmentFailures;
import com.ainativeerp.mapper.fulfillment.FulfillmentMapper;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot & master-data-pilot")
class FulfillmentConfiguration {

    @Bean
    FulfillmentService fulfillmentService(
            FulfillmentMapper fulfillment, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        return new FulfillmentService(fulfillment, allowList, objectMapper);
    }
}

public class FulfillmentService {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String CONFIRMED = "订单确认成功，已启动履约流程";

    private final FulfillmentMapper fulfillment;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;

    public FulfillmentService(FulfillmentMapper fulfillment, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this.fulfillment = fulfillment;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
    }

    public static String productionOrderNo(LocalDateTime when) {
        return "PO-" + CLOCK.format(when);
    }

    @Transactional
    public Result confirm(String username, String tenantId, String orderId) {
        authorize(username, tenantId);
        Result result = new Result(orderId);
        try {
            JsonNode order = object(fulfillment.findOrder(orderId, tenantId));
            if (order == null) {
                result.errors.add("订单不存在: " + orderId);
                return result;
            }
            result.orderNumber = order.path("orderNumber").asText("");
            int status = order.path("status").asInt();
            if (status != 0 && status != 1 && status != 2) {
                result.errors.add("订单状态不允许履约: " + statusName(status));
                return result;
            }
            if (status == 2) {
                result.success = true;
                result.message = CONFIRMED;
                result.actions.add("订单已确认，未重复预留库存");
                return result;
            }
            if (!"NONE".equals(order.path("reservationState").asText())) {
                throw new IllegalStateException("订单预留状态异常，请人工核对");
            }
            List<Shortage> shortages = shortages(orderId, tenantId);
            boolean reserved = false;
            if (!shortages.isEmpty()) {
                for (Shortage shortage : shortages) {
                    String existing = fulfillment.findDraftProduction(shortage.productId());
                    if (existing != null) {
                        result.actions.add("⚠ 产品 " + shortage.productName() + " 已有生产订单: " + existing);
                        continue;
                    }
                    LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
                    String orderNo = productionOrderNo(now);
                    fulfillment.insertProduction(
                            UUID.randomUUID().toString(), now, orderNo, BigDecimal.valueOf(shortage.shortage()),
                            shortage.productId(), now);
                    result.actions.add("✓ 已创建生产订单: " + orderNo + " (产品: " + shortage.productName() + ", 数量: "
                            + shortage.shortage() + ")");
                }
            } else {
                reserved = reserve(orderId, tenantId);
                result.actions.add("库存已预留");
            }
            fulfillment.markReservation(orderId, tenantId, reserved ? "RESERVED" : "NONE");
            if (fulfillment.approveOrder(orderId, tenantId, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
                throw new IllegalStateException("订单状态已变化，未重复预留");
            }
            result.success = true;
            result.message = CONFIRMED;
        } catch (RuntimeException ex) {
            result.success = false;
            result.errors.add("履约失败: " + ex.getMessage());
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            }
        }
        return result;
    }

    private boolean reserve(String orderId, String tenantId) {
        List<Reservation> reservations = new ArrayList<>();
        for (JsonNode item : array(fulfillment.findItems(orderId))) {
            String productId = item.path("productId").asText();
            int quantity = item.path("quantity").asInt();
            JsonNode balance = object(fulfillment.findBalance(productId, tenantId));
            if (balance == null || balance.path("matchingBalances").asInt() > 1 || !balance.hasNonNull("id")) {
                throw new IllegalStateException("产品库存存在多条可见余额，请先确认仓库及共享库存口径");
            }
            if (quantity <= 0) {
                throw new IllegalStateException("订单数量无效，请人工核对");
            }
            reservations.add(new Reservation(UUID.fromString(balance.path("id").asText()).toString(), quantity));
        }
        // PostgreSQL UUID order matches the canonical UUID string order used here and by cancellation.
        reservations.sort(java.util.Comparator.comparing(Reservation::balanceId));
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        for (Reservation reservation : reservations) {
            if (fulfillment.reserve(reservation.balanceId(), reservation.quantity(), now) != 1) {
                throw new IllegalStateException("可用库存不足，无法预留");
            }
            fulfillment.recordReservation(tenantId, orderId, reservation.balanceId(), reservation.quantity());
        }
        return !reservations.isEmpty();
    }

    @Transactional
    public ObjectNode status(String username, String tenantId, String orderId) {
        authorize(username, tenantId);
        JsonNode order = object(fulfillment.findOrder(orderId, tenantId));
        if (order == null) {
            throw new FulfillmentFailures.Missing("订单不存在: " + orderId);
        }
        int status = order.path("status").asInt();
        ObjectNode body = objectMapper.createObjectNode();
        body.put("orderId", order.path("id").asText(orderId));
        body.put("orderNumber", order.path("orderNumber").asText(""));
        body.put("fulfillmentStage", statusName(status));
        body.put("isCompleted", status == 5 || status == 6);
        ArrayNode steps = body.putArray("steps");
        step(steps, "订单创建", "已完成", text(order, "createdAt"), "");
        if (status >= 2) {
            step(steps, "订单确认", "已完成", text(order, "updatedAt"), "");
        }
        if (status >= 3) {
            step(steps, "生产中", "进行中", null, "已创建生产订单");
        }
        if (status >= 4) {
            step(steps, "已发货", "已完成", null, "物流单号待更新");
        }
        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("success", true);
        envelope.set("data", body);
        return envelope;
    }

    public ObjectNode orderResponse(Result result) {
        ObjectNode body = objectMapper.createObjectNode();
        if (result.success) {
            body.put("success", true);
            body.put("message", result.message);
            body.put("orderId", result.orderId);
            body.put("orderNumber", result.orderNumber);
            body.set("actions", texts(result.actions));
            return body;
        }
        body.put("success", false);
        body.put("message", "订单确认失败");
        body.set("errors", texts(result.errors));
        return body;
    }

    public ObjectNode salesResponse(Result result) {
        ObjectNode data = objectMapper.createObjectNode();
        data.put("success", result.success);
        data.put("message", result.message);
        data.put("orderId", result.orderId);
        data.put("orderNumber", result.orderNumber);
        data.set("actions", texts(result.actions));
        data.set("errors", texts(result.errors));
        ObjectNode body = objectMapper.createObjectNode();
        body.put("success", true);
        body.set("data", data);
        body.put("message", result.message);
        body.putNull("errorCode");
        return body;
    }

    private List<Shortage> shortages(String orderId, String tenantId) {
        List<Shortage> shortages = new ArrayList<>();
        for (JsonNode item : array(fulfillment.findItems(orderId))) {
            String productId = item.path("productId").asText();
            int quantity = item.path("quantity").asInt();
            JsonNode balance = object(fulfillment.findBalance(productId, tenantId));
            if (balance != null && balance.path("matchingBalances").asInt() > 1) {
                throw new IllegalStateException("产品库存存在多条可见余额，请先确认仓库及共享库存口径");
            }
            int available = balance == null ? 0 : balance.path("onHand").asInt() - balance.path("reserved").asInt();
            if (balance == null || available < quantity) {
                shortages.add(new Shortage(
                        productId, item.path("productName").asText(""), quantity - available));
            }
        }
        return shortages;
    }

    private void step(ArrayNode steps, String name, String status, String completedAt, String remark) {
        ObjectNode step = steps.addObject();
        step.put("stepName", name);
        step.put("status", status);
        if (completedAt == null) {
            step.putNull("completedAt");
        } else {
            step.put("completedAt", completedAt);
        }
        step.put("remark", remark);
    }

    private ArrayNode texts(List<String> values) {
        ArrayNode array = objectMapper.createArrayNode();
        values.forEach(array::add);
        return array;
    }

    private JsonNode object(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            return node.isObject() ? node : null;
        } catch (Exception ex) {
            throw new IllegalStateException("fulfillment row is not json", ex);
        }
    }

    private JsonNode array(String json) {
        if (json == null || json.isBlank()) {
            return objectMapper.createArrayNode();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!node.isArray()) {
                throw new IllegalStateException("fulfillment items are not an array");
            }
            return node;
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("fulfillment items are not json", ex);
        }
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new FulfillmentFailures.AccessDenied();
        }
        try {
            UUID.fromString(tenantId);
        } catch (RuntimeException ex) {
            throw new FulfillmentFailures.AccessDenied();
        }
    }

    static String statusName(int status) {
        return switch (status) {
            case 0 -> "Draft";
            case 1 -> "PendingApproval";
            case 2 -> "Approved";
            case 3 -> "Processing";
            case 4 -> "Shipped";
            case 5 -> "Delivered";
            case 6 -> "Completed";
            case 7 -> "Cancelled";
            case 8 -> "Rejected";
            default -> Integer.toString(status);
        };
    }

    private static String text(JsonNode node, String name) {
        JsonNode value = node.get(name);
        if (value == null || value.isNull()) {
            return null;
        }
        return value.asText();
    }

    public static final class Result {

        private final String orderId;
        private boolean success;
        private String message = "";
        private String orderNumber = "";
        private final List<String> actions = new ArrayList<>();
        private final List<String> errors = new ArrayList<>();

        Result(String orderId) {
            this.orderId = orderId;
        }

        public boolean success() {
            return success;
        }

        public String message() {
            return message;
        }

        public String orderId() {
            return orderId;
        }

        public String orderNumber() {
            return orderNumber;
        }

        public List<String> actions() {
            return actions;
        }

        public List<String> errors() {
            return errors;
        }
    }

    private record Reservation(String balanceId, int quantity) {
    }

    private record Shortage(String productId, String productName, int shortage) {
    }
}
