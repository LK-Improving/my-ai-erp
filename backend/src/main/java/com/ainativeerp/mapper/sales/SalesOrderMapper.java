package com.ainativeerp.mapper.sales;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.ainativeerp.model.sales.entity.SalesOrderRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SalesOrderMapper {

    @Results(id = "salesOrderLine", value = {
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "orderNumber", property = "orderNumber"),
            @Result(column = "customerId", property = "customerId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "customerName", property = "customerName"),
            @Result(column = "orderDate", property = "orderDate"),
            @Result(column = "deliveryDate", property = "deliveryDate"),
            @Result(column = "status", property = "status"),
            @Result(column = "totalAmount", property = "totalAmount"),
            @Result(column = "discountAmount", property = "discountAmount"),
            @Result(column = "taxAmount", property = "taxAmount"),
            @Result(column = "netAmount", property = "netAmount"),
            @Result(column = "grossMargin", property = "grossMargin"),
            @Result(column = "salesPerson", property = "salesPerson"),
            @Result(column = "notes", property = "notes"),
            @Result(column = "tenantId", property = "tenantId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "productId", property = "productId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "productName", property = "productName"),
            @Result(column = "quantity", property = "quantity"),
            @Result(column = "unitPrice", property = "unitPrice"),
            @Result(column = "discount", property = "discount"),
            @Result(column = "lineTotal", property = "lineTotal")
    })
    @Select("""
            SELECT
                o."Id" AS id,
                o."OrderNumber" AS orderNumber,
                o."CustomerId" AS customerId,
                c."CustomerName" AS customerName,
                o."OrderDate" AS orderDate,
                o."DeliveryDate" AS deliveryDate,
                o."Status" AS status,
                o."TotalAmount" AS totalAmount,
                o."DiscountAmount" AS discountAmount,
                o."TaxAmount" AS taxAmount,
                o."NetAmount" AS netAmount,
                o."GrossMargin" AS grossMargin,
                o."SalesPerson" AS salesPerson,
                o."Notes" AS notes,
                o."TenantId" AS tenantId,
                i."ProductId" AS productId,
                i."ProductNameAtOrder" AS productName,
                i."Quantity" AS quantity,
                i."UnitPrice" AS unitPrice,
                i."Discount" AS discount,
                i."LineTotal" AS lineTotal
            FROM "SalesOrders" o
            LEFT JOIN "Customers" c
                ON c."Id" = o."CustomerId"
               AND c."TenantId" = o."TenantId"
               AND c."IsDeleted" = FALSE
            LEFT JOIN "SalesOrderItems" i
                ON i."SalesOrderId" = o."Id"
               AND i."TenantId" = o."TenantId"
               AND i."IsDeleted" = FALSE
            WHERE o."TenantId" = CAST(#{tenantId} AS uuid)
              AND o."IsDeleted" = FALSE
              AND (CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL OR o."OrderDate" >= CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp))
              AND (CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL OR o."OrderDate" <= CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp))
            ORDER BY o."OrderDate" DESC, o."Id", i."Id"
            """)
    List<SalesOrderRow> selectLines(
            @Param("tenantId") String tenantId,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate);

    @Results(value = {
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "orderNumber", property = "orderNumber"),
            @Result(column = "status", property = "status"),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "updatedAt", property = "updatedAt"),
            @Result(column = "tenantId", property = "tenantId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class)
    })
    @Select("""
            SELECT
                o."Id" AS id,
                o."OrderNumber" AS orderNumber,
                o."Status" AS status,
                o."CreatedAt" AS createdAt,
                o."UpdatedAt" AS updatedAt,
                o."TenantId" AS tenantId
            FROM "SalesOrders" o
            WHERE o."Id" = CAST(#{orderId} AS uuid)
              AND o."TenantId" = CAST(#{tenantId} AS uuid)
              AND o."IsDeleted" = FALSE
            """)
    SalesOrderRow selectFulfillment(@Param("tenantId") String tenantId, @Param("orderId") String orderId);

    @Select("""
            SELECT "CustomerName" FROM "Customers"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    String findCustomerName(@Param("id") String id);

    @Select("""
            <script>
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT "Id"::text AS "id", "ProductName" AS "name", "ProductCode" AS "code",
                    "Unit" AS "unit", "StandardPrice" AS "standardPrice", "CostPrice" AS "costPrice"
                FROM "Products"
                WHERE "IsDeleted" = FALSE AND "Id" IN
                <foreach collection="ids" item="id" open="(" separator="," close=")">
                    CAST(#{id} AS uuid)
                </foreach>
            ) row_data
            </script>
            """)
    String findProducts(@Param("ids") List<String> ids);

    @Insert("""
            INSERT INTO "SalesOrders" (
                "Id", "CreatedAt", "CreatedBy", "CustomerId", "DeliveryDate", "DiscountAmount",
                "GrossMargin", "IsDeleted", "NetAmount", "Notes", "OrderDate", "OrderNumber",
                "PaymentTerms", "SalesPerson", "ShippingAddress", "Status", "TaxAmount", "TenantId",
                "TotalAmount", "ReservationState")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, #{createdBy}, CAST(#{customerId} AS uuid),
                #{deliveryDate,jdbcType=TIMESTAMP}, #{discountAmount}, #{grossMargin}, FALSE, #{netAmount},
                #{notes}, #{orderDate,jdbcType=TIMESTAMP}, #{orderNumber}, #{paymentTerms}, #{salesPerson},
                #{shippingAddress}, #{status}, #{taxAmount}, CAST(#{tenantId} AS uuid), #{totalAmount}, 'NONE')
            """)
    int insertOrder(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("createdBy") String createdBy,
            @Param("customerId") String customerId,
            @Param("deliveryDate") LocalDateTime deliveryDate,
            @Param("discountAmount") BigDecimal discountAmount,
            @Param("grossMargin") BigDecimal grossMargin,
            @Param("netAmount") BigDecimal netAmount,
            @Param("notes") String notes,
            @Param("orderDate") LocalDateTime orderDate,
            @Param("orderNumber") String orderNumber,
            @Param("paymentTerms") String paymentTerms,
            @Param("salesPerson") String salesPerson,
            @Param("shippingAddress") String shippingAddress,
            @Param("status") int status,
            @Param("taxAmount") BigDecimal taxAmount,
            @Param("tenantId") String tenantId,
            @Param("totalAmount") BigDecimal totalAmount);

    @Insert("""
            INSERT INTO "SalesOrderItems" (
                "Id", "CostPrice", "CreatedAt", "CreatedBy", "Discount", "GrossMargin", "IsDeleted",
                "LineTotal", "Notes", "ProductId", "Quantity", "SalesOrderId", "TenantId", "UnitPrice",
                "ProductNameAtOrder", "ProductCodeAtOrder", "UnitAtOrder")
            VALUES (
                CAST(#{id} AS uuid), #{costPrice}, #{createdAt,jdbcType=TIMESTAMP}, #{createdBy}, #{discount},
                #{grossMargin}, FALSE, #{lineTotal}, #{notes}, CAST(#{productId} AS uuid), #{quantity},
                CAST(#{orderId} AS uuid), CAST(#{tenantId} AS uuid), #{unitPrice}, #{productName},
                #{productCode}, #{unit})
            """)
    int insertItem(
            @Param("id") String id,
            @Param("costPrice") BigDecimal costPrice,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("createdBy") String createdBy,
            @Param("discount") BigDecimal discount,
            @Param("grossMargin") BigDecimal grossMargin,
            @Param("lineTotal") BigDecimal lineTotal,
            @Param("notes") String notes,
            @Param("productId") String productId,
            @Param("quantity") int quantity,
            @Param("orderId") String orderId,
            @Param("tenantId") String tenantId,
            @Param("unitPrice") BigDecimal unitPrice,
            @Param("productName") String productName,
            @Param("productCode") String productCode,
            @Param("unit") String unit);

    @Select("""
            SELECT row_to_json(o)::text FROM (
                SELECT "OrderNumber" AS "number", "Status" AS "status", "ReservationState" AS "reservationState"
                FROM "SalesOrders" WHERE "Id" = CAST(#{id} AS uuid)
                  AND "TenantId" = CAST(#{tenantId} AS uuid) AND "IsDeleted" = FALSE
                FOR UPDATE
            ) o
            """)
    String lockForCancel(@Param("tenantId") String tenantId, @Param("id") String id);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(r) ORDER BY r."balanceId"::uuid), '[]'::jsonb)::text FROM (
                SELECT "BalanceId"::text AS "balanceId", "Quantity" AS "quantity"
                FROM "SalesOrderReservations" WHERE "TenantId" = CAST(#{tenantId} AS uuid)
                AND "OrderId" = CAST(#{id} AS uuid) ORDER BY "BalanceId"
            ) r
            """)
    String reservations(@Param("tenantId") String tenantId, @Param("id") String id);

    @Update("""
            UPDATE "InventoryBalances" SET "QuantityReserved" = "QuantityReserved" - #{quantity},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{balanceId} AS uuid) AND "IsDeleted" = FALSE
              AND ("TenantId" = CAST(#{tenantId} AS uuid) OR "TenantId" = '00000000-0000-0000-0000-000000000000'::uuid)
              AND "QuantityReserved" >= #{quantity}
            """)
    int release(@Param("tenantId") String tenantId, @Param("balanceId") String balanceId,
                @Param("quantity") int quantity, @Param("updatedAt") LocalDateTime updatedAt);

    @org.apache.ibatis.annotations.Delete("""
            DELETE FROM "SalesOrderReservations" WHERE "TenantId" = CAST(#{tenantId} AS uuid)
              AND "OrderId" = CAST(#{id} AS uuid)
            """)
    int deleteReservations(@Param("tenantId") String tenantId, @Param("id") String id);

    @Update("""
            UPDATE "SalesOrders" SET "Status" = 7, "ReservationState" = 'NONE',
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}, "UpdatedBy" = #{username}
            WHERE "Id" = CAST(#{id} AS uuid) AND "TenantId" = CAST(#{tenantId} AS uuid)
              AND "IsDeleted" = FALSE AND "Status" IN (0, 1, 2)
            """)
    int cancelOrder(@Param("tenantId") String tenantId, @Param("id") String id,
                    @Param("username") String username, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT "OrderNumber" FROM "SalesOrders"
            WHERE "Id" = CAST(#{id} AS uuid) AND "TenantId" = CAST(#{tenantId} AS uuid)
            """)
    String findOrderNumber(@Param("tenantId") String tenantId, @Param("id") String id);

    @Update("""
            UPDATE "SalesOrders"
            SET "Status" = #{status}, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}, "UpdatedBy" = 'system'
            WHERE "Id" = CAST(#{id} AS uuid) AND "TenantId" = CAST(#{tenantId} AS uuid)
              AND "IsDeleted" = FALSE AND "Status" IN (0, 1)
              AND "ReservationState" IS DISTINCT FROM 'RESERVED'
              AND NOT EXISTS (SELECT 1 FROM "SalesOrderReservations" r
                  WHERE r."TenantId" = "SalesOrders"."TenantId" AND r."OrderId" = "SalesOrders"."Id")
            """)
    int updateStatus(
            @Param("tenantId") String tenantId,
            @Param("id") String id,
            @Param("status") int status,
            @Param("updatedAt") LocalDateTime updatedAt);
}
