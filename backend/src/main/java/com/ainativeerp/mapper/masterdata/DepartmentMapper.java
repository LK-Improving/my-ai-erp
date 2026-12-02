package com.ainativeerp.mapper.masterdata;

import java.util.List;

import com.ainativeerp.mapper.sales.SalesSnapshotMapper;
import com.ainativeerp.model.masterdata.entity.DepartmentRow;
import com.ainativeerp.model.masterdata.entity.EmployeeRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("postgres & sales-pilot & master-data-pilot")
public interface DepartmentMapper {

    String COLUMNS = """
            "Id" AS id,
            "CreatedAt" AS createdAt,
            "CreatedBy" AS createdBy,
            "UpdatedAt" AS updatedAt,
            "UpdatedBy" AS updatedBy,
            "IsDeleted" AS isDeleted,
            "DepartmentCode" AS departmentCode,
            "DepartmentName" AS departmentName,
            "ParentDepartmentId" AS parentDepartmentId,
            "Manager" AS manager,
            "Phone" AS phone,
            "Level" AS level,
            "IsActive" AS isActive,
            "Remark" AS remark
            """;

    String FILTER = """
            WHERE (#{parentDepartmentId,jdbcType=VARCHAR} IS NULL
                   OR "ParentDepartmentId" = CAST(#{parentDepartmentId,jdbcType=VARCHAR} AS uuid))
              AND (#{isActive,jdbcType=BOOLEAN} IS NULL OR "IsActive" = #{isActive,jdbcType=BOOLEAN})
            """;

    @Select("SELECT COUNT(1) FROM \"Departments\" " + FILTER)
    long count(
            @Param("parentDepartmentId") String parentDepartmentId,
            @Param("isActive") Boolean isActive);

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "createdBy", property = "createdBy"),
            @Result(column = "updatedAt", property = "updatedAt"),
            @Result(column = "updatedBy", property = "updatedBy"),
            @Result(column = "isDeleted", property = "isDeleted"),
            @Result(column = "departmentCode", property = "departmentCode"),
            @Result(column = "departmentName", property = "departmentName"),
            @Result(column = "parentDepartmentId", property = "parentDepartmentId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "manager", property = "manager"),
            @Result(column = "phone", property = "phone"),
            @Result(column = "level", property = "level"),
            @Result(column = "isActive", property = "isActive"),
            @Result(column = "remark", property = "remark")
    })
    @Select("""
            SELECT
            """ + COLUMNS + """
            FROM "Departments"
            """ + FILTER + """
            ORDER BY "Level", "DepartmentCode"
            OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            """)
    List<DepartmentRow> selectPage(
            @Param("parentDepartmentId") String parentDepartmentId,
            @Param("isActive") Boolean isActive,
            @Param("offset") long offset,
            @Param("limit") int limit);

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "createdBy", property = "createdBy"),
            @Result(column = "updatedAt", property = "updatedAt"),
            @Result(column = "updatedBy", property = "updatedBy"),
            @Result(column = "isDeleted", property = "isDeleted"),
            @Result(column = "departmentCode", property = "departmentCode"),
            @Result(column = "departmentName", property = "departmentName"),
            @Result(column = "parentDepartmentId", property = "parentDepartmentId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "manager", property = "manager"),
            @Result(column = "phone", property = "phone"),
            @Result(column = "level", property = "level"),
            @Result(column = "isActive", property = "isActive"),
            @Result(column = "remark", property = "remark")
    })
    @Select("""
            SELECT
            """ + COLUMNS + """
            FROM "Departments"
            WHERE "Id" = CAST(#{id} AS uuid)
            LIMIT 1
            """)
    DepartmentRow selectById(@Param("id") String id);

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "createdBy", property = "createdBy"),
            @Result(column = "updatedAt", property = "updatedAt"),
            @Result(column = "updatedBy", property = "updatedBy"),
            @Result(column = "isDeleted", property = "isDeleted"),
            @Result(column = "departmentCode", property = "departmentCode"),
            @Result(column = "departmentName", property = "departmentName"),
            @Result(column = "parentDepartmentId", property = "parentDepartmentId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "manager", property = "manager"),
            @Result(column = "phone", property = "phone"),
            @Result(column = "level", property = "level"),
            @Result(column = "isActive", property = "isActive"),
            @Result(column = "remark", property = "remark")
    })
    @Select("""
            SELECT
            """ + COLUMNS + """
            FROM "Departments"
            WHERE "ParentDepartmentId" = CAST(#{id} AS uuid)
            ORDER BY "Level", "DepartmentCode"
            """)
    List<DepartmentRow> selectChildren(@Param("id") String id);

    /**
     * 员工沿用 EF 全局过滤器，排除已删除行。部门行本身不过滤。
     */
    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "employeeCode", property = "employeeCode"),
            @Result(column = "name", property = "name"),
            @Result(column = "departmentId", property = "departmentId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "isDeleted", property = "isDeleted")
    })
    @Select("""
            SELECT
                "Id" AS id,
                "EmployeeCode" AS employeeCode,
                "Name" AS name,
                "DepartmentId" AS departmentId,
                "IsDeleted" AS isDeleted
            FROM "Employees"
            WHERE "DepartmentId" = CAST(#{departmentId} AS uuid)
              AND "IsDeleted" = FALSE
            ORDER BY "EmployeeCode", "Id"
            """)
    List<EmployeeRow> selectEmployees(@Param("departmentId") String departmentId);
}
