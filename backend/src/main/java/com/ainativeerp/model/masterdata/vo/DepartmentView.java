package com.ainativeerp.model.masterdata.vo;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.model.masterdata.entity.DepartmentRow;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 部门标量。不含上级、下级和员工，避免列表和子节点递归。
 */
public record DepartmentView(
        UUID id,
        LocalDateTime createdAt,
        String createdBy,
        LocalDateTime updatedAt,
        String updatedBy,
        @JsonProperty("isDeleted") Boolean isDeleted,
        String departmentCode,
        String departmentName,
        UUID parentDepartmentId,
        String manager,
        String phone,
        Integer level,
        @JsonProperty("isActive") Boolean isActive,
        String remark) {

    public static DepartmentView from(DepartmentRow row) {
        return new DepartmentView(
                row.getId(),
                row.getCreatedAt(),
                row.getCreatedBy(),
                row.getUpdatedAt(),
                row.getUpdatedBy(),
                row.getIsDeleted(),
                row.getDepartmentCode(),
                row.getDepartmentName(),
                row.getParentDepartmentId(),
                row.getManager(),
                row.getPhone(),
                row.getLevel(),
                row.getIsActive(),
                row.getRemark());
    }

    public static List<DepartmentView> from(List<DepartmentRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<DepartmentView> views = new ArrayList<>(rows.size());
        for (DepartmentRow row : rows) {
            if (row != null) {
                views.add(from(row));
            }
        }
        return List.copyOf(views);
    }
}
