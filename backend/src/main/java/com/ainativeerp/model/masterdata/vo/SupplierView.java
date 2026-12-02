package com.ainativeerp.model.masterdata.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.model.masterdata.entity.SupplierRow;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 供应商标量。level 与 status 保持库中的整数。
 */
public record SupplierView(
        UUID id,
        LocalDateTime createdAt,
        String createdBy,
        LocalDateTime updatedAt,
        String updatedBy,
        @JsonProperty("isDeleted") Boolean isDeleted,
        String supplierCode,
        String supplierName,
        String contactPerson,
        String contactPhone,
        String contactEmail,
        String address,
        String taxNumber,
        String bankAccount,
        String bankName,
        BigDecimal creditLimit,
        Integer paymentTerms,
        Integer level,
        Integer status) {

    public static SupplierView from(SupplierRow row) {
        return new SupplierView(
                row.getId(),
                row.getCreatedAt(),
                row.getCreatedBy(),
                row.getUpdatedAt(),
                row.getUpdatedBy(),
                row.getIsDeleted(),
                row.getSupplierCode(),
                row.getSupplierName(),
                row.getContactPerson(),
                row.getContactPhone(),
                row.getContactEmail(),
                row.getAddress(),
                row.getTaxNumber(),
                row.getBankAccount(),
                row.getBankName(),
                row.getCreditLimit(),
                row.getPaymentTerms(),
                row.getLevel(),
                row.getStatus());
    }

    public static List<SupplierView> from(List<SupplierRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<SupplierView> views = new ArrayList<>(rows.size());
        for (SupplierRow row : rows) {
            if (row != null) {
                views.add(from(row));
            }
        }
        return List.copyOf(views);
    }
}
