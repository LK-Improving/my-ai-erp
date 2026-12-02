package com.ainativeerp.mapper.chat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

/**
 * 聊天与工具网关只读工具的数据查询。只读、不写库。
 * 租户隔离口径：
 * - SalesOrders / SalesOrderItems：严格按调用方 JWT TenantId 过滤；
 * - InventoryBalances / Products / Customers：按调用方 JWT TenantId 过滤，同时兼容历史/主数据写入的空 UUID（00000000-...）共享行，
 *   避免真实库余额行、共享产品和新建客户被滤空，且严格隔离不同真实租户的专属行（含关联表）；
 * - Suppliers / PurchaseOrders / Warehouses：表在 schema erp 中没有 TenantId 列，属于跨租户共享主数据/采购表。
 * 所有关联表均排除软删除行；空参数一律带 jdbcType，UUID 和整数用显式 CAST。
 */
@Mapper
@Profile("postgres & sales-pilot")
public interface ToolQueryMapper {

    @Select("""
            SELECT
                CAST(b."ProductId" AS text) AS "productId",
                p."ProductName" AS "productName",
                CAST(b."WarehouseId" AS text) AS "warehouseId",
                w."WarehouseName" AS "warehouseName",
                b."QuantityOnHand" AS "quantityOnHand",
                b."QuantityReserved" AS "quantityReserved",
                (b."QuantityOnHand" - b."QuantityReserved") AS "quantityAvailable",
                p."SafetyStockLevel" AS "safetyStockLevel"
            FROM erp."InventoryBalances" b
            JOIN erp."Products" p ON p."Id" = b."ProductId"
                AND p."IsDeleted" = FALSE
                AND (p."TenantId" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)
                     OR p."TenantId" = CAST('00000000-0000-0000-0000-000000000000' AS uuid))
            LEFT JOIN erp."Warehouses" w ON w."Id" = b."WarehouseId" AND w."IsDeleted" = FALSE
            WHERE b."IsDeleted" = FALSE
              AND (b."TenantId" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)
                   OR b."TenantId" = CAST('00000000-0000-0000-0000-000000000000' AS uuid))
              AND (#{productId,jdbcType=VARCHAR} IS NULL
                   OR b."ProductId" = CAST(#{productId,jdbcType=VARCHAR} AS uuid))
              AND (#{warehouseId,jdbcType=VARCHAR} IS NULL
                   OR b."WarehouseId" = CAST(#{warehouseId,jdbcType=VARCHAR} AS uuid))
              AND (#{lowStockOnly,jdbcType=BOOLEAN} = FALSE
                   OR (b."QuantityOnHand" - b."QuantityReserved") < p."SafetyStockLevel")
            ORDER BY p."ProductName"
            LIMIT #{limit}
            """)
    List<Map<String, Object>> inventory(
            @Param("tenantId") String tenantId,
            @Param("productId") String productId,
            @Param("warehouseId") String warehouseId,
            @Param("lowStockOnly") boolean lowStockOnly,
            @Param("limit") int limit);

    @Select("""
            SELECT
                CAST("Id" AS text) AS "customerId",
                "CustomerCode" AS "customerCode",
                "CustomerName" AS "customerName",
                "ContactPerson" AS "contactPerson",
                "ContactPhone" AS "contactPhone",
                "Level" AS "level",
                "Status" AS "status",
                "CreditLimit" AS "creditLimit",
                "CurrentBalance" AS "currentBalance"
            FROM erp."Customers"
            WHERE "IsDeleted" = FALSE
              AND ("TenantId" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)
                   OR "TenantId" = CAST('00000000-0000-0000-0000-000000000000' AS uuid))
              AND (#{keyword,jdbcType=VARCHAR} IS NULL
                   OR "CustomerName" LIKE CONCAT('%', #{keyword,jdbcType=VARCHAR}, '%'))
            ORDER BY "CustomerName"
            LIMIT #{limit}
            """)
    List<Map<String, Object>> customers(
            @Param("tenantId") String tenantId,
            @Param("keyword") String keyword,
            @Param("limit") int limit);

    @Select("""
            SELECT
                CAST("Id" AS text) AS "customerId",
                "CustomerCode" AS "customerCode",
                "CustomerName" AS "customerName",
                "ContactPerson" AS "contactPerson",
                "ContactPhone" AS "contactPhone",
                "Level" AS "level",
                "Status" AS "status",
                "CreditLimit" AS "creditLimit",
                "CurrentBalance" AS "currentBalance"
            FROM erp."Customers"
            WHERE "Id" = CAST(#{customerId,jdbcType=VARCHAR} AS uuid)
              AND ("TenantId" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)
                   OR "TenantId" = CAST('00000000-0000-0000-0000-000000000000' AS uuid))
              AND "IsDeleted" = FALSE
            """)
    Map<String, Object> customerById(
            @Param("tenantId") String tenantId, @Param("customerId") String customerId);

