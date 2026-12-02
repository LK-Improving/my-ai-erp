package com.ainativeerp.mapper.masterdata;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.ainativeerp.mapper.sales.SalesSnapshotMapper;
import com.ainativeerp.model.masterdata.entity.CustomerRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("postgres & sales-pilot & master-data-pilot")
public interface CustomerMapper {

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "customerCode", property = "customerCode"),
            @Result(column = "customerName", property = "customerName"),
            @Result(column = "contactPerson", property = "contactPerson"),
            @Result(column = "contactPhone", property = "contactPhone"),
            @Result(column = "contactEmail", property = "contactEmail"),
            @Result(column = "level", property = "level"),
            @Result(column = "status", property = "status")
    })
    @Select("""
            SELECT
                "Id" AS id,
                "CustomerCode" AS customerCode,
                "CustomerName" AS customerName,
                "ContactPerson" AS contactPerson,
                "ContactPhone" AS contactPhone,
                "ContactEmail" AS contactEmail,
                "Level" AS level,
                "Status" AS status
            FROM "Customers"
            WHERE "IsDeleted" = FALSE
              AND (
                    #{keyword,jdbcType=VARCHAR} IS NULL
                    OR "CustomerName" LIKE #{keyword,jdbcType=VARCHAR} ESCAPE '\\'
                  )
            ORDER BY (SELECT 1)
            OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            """)
    List<CustomerRow> selectPage(
            @Param("keyword") String keyword,
            @Param("offset") long offset,
            @Param("limit") int limit);

    @Insert("""
            INSERT INTO "Customers" (
                "Id", "Address", "City", "ContactEmail", "ContactPerson", "ContactPhone", "Country",
                "CreatedAt", "CreditLimit", "CurrentBalance", "CustomerCode", "CustomerName", "Industry",
                "IsDeleted", "Level", "Province", "Status", "TenantId")
            VALUES (
                CAST(#{id} AS uuid), #{address,jdbcType=VARCHAR}, #{city,jdbcType=VARCHAR},
                #{contactEmail,jdbcType=VARCHAR}, #{contactPerson,jdbcType=VARCHAR}, #{contactPhone,jdbcType=VARCHAR},
                '中国', #{createdAt,jdbcType=TIMESTAMP}, #{creditLimit,jdbcType=NUMERIC}, 0, #{customerCode},
                #{customerName}, #{industry,jdbcType=VARCHAR}, FALSE, 3, #{province,jdbcType=VARCHAR}, 0,
                CAST(#{tenantId} AS uuid))
            """)
    int insertCustomer(
            @Param("id") String id,
            @Param("address") String address,
            @Param("city") String city,
            @Param("contactEmail") String contactEmail,
            @Param("contactPerson") String contactPerson,
            @Param("contactPhone") String contactPhone,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("creditLimit") BigDecimal creditLimit,
            @Param("customerCode") String customerCode,
            @Param("customerName") String customerName,
            @Param("industry") String industry,
            @Param("province") String province,
            @Param("tenantId") String tenantId);
}
