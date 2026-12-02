package com.ainativeerp.mapper.masterdata;

import java.util.List;

import com.ainativeerp.mapper.sales.SalesSnapshotMapper;
import com.ainativeerp.model.masterdata.entity.SupplierRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("postgres & sales-pilot & master-data-pilot")
public interface SupplierMapper {

    String COLUMNS = """
            "Id" AS id,
            "CreatedAt" AS createdAt,
            "CreatedBy" AS createdBy,
            "UpdatedAt" AS updatedAt,
            "UpdatedBy" AS updatedBy,
            "IsDeleted" AS isDeleted,
            "SupplierCode" AS supplierCode,
            "SupplierName" AS supplierName,
            "ContactPerson" AS contactPerson,
            "ContactPhone" AS contactPhone,
            "ContactEmail" AS contactEmail,
            "Address" AS address,
            "TaxNumber" AS taxNumber,
            "BankAccount" AS bankAccount,
            "BankName" AS bankName,
            "CreditLimit" AS creditLimit,
            "PaymentTerms" AS paymentTerms,
            "Level" AS level,
            "Status" AS status
            """;

    String FILTER = """
            WHERE "IsDeleted" = FALSE
              AND (
                    #{keyword,jdbcType=VARCHAR} IS NULL
                    OR "SupplierName" LIKE #{keyword,jdbcType=VARCHAR} ESCAPE '\\'
                    OR "SupplierCode" LIKE #{keyword,jdbcType=VARCHAR} ESCAPE '\\'
                    OR "ContactPerson" LIKE #{keyword,jdbcType=VARCHAR} ESCAPE '\\'
                  )
              AND (#{level,jdbcType=INTEGER} IS NULL OR "Level" = #{level,jdbcType=INTEGER})
              AND (#{status,jdbcType=INTEGER} IS NULL OR "Status" = #{status,jdbcType=INTEGER})
            """;

    @Select("SELECT COUNT(1) FROM \"Suppliers\" " + FILTER)
    long count(
            @Param("keyword") String keyword,
            @Param("level") Integer level,
            @Param("status") Integer status);

    @Results(id = "supplier", value = {
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "createdBy", property = "createdBy"),
            @Result(column = "updatedAt", property = "updatedAt"),
            @Result(column = "updatedBy", property = "updatedBy"),
            @Result(column = "isDeleted", property = "isDeleted"),
            @Result(column = "supplierCode", property = "supplierCode"),
            @Result(column = "supplierName", property = "supplierName"),
            @Result(column = "contactPerson", property = "contactPerson"),
            @Result(column = "contactPhone", property = "contactPhone"),
            @Result(column = "contactEmail", property = "contactEmail"),
            @Result(column = "address", property = "address"),
            @Result(column = "taxNumber", property = "taxNumber"),
            @Result(column = "bankAccount", property = "bankAccount"),
            @Result(column = "bankName", property = "bankName"),
            @Result(column = "creditLimit", property = "creditLimit"),
            @Result(column = "paymentTerms", property = "paymentTerms"),
            @Result(column = "level", property = "level"),
            @Result(column = "status", property = "status")
    })
    @Select("""
            SELECT
            """ + COLUMNS + """
            FROM "Suppliers"
            """ + FILTER + """
            ORDER BY "CreatedAt" DESC
            OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            """)
    List<SupplierRow> selectPage(
            @Param("keyword") String keyword,
            @Param("level") Integer level,
            @Param("status") Integer status,
            @Param("offset") long offset,
            @Param("limit") int limit);

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "createdBy", property = "createdBy"),
            @Result(column = "updatedAt", property = "updatedAt"),
            @Result(column = "updatedBy", property = "updatedBy"),
            @Result(column = "isDeleted", property = "isDeleted"),
            @Result(column = "supplierCode", property = "supplierCode"),
            @Result(column = "supplierName", property = "supplierName"),
            @Result(column = "contactPerson", property = "contactPerson"),
            @Result(column = "contactPhone", property = "contactPhone"),
            @Result(column = "contactEmail", property = "contactEmail"),
            @Result(column = "address", property = "address"),
            @Result(column = "taxNumber", property = "taxNumber"),
            @Result(column = "bankAccount", property = "bankAccount"),
            @Result(column = "bankName", property = "bankName"),
            @Result(column = "creditLimit", property = "creditLimit"),
            @Result(column = "paymentTerms", property = "paymentTerms"),
            @Result(column = "level", property = "level"),
            @Result(column = "status", property = "status")
    })
    @Select("""
            SELECT
            """ + COLUMNS + """
            FROM "Suppliers"
            WHERE "Id" = CAST(#{id} AS uuid)
              AND "IsDeleted" = FALSE
            LIMIT 1
            """)
    SupplierRow selectById(@Param("id") String id);

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "createdBy", property = "createdBy"),
            @Result(column = "updatedAt", property = "updatedAt"),
            @Result(column = "updatedBy", property = "updatedBy"),
            @Result(column = "isDeleted", property = "isDeleted"),
            @Result(column = "supplierCode", property = "supplierCode"),
            @Result(column = "supplierName", property = "supplierName"),
            @Result(column = "contactPerson", property = "contactPerson"),
            @Result(column = "contactPhone", property = "contactPhone"),
            @Result(column = "contactEmail", property = "contactEmail"),
            @Result(column = "address", property = "address"),
            @Result(column = "taxNumber", property = "taxNumber"),
            @Result(column = "bankAccount", property = "bankAccount"),
            @Result(column = "bankName", property = "bankName"),
            @Result(column = "creditLimit", property = "creditLimit"),
            @Result(column = "paymentTerms", property = "paymentTerms"),
            @Result(column = "level", property = "level"),
            @Result(column = "status", property = "status")
    })
    @Select("""
            SELECT
            """ + COLUMNS + """
            FROM "Suppliers"
            WHERE "SupplierCode" = #{code,jdbcType=VARCHAR}
              AND "IsDeleted" = FALSE
            ORDER BY "CreatedAt" DESC
            LIMIT 1
            """)
    SupplierRow selectByCode(@Param("code") String code);
}