    @Select("""
            SELECT
                CAST("Id" AS text) AS "supplierId",
                "SupplierCode" AS "supplierCode",
                "SupplierName" AS "supplierName",
                "ContactPerson" AS "contactPerson",
                "ContactPhone" AS "contactPhone",
                "Level" AS "level",
                "Status" AS "status",
                "CreditLimit" AS "creditLimit",
                "PaymentTerms" AS "paymentTerms"
            FROM erp."Suppliers"
            WHERE "IsDeleted" = FALSE
              AND (#{keyword,jdbcType=VARCHAR} IS NULL
                   OR "SupplierName" LIKE CONCAT('%', #{keyword,jdbcType=VARCHAR}, '%'))
            ORDER BY "SupplierName"
            LIMIT #{limit}
            """)
    List<Map<String, Object>> suppliers(
            @Param("keyword") String keyword, @Param("limit") int limit);

    @Select("""
            SELECT
                CAST(o."Id" AS text) AS "orderId",
                o."OrderNumber" AS "orderNumber",
                c."CustomerName" AS "customerName",
                o."OrderDate" AS "orderDate",
                o."Status" AS "status",
                o."TotalAmount" AS "totalAmount",
                o."NetAmount" AS "netAmount",
                (SELECT COUNT(*)
                 FROM erp."SalesOrderItems" i
                 WHERE i."SalesOrderId" = o."Id"
                   AND i."TenantId" = o."TenantId"
                   AND i."IsDeleted" = FALSE) AS "itemCount"
            FROM erp."SalesOrders" o
            LEFT JOIN erp."Customers" c ON c."Id" = o."CustomerId"
                AND c."IsDeleted" = FALSE
                AND (c."TenantId" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)
                     OR c."TenantId" = CAST('00000000-0000-0000-0000-000000000000' AS uuid))
            WHERE o."IsDeleted" = FALSE
              AND o."TenantId" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)
              AND (#{customerId,jdbcType=VARCHAR} IS NULL
                   OR o."CustomerId" = CAST(#{customerId,jdbcType=VARCHAR} AS uuid))
              AND (#{customerName,jdbcType=VARCHAR} IS NULL
                   OR c."CustomerName" LIKE CONCAT('%', #{customerName,jdbcType=VARCHAR}, '%'))
              AND (#{status,jdbcType=INTEGER} IS NULL
                   OR o."Status" = #{status,jdbcType=INTEGER})
              AND (CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL
                   OR o."OrderDate" >= CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp))
              AND (CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL
                   OR o."OrderDate" <= CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp))
            ORDER BY o."OrderDate" DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> salesOrders(
            @Param("tenantId") String tenantId,
            @Param("customerId") String customerId,
            @Param("customerName") String customerName,
            @Param("status") Integer status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("limit") int limit);

    @Select("""
            SELECT
                CAST(o."Id" AS text) AS "orderId",
                o."OrderNo" AS "orderNo",
                s."SupplierName" AS "supplierName",
                o."OrderDate" AS "orderDate",
                o."Status" AS "status",
                o."TotalAmount" AS "totalAmount",
                o."FinalAmount" AS "finalAmount"
            FROM erp."PurchaseOrders" o
            LEFT JOIN erp."Suppliers" s ON s."Id" = o."SupplierId" AND s."IsDeleted" = FALSE
            WHERE o."IsDeleted" = FALSE
              AND (#{supplierId,jdbcType=VARCHAR} IS NULL
                   OR o."SupplierId" = CAST(#{supplierId,jdbcType=VARCHAR} AS uuid))
              AND (#{supplierName,jdbcType=VARCHAR} IS NULL
                   OR s."SupplierName" LIKE CONCAT('%', #{supplierName,jdbcType=VARCHAR}, '%'))
              AND (#{status,jdbcType=INTEGER} IS NULL
                   OR o."Status" = #{status,jdbcType=INTEGER})
              AND (CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL
                   OR o."OrderDate" >= CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp))
              AND (CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL
                   OR o."OrderDate" <= CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp))
            ORDER BY o."OrderDate" DESC
            LIMIT #{limit}
            """)
    List<Map<String, Object>> purchaseOrders(
            @Param("supplierId") String supplierId,
            @Param("supplierName") String supplierName,
            @Param("status") Integer status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("limit") int limit);
}
