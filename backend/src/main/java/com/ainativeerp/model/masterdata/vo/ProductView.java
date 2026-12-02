package com.ainativeerp.model.masterdata.vo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.model.masterdata.entity.ProductRow;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * ProductDto。价格保持 BigDecimal，由 Jackson 写成 JSON 数字。
 */
public record ProductView(
        UUID id,
        String productCode,
        String productName,
        String category,
        String unit,
        BigDecimal standardPrice,
        BigDecimal costPrice,
        @JsonProperty("isActive") Boolean isActive) {

    public static ProductView from(ProductRow row) {
        return new ProductView(
                row.getId(),
                row.getProductCode(),
                row.getProductName(),
                row.getCategory(),
                row.getUnit(),
                row.getStandardPrice(),
                row.getCostPrice(),
                row.getIsActive());
    }

    public static List<ProductView> from(List<ProductRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<ProductView> views = new ArrayList<>(rows.size());
        for (ProductRow row : rows) {
            if (row != null) {
                views.add(from(row));
            }
        }
        return List.copyOf(views);
    }
}
