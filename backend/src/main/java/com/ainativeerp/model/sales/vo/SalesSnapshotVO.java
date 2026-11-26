package com.ainativeerp.model.sales.vo;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

import com.ainativeerp.model.sales.entity.SalesSnapshot;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonSerialize(using = SalesSnapshotVO.Serializer.class)
public record SalesSnapshotVO(
        UUID id,
        LocalDateTime statDate,
        int totalOrders,
        BigDecimal totalOrderAmount,
        int shippedOrders,
        int completedOrders,
        int totalCustomers,
        int newCustomers,
        String topProducts,
        String salesTrend,
        BigDecimal growthRate,
        LocalDateTime createdAt,
        String createdBy,
        LocalDateTime updatedAt,
        String updatedBy,
        @JsonProperty("isDeleted") boolean isDeleted) {

    public static SalesSnapshotVO from(SalesSnapshot row) {
        return new SalesSnapshotVO(
                row.getId(),
                row.getStatDate(),
                row.getTotalOrders(),
                row.getTotalOrderAmount(),
                row.getShippedOrders(),
                row.getCompletedOrders(),
                row.getTotalCustomers(),
                row.getNewCustomers(),
                row.getTopProducts(),
                row.getSalesTrend(),
                row.getGrowthRate(),
                row.getCreatedAt(),
                row.getCreatedBy(),
                row.getUpdatedAt(),
                row.getUpdatedBy(),
                row.getIsDeleted());
    }

    /**
     * 自己写字段：时间保留秒且不带时区；金额写成定点两位小数字符串，避免 JSON 数字被浏览器按双精度截断。
     */
    public static final class Serializer extends JsonSerializer<SalesSnapshotVO> {

        private static final DateTimeFormatter SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

        @Override
        public void serialize(SalesSnapshotVO value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
            gen.writeStartObject();
            gen.writeStringField("id", value.id().toString());
            writeDate(gen, "statDate", value.statDate());
            gen.writeNumberField("totalOrders", value.totalOrders());
            writeDecimal(gen, "totalOrderAmount", value.totalOrderAmount());
            gen.writeNumberField("shippedOrders", value.shippedOrders());
            gen.writeNumberField("completedOrders", value.completedOrders());
            gen.writeNumberField("totalCustomers", value.totalCustomers());
            gen.writeNumberField("newCustomers", value.newCustomers());
            writeText(gen, "topProducts", value.topProducts());
            writeText(gen, "salesTrend", value.salesTrend());
            writeDecimal(gen, "growthRate", value.growthRate());
            writeDate(gen, "createdAt", value.createdAt());
            writeText(gen, "createdBy", value.createdBy());
            writeDate(gen, "updatedAt", value.updatedAt());
            writeText(gen, "updatedBy", value.updatedBy());
            gen.writeBooleanField("isDeleted", value.isDeleted());
            gen.writeEndObject();
        }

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
}
