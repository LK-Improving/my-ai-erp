package com.ainativeerp.mapper.masterdata;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.ainativeerp.mapper.sales.SalesSnapshotMapper;
import com.ainativeerp.model.masterdata.entity.ProductRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("postgres & sales-pilot & master-data-pilot")
public interface ProductMapper {

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "productCode", property = "productCode"),
            @Result(column = "productName", property = "productName"),
            @Result(column = "category", property = "category"),
            @Result(column = "unit", property = "unit"),
            @Result(column = "standardPrice", property = "standardPrice"),
            @Result(column = "costPrice", property = "costPrice"),
            @Result(column = "isActive", property = "isActive")
    })
    @Select("""
            SELECT
                "Id" AS id,
                "ProductCode" AS productCode,
                "ProductName" AS productName,
                "Category" AS category,
                "Unit" AS unit,
                "StandardPrice" AS standardPrice,
                "CostPrice" AS costPrice,
                "IsActive" AS isActive
            FROM "Products"
            WHERE "IsDeleted" = FALSE
              AND (
                    #{keyword,jdbcType=VARCHAR} IS NULL
                    OR "ProductName" LIKE #{keyword,jdbcType=VARCHAR} ESCAPE '\\'
                    OR "ProductCode" LIKE #{keyword,jdbcType=VARCHAR} ESCAPE '\\'
                  )
            ORDER BY "ProductName"
            LIMIT 200
            """)
    List<ProductRow> selectList(@Param("keyword") String keyword);

    @Select("""
            SELECT COUNT(*)
            FROM "Products"
            WHERE "TenantId" = CAST(#{tenantId} AS uuid)
              AND "ProductCode" = #{productCode}
            """)
    long countByCode(@Param("tenantId") String tenantId, @Param("productCode") String productCode);

    @Insert("""
            INSERT INTO "Products" (
                "Id", "Brand", "Category", "CostPrice", "CreatedAt", "Description", "IsActive", "IsDeleted",
                "LeadTimeDays", "MinPrice", "ProductCode", "ProductName", "SafetyStockLevel", "Specifications",
                "StandardPrice", "TenantId", "Unit", "Weight")
            VALUES (
                CAST(#{id} AS uuid), #{brand,jdbcType=VARCHAR}, #{category,jdbcType=VARCHAR},
                #{costPrice,jdbcType=NUMERIC}, #{createdAt,jdbcType=TIMESTAMP}, #{description,jdbcType=VARCHAR},
                #{isActive}, FALSE, #{leadTimeDays}, #{minPrice,jdbcType=NUMERIC}, #{productCode}, #{productName},
                #{safetyStockLevel}, #{specifications,jdbcType=VARCHAR}, #{standardPrice,jdbcType=NUMERIC},
                CAST(#{tenantId} AS uuid), #{unit}, #{weight,jdbcType=NUMERIC})
            """)
    int insertProduct(
            @Param("id") String id,
            @Param("brand") String brand,
            @Param("category") String category,
            @Param("costPrice") BigDecimal costPrice,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("description") String description,
            @Param("isActive") boolean isActive,
            @Param("leadTimeDays") int leadTimeDays,
            @Param("minPrice") BigDecimal minPrice,
            @Param("productCode") String productCode,
            @Param("productName") String productName,
            @Param("safetyStockLevel") int safetyStockLevel,
            @Param("specifications") String specifications,
            @Param("standardPrice") BigDecimal standardPrice,
            @Param("tenantId") String tenantId,
            @Param("unit") String unit,
            @Param("weight") BigDecimal weight);
}
