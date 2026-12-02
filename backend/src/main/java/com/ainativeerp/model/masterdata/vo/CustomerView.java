package com.ainativeerp.model.masterdata.vo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.model.masterdata.entity.CustomerRow;

/**
 * CustomerDto。level 与 status 是枚举名；未知整数用十进制字符串。
 */
public record CustomerView(
        UUID id,
        String customerCode,
        String customerName,
        String contactPerson,
        String contactPhone,
        String contactEmail,
        String level,
        String status) {

    public static CustomerView from(CustomerRow row) {
        return new CustomerView(
                row.getId(),
                row.getCustomerCode(),
                row.getCustomerName(),
                row.getContactPerson(),
                row.getContactPhone(),
                row.getContactEmail(),
                levelName(row.getLevel()),
                statusName(row.getStatus()));
    }

    public static List<CustomerView> from(List<CustomerRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<CustomerView> views = new ArrayList<>(rows.size());
        for (CustomerRow row : rows) {
            if (row != null) {
                views.add(from(row));
            }
        }
        return List.copyOf(views);
    }

    public static String levelName(Integer value) {
        if (value == null) {
            return null;
        }
        return switch (value) {
            case 0 -> "VIP";
            case 1 -> "Gold";
            case 2 -> "Silver";
            case 3 -> "Standard";
            default -> Integer.toString(value);
        };
    }

    public static String statusName(Integer value) {
        if (value == null) {
            return null;
        }
        return switch (value) {
            case 0 -> "Active";
            case 1 -> "Inactive";
            case 2 -> "Blacklisted";
            default -> Integer.toString(value);
        };
    }
}
