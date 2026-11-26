package com.ainativeerp.model.sales.vo;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.ainativeerp.model.sales.entity.SalesOrderRow;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;

@JsonSerialize(using = SalesOrderVO.OrderSerializer.class)
public record SalesOrderVO(
        UUID id,
        String orderNumber,
        UUID customerId,
        String customerName,
        LocalDateTime orderDate,
        LocalDateTime deliveryDate,
        String status,
        BigDecimal totalAmount,
        BigDecimal discountAmount,
        BigDecimal taxAmount,
        BigDecimal netAmount,
        BigDecimal grossMargin,
        String salesPerson,
        String notes,
        List<Item> items) {

    private static final String[] STATUS_NAMES = {
            "Draft",
            "PendingApproval",
            "Approved",
            "Processing",
            "Shipped",
            "Delivered",
            "Completed",
            "Cancelled",
            "Rejected"
    };

    private static final int APPROVED = 2;
    private static final int PROCESSING = 3;
    private static final int SHIPPED = 4;
    private static final int DELIVERED = 5;
    private static final int COMPLETED = 6;
    private static final int CANCELLED = 7;
    private static final int REJECTED = 8;

    public static List<SalesOrderVO> from(List<SalesOrderRow> lines, UUID tenantId) {
        if (lines == null || lines.isEmpty()) {
            return List.of();
        }
        Map<UUID, Draft> grouped = new LinkedHashMap<>();
        for (SalesOrderRow line : lines) {
            if (line == null || line.getId() == null) {
                throw new IllegalStateException("sales order id is missing");
            }
            if (line.getTenantId() == null || !tenantId.equals(line.getTenantId())) {
                continue;
            }
            Draft draft = grouped.computeIfAbsent(line.getId(), ignored -> Draft.from(line));
            if (line.getProductId() != null) {
                draft.items.add(Item.from(line));
            }
        }
        List<SalesOrderVO> orders = new ArrayList<>(grouped.size());
        for (Draft draft : grouped.values()) {
            orders.add(draft.build());
        }
        return List.copyOf(orders);
    }

    public static String statusName(int status) {
        if (status < 0 || status >= STATUS_NAMES.length) {
            throw new IllegalStateException("unknown order status");
        }
        return STATUS_NAMES[status];
    }

    public record Item(
            UUID productId,
            String productName,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal discount,
            BigDecimal lineTotal) {

        static Item from(SalesOrderRow line) {
            if (line.getQuantity() == null || line.getUnitPrice() == null || line.getDiscount() == null
                    || line.getLineTotal() == null) {
                throw new IllegalStateException("sales order item amount is missing");
            }
            return new Item(
                    line.getProductId(),
                    line.getProductName(),
                    line.getQuantity(),
                    line.getUnitPrice(),
                    line.getDiscount(),
                    line.getLineTotal());
        }
    }

    @JsonSerialize(using = FulfillmentSerializer.class)
    public record Fulfillment(
            UUID orderId,
            String orderNumber,
            String fulfillmentStage,
            boolean isCompleted,
            List<Step> steps) {

        public static Fulfillment from(SalesOrderRow row, UUID tenantId) {
            if (row == null || row.getId() == null || row.getTenantId() == null || !tenantId.equals(row.getTenantId())) {
                return null;
            }
            if (row.getStatus() == null) {
                throw new IllegalStateException("sales order status is missing");
            }
            int status = row.getStatus();
            boolean closed = status == CANCELLED || status == REJECTED;
            List<Step> steps = new ArrayList<>(4);
            steps.add(new Step("订单创建", "已完成", row.getCreatedAt(), ""));
            if (!closed && status >= APPROVED) {
                steps.add(new Step("订单确认", "已完成", row.getUpdatedAt(), ""));
            }
            if (!closed && status >= PROCESSING) {
                steps.add(new Step("生产中", "进行中", null, "已创建生产订单"));
            }
            if (status == SHIPPED || status == DELIVERED) {
                steps.add(new Step("已发货", "已完成", null, "物流单号待更新"));
            }
            boolean completed = status == DELIVERED || status == COMPLETED;
            return new Fulfillment(row.getId(), row.getOrderNumber(), statusName(status), completed, List.copyOf(steps));
        }
    }

    @JsonSerialize(using = FulfillmentEnvelopeSerializer.class)
    public record FulfillmentEnvelope(boolean success, String message, Fulfillment data) {

        public static FulfillmentEnvelope ok(Fulfillment data) {
            return new FulfillmentEnvelope(true, null, data);
        }
    }

    public record Step(String stepName, String status, LocalDateTime completedAt, String remark) {
    }

    private static final class Draft {
        private final UUID id;
        private final String orderNumber;
        private final UUID customerId;
        private final String customerName;
        private final LocalDateTime orderDate;
        private final LocalDateTime deliveryDate;
        private final String status;
        private final BigDecimal totalAmount;
        private final BigDecimal discountAmount;
        private final BigDecimal taxAmount;
        private final BigDecimal netAmount;
        private final BigDecimal grossMargin;
        private final String salesPerson;
        private final String notes;
        private final List<Item> items = new ArrayList<>();

        private Draft(
                UUID id,
                String orderNumber,
                UUID customerId,
                String customerName,
                LocalDateTime orderDate,
                LocalDateTime deliveryDate,
                String status,
                BigDecimal totalAmount,
                BigDecimal discountAmount,
                BigDecimal taxAmount,
                BigDecimal netAmount,
                BigDecimal grossMargin,
                String salesPerson,
                String notes) {
            this.id = id;
            this.orderNumber = orderNumber;
            this.customerId = customerId;
            this.customerName = customerName;
            this.orderDate = orderDate;
            this.deliveryDate = deliveryDate;
            this.status = status;
            this.totalAmount = totalAmount;
            this.discountAmount = discountAmount;
            this.taxAmount = taxAmount;
            this.netAmount = netAmount;
            this.grossMargin = grossMargin;
            this.salesPerson = salesPerson;
            this.notes = notes;
        }

        static Draft from(SalesOrderRow line) {
            if (line.getStatus() == null || line.getOrderDate() == null || line.getCustomerId() == null
                    || line.getTotalAmount() == null || line.getDiscountAmount() == null || line.getTaxAmount() == null
                    || line.getNetAmount() == null || line.getGrossMargin() == null) {
                throw new IllegalStateException("sales order amount is missing");
            }
            return new Draft(
                    line.getId(),
                    line.getOrderNumber(),
                    line.getCustomerId(),
                    line.getCustomerName(),
                    line.getOrderDate(),
                    line.getDeliveryDate(),
                    statusName(line.getStatus()),
                    line.getTotalAmount(),
                    line.getDiscountAmount(),
                    line.getTaxAmount(),
                    line.getNetAmount(),
                    line.getGrossMargin(),
                    line.getSalesPerson(),
                    line.getNotes());
        }

        SalesOrderVO build() {
            return new SalesOrderVO(
                    id,
                    orderNumber,
                    customerId,
                    customerName,
                    orderDate,
                    deliveryDate,
                    status,
                    totalAmount,
                    discountAmount,
                    taxAmount,
                    netAmount,
                    grossMargin,
                    salesPerson,
                    notes,
                    List.copyOf(items));
        }
    }

    public static final class OrderSerializer extends JsonSerializer<SalesOrderVO> {

        @Override
        public void serialize(SalesOrderVO value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
            gen.writeStartObject();
            gen.writeStringField("id", value.id().toString());
            writeText(gen, "orderNumber", value.orderNumber());
            gen.writeStringField("customerId", value.customerId().toString());
            writeText(gen, "customerName", value.customerName());
            writeDate(gen, "orderDate", value.orderDate());
            writeDate(gen, "deliveryDate", value.deliveryDate());
            gen.writeStringField("status", value.status());
            writeDecimal(gen, "totalAmount", value.totalAmount());
            writeDecimal(gen, "discountAmount", value.discountAmount());
            writeDecimal(gen, "taxAmount", value.taxAmount());
            writeDecimal(gen, "netAmount", value.netAmount());
            writeDecimal(gen, "grossMargin", value.grossMargin());
            writeText(gen, "salesPerson", value.salesPerson());
            writeText(gen, "notes", value.notes());
            gen.writeArrayFieldStart("items");
            for (Item item : value.items()) {
                gen.writeStartObject();
                gen.writeStringField("productId", item.productId().toString());
                writeText(gen, "productName", item.productName());
                gen.writeNumberField("quantity", item.quantity());
                writeDecimal(gen, "unitPrice", item.unitPrice());
                writeDecimal(gen, "discount", item.discount());
                writeDecimal(gen, "lineTotal", item.lineTotal());
                gen.writeEndObject();
            }
            gen.writeEndArray();
            gen.writeEndObject();
        }
    }

    public static final class FulfillmentEnvelopeSerializer extends JsonSerializer<FulfillmentEnvelope> {

        @Override
        public void serialize(FulfillmentEnvelope value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
            gen.writeStartObject();
            gen.writeBooleanField("success", value.success());
            writeText(gen, "message", value.message());
            gen.writeFieldName("data");
            new FulfillmentSerializer().serialize(value.data(), gen, serializers);
            gen.writeEndObject();
        }
    }

    public static final class FulfillmentSerializer extends JsonSerializer<Fulfillment> {

        @Override
        public void serialize(Fulfillment value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
            gen.writeStartObject();
            gen.writeStringField("orderId", value.orderId().toString());
            writeText(gen, "orderNumber", value.orderNumber());
            gen.writeStringField("fulfillmentStage", value.fulfillmentStage());
            gen.writeBooleanField("isCompleted", value.isCompleted());
            gen.writeArrayFieldStart("steps");
            for (Step step : value.steps()) {
                gen.writeStartObject();
                gen.writeStringField("stepName", step.stepName());
                gen.writeStringField("status", step.status());
                writeDate(gen, "completedAt", step.completedAt());
                gen.writeStringField("remark", step.remark() == null ? "" : step.remark());
                gen.writeEndObject();
            }
            gen.writeEndArray();
            gen.writeEndObject();
        }
    }

    private static final DateTimeFormatter SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private static void writeDecimal(JsonGenerator gen, String field, BigDecimal value) throws IOException {
        gen.writeFieldName(field);
        if (value == null) {
            gen.writeNull();
        } else {
            gen.writeString(value.setScale(2, RoundingMode.UNNECESSARY).toPlainString());
        }
    }

    private static void writeDate(JsonGenerator gen, String field, LocalDateTime value) throws IOException {
        if (value == null) {
            gen.writeNullField(field);
            return;
        }
        if (value.getNano() == 0) {
            gen.writeStringField(field, SECONDS.format(value));
            return;
        }
        String fraction = String.format(Locale.ROOT, "%09d", value.getNano()).replaceAll("0+$", "");
        gen.writeStringField(field, SECONDS.format(value) + "." + fraction);
    }

    private static void writeText(JsonGenerator gen, String field, String value) throws IOException {
        if (value == null) {
            gen.writeNullField(field);
        } else {
            gen.writeStringField(field, value);
        }
    }
}
