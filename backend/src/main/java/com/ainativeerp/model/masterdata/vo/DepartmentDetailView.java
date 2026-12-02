package com.ainativeerp.model.masterdata.vo;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.model.masterdata.entity.DepartmentRow;
import com.ainativeerp.model.masterdata.entity.EmployeeRow;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 部门详情。上级和下级只到标量，员工只到投影，不再往下展开。
 */
public record DepartmentDetailView(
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
        String remark,
        DepartmentView parentDepartment,
        List<DepartmentView> children,
        List<EmployeeView> employees) {

    public static DepartmentDetailView from(
            DepartmentRow row,
            DepartmentRow parent,
            List<DepartmentRow> children,
            List<EmployeeRow> employees) {
        return new DepartmentDetailView(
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
                row.getRemark(),
                parent == null ? null : DepartmentView.from(parent),
                DepartmentView.from(children),
                EmployeeView.from(employees));
    }
}
