package com.ainativeerp.mapper.inventory;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface InventoryMapper {

    @Insert("""
            INSERT INTO "Warehouses" (
                "Id", "Address", "CreatedAt", "IsActive", "IsDeleted", "Manager", "Phone", "Type",
                "WarehouseCode", "WarehouseName")
            VALUES (
                CAST(#{id} AS uuid), COALESCE(#{address}, ''), #{createdAt,jdbcType=TIMESTAMP}, #{active},
                FALSE, COALESCE(#{manager}, ''), COALESCE(#{phone}, ''), #{type}, #{warehouseCode},
                #{warehouseName})
            """)
    int insertWarehouse(
            @Param("id") String id,
            @Param("address") String address,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("active") boolean active,
            @Param("manager") String manager,
            @Param("phone") String phone,
            @Param("type") int type,
            @Param("warehouseCode") String warehouseCode,
            @Param("warehouseName") String warehouseName);

    @Update("""
            UPDATE "Warehouses"
            SET "WarehouseName" = COALESCE(#{warehouseName}, "WarehouseName"),
                "Address" = COALESCE(#{address}, "Address"),
                "Manager" = COALESCE(#{manager}, "Manager"),
                "Phone" = COALESCE(#{phone}, "Phone"),
                "Type" = #{type},
                "IsActive" = #{active},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    int updateWarehouse(
            @Param("id") String id,
            @Param("warehouseName") String warehouseName,
            @Param("address") String address,
            @Param("manager") String manager,
            @Param("phone") String phone,
            @Param("type") int type,
            @Param("active") boolean active,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "Warehouses"
            SET "IsDeleted" = TRUE, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    int deleteWarehouse(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT "Id" AS "id", "WarehouseCode" AS "warehouseCode", "WarehouseName" AS "warehouseName",
                    "Address" AS "address", "Manager" AS "manager", "Phone" AS "phone",
                    "Type" AS "type", "IsActive" AS "isActive"
                FROM "Warehouses"
                WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findWarehouse(@Param("id") String id);

    @Insert("""
            INSERT INTO "InventoryTransactions" (
                "Id", "CreatedAt", "IsDeleted", "Operator", "ProductId", "Quantity", "ReferenceNo",
                "ReferenceType", "Remark", "TransactionDate", "TransactionNo", "Type", "UnitCost", "WarehouseId")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, FALSE, #{operator},
                CAST(#{productId} AS uuid), #{quantity,jdbcType=NUMERIC}, COALESCE(#{referenceNo}, ''),
                COALESCE(#{referenceType}, ''), COALESCE(#{remark}, ''), #{transactionDate,jdbcType=TIMESTAMP},
                #{transactionNo}, #{type}, #{unitCost,jdbcType=NUMERIC},
                CAST(NULLIF(#{warehouseId,jdbcType=VARCHAR}, '') AS uuid))
            """)
    int insertTransaction(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("operator") String operator,
            @Param("productId") String productId,
            @Param("quantity") BigDecimal quantity,
            @Param("referenceNo") String referenceNo,
            @Param("referenceType") String referenceType,
            @Param("remark") String remark,
            @Param("transactionDate") LocalDateTime transactionDate,
            @Param("transactionNo") String transactionNo,
            @Param("type") int type,
            @Param("unitCost") BigDecimal unitCost,
            @Param("warehouseId") String warehouseId);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT t."Id" AS "id", t."TransactionNo" AS "transactionNo", t."ProductId" AS "productId",
                    p."ProductName" AS "productName", t."WarehouseId" AS "warehouseId",
                    w."WarehouseName" AS "warehouseName", t."Type" AS "type", t."Quantity" AS "quantity",
                    t."UnitCost" AS "unitCost", t."ReferenceType" AS "referenceType",
                    t."ReferenceNo" AS "referenceNo",
                    to_char(t."TransactionDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "transactionDate",
                    t."Operator" AS "operator", t."Remark" AS "remark"
                FROM "InventoryTransactions" t
                LEFT JOIN "Products" p ON p."Id" = t."ProductId"
                LEFT JOIN "Warehouses" w ON w."Id" = t."WarehouseId"
                WHERE t."Id" = CAST(#{id} AS uuid) AND t."IsDeleted" = FALSE
            ) row_data
            """)
    String findTransaction(@Param("id") String id);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT "Id" AS "id", "QuantityOnHand" AS "quantityOnHand"
                FROM "InventoryBalances"
                WHERE "ProductId" = CAST(#{productId} AS uuid)
                  AND "WarehouseId" = CAST(#{warehouseId} AS uuid)
                  AND "IsDeleted" = FALSE
                ORDER BY "CreatedAt", "Id"
                LIMIT 1
            ) row_data
            """)
    String findBalance(@Param("productId") String productId, @Param("warehouseId") String warehouseId);

    @Insert("""
            INSERT INTO "InventoryBalances" (
                "Id", "CreatedAt", "IsDeleted", "LastUpdated", "ProductId", "QuantityOnHand",
                "QuantityReserved", "TenantId", "WarehouseId")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, FALSE, #{lastUpdated,jdbcType=TIMESTAMP},
                CAST(#{productId} AS uuid), #{quantityOnHand}, 0,
                '00000000-0000-0000-0000-000000000000', CAST(#{warehouseId} AS uuid))
            """)
    int insertBalance(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("lastUpdated") LocalDateTime lastUpdated,
            @Param("productId") String productId,
            @Param("quantityOnHand") int quantityOnHand,
            @Param("warehouseId") String warehouseId);

    @Update("""
            UPDATE "InventoryBalances"
            SET "QuantityOnHand" = "QuantityOnHand" + #{delta},
                "LastUpdated" = #{updatedAt,jdbcType=TIMESTAMP},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid)
              AND "IsDeleted" = FALSE
              AND "QuantityOnHand" = #{expected}
              AND "QuantityOnHand" + #{delta} >= 0
              AND (#{delta} >= 0 OR "QuantityOnHand" + #{delta} >= "QuantityReserved")
            """)
    int addOnHand(
            @Param("id") String id,
            @Param("delta") int delta,
            @Param("expected") int expected,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Insert("""
            INSERT INTO "InventoryMovements" (
                "Id", "CreatedAt", "FromWarehouseId", "IsDeleted", "MovementDate", "MovementNo", "Operator",
                "Remark", "Status", "ToWarehouseId")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, CAST(#{fromWarehouseId} AS uuid), FALSE,
                #{movementDate,jdbcType=TIMESTAMP}, #{movementNo}, #{operator}, COALESCE(#{remark}, ''), 0,
                CAST(#{toWarehouseId} AS uuid))
            """)
    int insertMovement(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("fromWarehouseId") String fromWarehouseId,
            @Param("movementDate") LocalDateTime movementDate,
            @Param("movementNo") String movementNo,
            @Param("operator") String operator,
            @Param("remark") String remark,
            @Param("toWarehouseId") String toWarehouseId);

    @Insert("""
            INSERT INTO "InventoryMovementItems" (
                "Id", "CreatedAt", "IsDeleted", "MovementId", "ProductId", "Quantity")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, FALSE, CAST(#{movementId} AS uuid),
                CAST(#{productId} AS uuid), #{quantity,jdbcType=NUMERIC})
            """)
    int insertMovementItem(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("movementId") String movementId,
            @Param("productId") String productId,
            @Param("quantity") BigDecimal quantity);

    @Select("""
            SELECT "Status" FROM "InventoryMovements"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer movementStatus(@Param("id") String id);

    @Update("""
            UPDATE "InventoryMovements"
            SET "Status" = 1, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 0
            """)
    int shipMovement(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "InventoryMovements"
            SET "Status" = 2, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 1
            """)
    int completeMovement(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "InventoryMovements"
            SET "Status" = 3, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = #{expected} AND "Status" <> 2
            """)
    int cancelMovement(
            @Param("id") String id, @Param("expected") int expected, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT m."Id" AS "id", m."MovementNo" AS "movementNo",
                    m."FromWarehouseId" AS "fromWarehouseId", fw."WarehouseName" AS "fromWarehouseName",
                    m."ToWarehouseId" AS "toWarehouseId", tw."WarehouseName" AS "toWarehouseName",
                    to_char(m."MovementDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "movementDate",
                    m."Status" AS "status", m."Operator" AS "operator", m."Remark" AS "remark"
                FROM "InventoryMovements" m
                LEFT JOIN "Warehouses" fw ON fw."Id" = m."FromWarehouseId"
                LEFT JOIN "Warehouses" tw ON tw."Id" = m."ToWarehouseId"
                WHERE m."Id" = CAST(#{id} AS uuid) AND m."IsDeleted" = FALSE
            ) row_data
            """)
    String findMovement(@Param("id") String id);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT "Id" AS "id", "ProductId" AS "productId", "Quantity" AS "quantity"
                FROM "InventoryMovementItems"
                WHERE "MovementId" = CAST(#{movementId} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findMovementItems(@Param("movementId") String movementId);

    @Select("""
            SELECT COUNT(1) FROM "InventoryMovements" m
            WHERE m."IsDeleted" = FALSE
              AND (CAST(#{fromWarehouseId,jdbcType=VARCHAR} AS varchar) IS NULL
                   OR m."FromWarehouseId" = CAST(#{fromWarehouseId,jdbcType=VARCHAR} AS uuid))
              AND (CAST(#{toWarehouseId,jdbcType=VARCHAR} AS varchar) IS NULL
                   OR m."ToWarehouseId" = CAST(#{toWarehouseId,jdbcType=VARCHAR} AS uuid))
              AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR m."Status" = #{status,jdbcType=INTEGER})
            """)
    long countMovements(
            @Param("fromWarehouseId") String fromWarehouseId,
            @Param("toWarehouseId") String toWarehouseId,
            @Param("status") Integer status);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."movementDate" DESC), '[]'::jsonb)::text
            FROM (
                SELECT m."Id" AS "id", m."MovementNo" AS "movementNo",
                    m."FromWarehouseId" AS "fromWarehouseId", m."ToWarehouseId" AS "toWarehouseId",
                    to_char(m."MovementDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "movementDate",
                    m."Status" AS "status"
                FROM "InventoryMovements" m
                WHERE m."IsDeleted" = FALSE
                  AND (CAST(#{fromWarehouseId,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR m."FromWarehouseId" = CAST(#{fromWarehouseId,jdbcType=VARCHAR} AS uuid))
                  AND (CAST(#{toWarehouseId,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR m."ToWarehouseId" = CAST(#{toWarehouseId,jdbcType=VARCHAR} AS uuid))
                  AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR m."Status" = #{status,jdbcType=INTEGER})
                ORDER BY m."MovementDate" DESC, m."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectMovements(
            @Param("fromWarehouseId") String fromWarehouseId,
            @Param("toWarehouseId") String toWarehouseId,
            @Param("status") Integer status,
            @Param("offset") long offset,
            @Param("limit") int limit);

    @Insert("""
            INSERT INTO "InventoryCounts" (
                "Id", "CountDate", "CountNo", "CreatedAt", "IsDeleted", "Operator", "Remark", "Status",
                "WarehouseId")
            VALUES (
                CAST(#{id} AS uuid), #{countDate,jdbcType=TIMESTAMP}, #{countNo}, #{createdAt,jdbcType=TIMESTAMP},
                FALSE, #{operator}, COALESCE(#{remark}, ''), 0,
                CAST(NULLIF(#{warehouseId,jdbcType=VARCHAR}, '') AS uuid))
            """)
    int insertCount(
            @Param("id") String id,
            @Param("countDate") LocalDateTime countDate,
            @Param("countNo") String countNo,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("operator") String operator,
            @Param("remark") String remark,
            @Param("warehouseId") String warehouseId);

    @Insert("""
            INSERT INTO "InventoryCountItems" (
                "Id", "ActualQuantity", "BookQuantity", "CountId", "CreatedAt", "Difference", "IsDeleted",
                "ProductId", "Remark")
            VALUES (
                CAST(#{id} AS uuid), #{actualQuantity,jdbcType=NUMERIC}, #{bookQuantity,jdbcType=NUMERIC},
                CAST(#{countId} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, #{difference,jdbcType=NUMERIC}, FALSE,
                CAST(#{productId} AS uuid), COALESCE(#{remark}, ''))
            """)
    int insertCountItem(
            @Param("id") String id,
            @Param("actualQuantity") BigDecimal actualQuantity,
            @Param("bookQuantity") BigDecimal bookQuantity,
            @Param("countId") String countId,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("difference") BigDecimal difference,
            @Param("productId") String productId,
            @Param("remark") String remark);

    @Select("""
            SELECT "Status" FROM "InventoryCounts"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer countStatus(@Param("id") String id);

    @Update("""
            UPDATE "InventoryCounts"
            SET "Status" = 1, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 0
            """)
    int startCount(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "InventoryCounts"
            SET "Status" = 2, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 1
            """)
    int completeCount(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "InventoryCounts"
            SET "Status" = 3, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 2
            """)
    int approveCount(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT c."Id" AS "id", c."CountNo" AS "countNo", c."WarehouseId" AS "warehouseId",
                    w."WarehouseName" AS "warehouseName",
                    to_char(c."CountDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "countDate",
                    c."Status" AS "status", c."Operator" AS "operator", c."Remark" AS "remark"
                FROM "InventoryCounts" c
                LEFT JOIN "Warehouses" w ON w."Id" = c."WarehouseId"
                WHERE c."Id" = CAST(#{id} AS uuid) AND c."IsDeleted" = FALSE
            ) row_data
            """)
    String findCount(@Param("id") String id);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT "Id" AS "id", "ProductId" AS "productId", "BookQuantity" AS "bookQuantity",
                    "ActualQuantity" AS "actualQuantity", "Difference" AS "difference", "Remark" AS "remark"
                FROM "InventoryCountItems"
                WHERE "CountId" = CAST(#{countId} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findCountItems(@Param("countId") String countId);

    @Select("""
            SELECT COUNT(1) FROM "InventoryCounts" c
            WHERE c."IsDeleted" = FALSE
              AND (CAST(#{warehouseId,jdbcType=VARCHAR} AS varchar) IS NULL
                   OR c."WarehouseId" = CAST(#{warehouseId,jdbcType=VARCHAR} AS uuid))
              AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR c."Status" = #{status,jdbcType=INTEGER})
            """)
    long countCounts(@Param("warehouseId") String warehouseId, @Param("status") Integer status);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."countDate" DESC), '[]'::jsonb)::text
            FROM (
                SELECT c."Id" AS "id", c."CountNo" AS "countNo", c."WarehouseId" AS "warehouseId",
                    to_char(c."CountDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "countDate", c."Status" AS "status"
                FROM "InventoryCounts" c
                WHERE c."IsDeleted" = FALSE
                  AND (CAST(#{warehouseId,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR c."WarehouseId" = CAST(#{warehouseId,jdbcType=VARCHAR} AS uuid))
                  AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR c."Status" = #{status,jdbcType=INTEGER})
                ORDER BY c."CountDate" DESC, c."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectCounts(
            @Param("warehouseId") String warehouseId,
            @Param("status") Integer status,
            @Param("offset") long offset,
            @Param("limit") int limit);
}
