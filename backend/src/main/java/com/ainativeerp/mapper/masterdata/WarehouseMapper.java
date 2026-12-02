package com.ainativeerp.mapper.masterdata;

import java.util.List;

import com.ainativeerp.mapper.sales.SalesSnapshotMapper;
import com.ainativeerp.model.masterdata.entity.WarehouseRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("postgres & sales-pilot & master-data-pilot")
public interface WarehouseMapper {

    String COLUMNS = """
            "Id" AS id,
            "CreatedAt" AS createdAt,
            "CreatedBy" AS createdBy,
            "UpdatedAt" AS updatedAt,
            "UpdatedBy" AS updatedBy,
            "IsDeleted" AS isDeleted,
            "WarehouseCode" AS warehouseCode,
            "WarehouseName" AS warehouseName,
            "Address" AS address,
            "Manager" AS manager,
            "Phone" AS phone,
            "Type" AS type,
            "IsActive" AS isActive
            """;

    String FILTER = """
            WHERE "IsDeleted" = FALSE
              AND (
                    #{keyword,jdbcType=VARCHAR} IS NULL
                    OR "WarehouseName" LIKE #{keyword,jdbcType=VARCHAR} ESCAPE '\\'
                    OR "WarehouseCode" LIKE #{keyword,jdbcType=VARCHAR} ESCAPE '\\'
                  )
              AND (#{type,jdbcType=INTEGER} IS NULL OR "Type" = #{type,jdbcType=INTEGER})
              AND (#{isActive,jdbcType=BOOLEAN} IS NULL OR "IsActive" = #{isActive,jdbcType=BOOLEAN})
            """;

    @Select("SELECT COUNT(1) FROM \"Warehouses\" " + FILTER)
    long count(
            @Param("keyword") String keyword,
            @Param("type") Integer type,
            @Param("isActive") Boolean isActive);

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "createdBy", property = "createdBy"),
            @Result(column = "updatedAt", property = "updatedAt"),
            @Result(column = "updatedBy", property = "updatedBy"),
            @Result(column = "isDeleted", property = "isDeleted"),
            @Result(column = "warehouseCode", property = "warehouseCode"),
            @Result(column = "warehouseName", property = "warehouseName"),
            @Result(column = "address", property = "address"),
            @Result(column = "manager", property = "manager"),
            @Result(column = "phone", property = "phone"),
            @Result(column = "type", property = "type"),
            @Result(column = "isActive", property = "isActive")
    })
    @Select("""
            SELECT
            """ + COLUMNS + """
            FROM "Warehouses"
            """ + FILTER + """
            ORDER BY "CreatedAt" DESC
            OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            """)
    List<WarehouseRow> selectPage(
            @Param("keyword") String keyword,
            @Param("type") Integer type,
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
            @Result(column = "warehouseCode", property = "warehouseCode"),
            @Result(column = "warehouseName", property = "warehouseName"),
            @Result(column = "address", property = "address"),
            @Result(column = "manager", property = "manager"),
            @Result(column = "phone", property = "phone"),
            @Result(column = "type", property = "type"),
            @Result(column = "isActive", property = "isActive")
    })
    @Select("""
            SELECT
            """ + COLUMNS + """
            FROM "Warehouses"
            WHERE "Id" = CAST(#{id} AS uuid)
              AND "IsDeleted" = FALSE
            LIMIT 1
            """)
    WarehouseRow selectById(@Param("id") String id);
}
