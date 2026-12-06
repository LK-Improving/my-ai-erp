package com.ainativeerp.mapper.fulfillment;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface FulfillmentMapper {

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT "Id"::text AS "id", "OrderNumber" AS "orderNumber", "Status" AS "status",
                    "ReservationState" AS "reservationState",
                    to_char("CreatedAt", 'YYYY-MM-DD"T"HH24:MI:SS') AS "createdAt",
                    to_char("UpdatedAt", 'YYYY-MM-DD"T"HH24:MI:SS') AS "updatedAt"
                FROM "SalesOrders"
                WHERE "Id" = CAST(#{id} AS uuid) AND "TenantId" = CAST(#{tenantId} AS uuid)
                  AND "IsDeleted" = FALSE
                FOR UPDATE
            ) row_data
            """)
    String findOrder(@Param("id") String id, @Param("tenantId") String tenantId);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT i."ProductId"::text AS "productId", p."ProductName" AS "productName",
                    i."Quantity" AS "quantity"
                FROM "SalesOrderItems" i
                JOIN "Products" p ON p."Id" = i."ProductId" AND p."IsDeleted" = FALSE
                WHERE i."SalesOrderId" = CAST(#{orderId} AS uuid) AND i."IsDeleted" = FALSE
                ORDER BY i."ProductId", i."Id"
            ) row_data
            """)
    String findItems(@Param("orderId") String orderId);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT "Id"::text AS "id", "QuantityOnHand" AS "onHand", "QuantityReserved" AS "reserved",
                    COUNT(*) OVER () AS "matchingBalances"
                FROM "InventoryBalances"
                WHERE "ProductId" = CAST(#{productId} AS uuid)
                  AND "IsDeleted" = FALSE
                  AND ("TenantId" = CAST(#{tenantId} AS uuid)
                       OR "TenantId" = CAST('00000000-0000-0000-0000-000000000000' AS uuid))
                ORDER BY "Id"
                LIMIT 1
            ) row_data
            """)
    String findBalance(@Param("productId") String productId, @Param("tenantId") String tenantId);

    @Select("""
            SELECT "OrderNo" FROM "ProductionOrders"
            WHERE "ProductId" = CAST(#{productId} AS uuid) AND "Status" = 0 AND "IsDeleted" = FALSE
            ORDER BY "Id"
            LIMIT 1
            """)
    String findDraftProduction(@Param("productId") String productId);

    @Insert("""
            INSERT INTO "ProductionOrders" (
                "Id", "CompletedQuantity", "CreatedAt", "CreatedBy", "IsDeleted", "OrderNo",
                "PlannedQuantity", "ProductId", "Remark", "SalesOrderId", "StartDate", "Status", "WorkCenter")
            VALUES (
                CAST(#{id} AS uuid), 0, #{createdAt,jdbcType=TIMESTAMP}, 'system', FALSE, #{orderNo},
                #{plannedQuantity}, CAST(#{productId} AS uuid), '', NULL, #{startDate,jdbcType=TIMESTAMP}, 0, '')
            """)
    int insertProduction(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("orderNo") String orderNo,
            @Param("plannedQuantity") BigDecimal plannedQuantity,
            @Param("productId") String productId,
            @Param("startDate") LocalDateTime startDate);

    @Insert("""
            INSERT INTO "SalesOrderReservations" ("TenantId", "OrderId", "BalanceId", "Quantity")
            VALUES (CAST(#{tenantId} AS uuid), CAST(#{orderId} AS uuid), CAST(#{balanceId} AS uuid), #{quantity})
            ON CONFLICT ("TenantId", "OrderId", "BalanceId") DO UPDATE
                SET "Quantity" = "SalesOrderReservations"."Quantity" + EXCLUDED."Quantity"
            """)
    int recordReservation(@Param("tenantId") String tenantId, @Param("orderId") String orderId,
                          @Param("balanceId") String balanceId, @Param("quantity") int quantity);

    @Update("""
            UPDATE "SalesOrders" SET "ReservationState" = #{state}
            WHERE "Id" = CAST(#{id} AS uuid) AND "TenantId" = CAST(#{tenantId} AS uuid)
              AND "IsDeleted" = FALSE AND "Status" IN (0, 1)
            """)
    int markReservation(@Param("id") String id, @Param("tenantId") String tenantId, @Param("state") String state);

    @Update("""
            UPDATE "SalesOrders"
            SET "Status" = 2, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "TenantId" = CAST(#{tenantId} AS uuid)
              AND "IsDeleted" = FALSE AND "Status" IN (0, 1)
            """)
    int approveOrder(@Param("id") String id, @Param("tenantId") String tenantId,
                     @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "InventoryBalances"
            SET "QuantityReserved" = "QuantityReserved" + #{quantity},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid)
              AND "IsDeleted" = FALSE
              AND "QuantityOnHand" - "QuantityReserved" >= #{quantity}
            """)
    int reserve(@Param("id") String id, @Param("quantity") int quantity, @Param("updatedAt") LocalDateTime updatedAt);
}
