package com.ainativeerp.model.masterdata.vo;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.model.masterdata.entity.WarehouseRow;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 仓库标量。type 是库中的整数。
 */
public record WarehouseView(
        UUID id,
        LocalDateTime createdAt,
        String createdBy,
        LocalDateTime updatedAt,
        String updatedBy,
        @JsonProperty("isDeleted") Boolean isDeleted,
        String warehouseCode,
        String warehouseName,
        String address,
        String manager,
        String phone,
        Integer type,
        @JsonProperty("isActive") Boolean isActive) {

    public static WarehouseView from(WarehouseRow row) {
        return new WarehouseView(
                row.getId(),
                row.getCreatedAt(),
                row.getCreatedBy(),
                row.getUpdatedAt(),
                row.getUpdatedBy(),
                row.getIsDeleted(),
                row.getWarehouseCode(),
                row.getWarehouseName(),
                row.getAddress(),
                row.getManager(),
                row.getPhone(),
                row.getType(),
                row.getIsActive());
    }

    public static List<WarehouseView> from(List<WarehouseRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<WarehouseView> views = new ArrayList<>(rows.size());
        for (WarehouseRow row : rows) {
            if (row != null) {
                views.add(from(row));
            }
        }
        return List.copyOf(views);
    }
}
