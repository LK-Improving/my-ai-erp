package com.ainativeerp.model.masterdata.vo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.model.masterdata.entity.EmployeeRow;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 部门详情中的员工。只有这五个字段。
 */
public record EmployeeView(
        UUID id,
        String employeeCode,
        String name,
        UUID departmentId,
        @JsonProperty("isDeleted") Boolean isDeleted) {

    public static EmployeeView from(EmployeeRow row) {
        return new EmployeeView(
                row.getId(),
                row.getEmployeeCode(),
                row.getName(),
                row.getDepartmentId(),
                row.getIsDeleted());
    }

    public static List<EmployeeView> from(List<EmployeeRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<EmployeeView> views = new ArrayList<>(rows.size());
        for (EmployeeRow row : rows) {
            if (row != null) {
                views.add(from(row));
            }
        }
        return List.copyOf(views);
    }
}
