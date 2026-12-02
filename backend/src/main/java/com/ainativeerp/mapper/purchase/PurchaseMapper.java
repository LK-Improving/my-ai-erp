package com.ainativeerp.mapper.purchase;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PurchaseMapper {

    @Insert("""
            INSERT INTO "Suppliers" (
                "Id", "CreatedAt", "SupplierCode", "SupplierName", "ContactPerson", "ContactPhone",
                "ContactEmail", "Address", "TaxNumber", "BankAccount", "BankName", "CreditLimit",
                "PaymentTerms", "Level", "Status", "IsDeleted")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, #{supplierCode}, #{supplierName},
                #{contactPerson}, #{contactPhone}, #{contactEmail}, #{address}, #{taxNumber}, #{bankAccount},
                #{bankName}, #{creditLimit,jdbcType=NUMERIC}, #{paymentTerms}, #{level}, #{status}, FALSE)
            """)
    int insertSupplier(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("supplierCode") String supplierCode,
            @Param("supplierName") String supplierName,
            @Param("contactPerson") String contactPerson,
            @Param("contactPhone") String contactPhone,
            @Param("contactEmail") String contactEmail,
            @Param("address") String address,
            @Param("taxNumber") String taxNumber,
            @Param("bankAccount") String bankAccount,
            @Param("bankName") String bankName,
            @Param("creditLimit") BigDecimal creditLimit,
            @Param("paymentTerms") int paymentTerms,
            @Param("level") int level,
            @Param("status") int status);

    @Update("""
            UPDATE "Suppliers"
            SET "SupplierName" = COALESCE(#{supplierName}, "SupplierName"),
                "ContactPerson" = COALESCE(#{contactPerson}, "ContactPerson"),
                "ContactPhone" = COALESCE(#{contactPhone}, "ContactPhone"),
                "ContactEmail" = COALESCE(#{contactEmail}, "ContactEmail"),
                "Address" = COALESCE(#{address}, "Address"),
                "TaxNumber" = COALESCE(#{taxNumber}, "TaxNumber"),
                "BankAccount" = COALESCE(#{bankAccount}, "BankAccount"),
                "BankName" = COALESCE(#{bankName}, "BankName"),
                "CreditLimit" = #{creditLimit,jdbcType=NUMERIC},
                "PaymentTerms" = #{paymentTerms},
                "Level" = #{level},
                "Status" = #{status},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    int updateSupplier(
            @Param("id") String id,
            @Param("supplierName") String supplierName,
            @Param("contactPerson") String contactPerson,
            @Param("contactPhone") String contactPhone,
            @Param("contactEmail") String contactEmail,
            @Param("address") String address,
            @Param("taxNumber") String taxNumber,
            @Param("bankAccount") String bankAccount,
            @Param("bankName") String bankName,
            @Param("creditLimit") BigDecimal creditLimit,
            @Param("paymentTerms") int paymentTerms,
            @Param("level") int level,
            @Param("status") int status,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "Suppliers"
            SET "IsDeleted" = TRUE, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    int deleteSupplier(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT "Id" AS "id", "SupplierCode" AS "supplierCode", "SupplierName" AS "supplierName",
                    "ContactPerson" AS "contactPerson", "ContactPhone" AS "contactPhone",
                    "ContactEmail" AS "contactEmail", "Address" AS "address", "TaxNumber" AS "taxNumber",
                    "BankAccount" AS "bankAccount", "BankName" AS "bankName", "CreditLimit" AS "creditLimit",
                    "PaymentTerms" AS "paymentTerms", "Level" AS "level", "Status" AS "status"
                FROM "Suppliers"
                WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findSupplier(@Param("id") String id);

    @Insert("""
            INSERT INTO "PurchaseOrders" (
                "Id", "CreatedAt", "Currency", "DiscountAmount", "ExpectedDeliveryDate", "FinalAmount",
                "IsDeleted", "OrderDate", "OrderNo", "Remark", "SalesOrderId", "Status", "SupplierId",
                "TaxAmount", "TotalAmount")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, #{currency},
                #{discountAmount,jdbcType=NUMERIC}, #{expectedDeliveryDate,jdbcType=TIMESTAMP},
                #{finalAmount,jdbcType=NUMERIC}, FALSE, #{orderDate,jdbcType=TIMESTAMP}, #{orderNo},
                COALESCE(#{remark}, ''), CAST(NULLIF(#{salesOrderId,jdbcType=VARCHAR}, '') AS uuid), 0,
                CAST(#{supplierId} AS uuid), #{taxAmount,jdbcType=NUMERIC}, #{totalAmount,jdbcType=NUMERIC})
            """)
    int insertPurchaseOrder(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("currency") String currency,
            @Param("discountAmount") BigDecimal discountAmount,
            @Param("expectedDeliveryDate") LocalDateTime expectedDeliveryDate,
            @Param("finalAmount") BigDecimal finalAmount,
            @Param("orderDate") LocalDateTime orderDate,
            @Param("orderNo") String orderNo,
            @Param("remark") String remark,
            @Param("salesOrderId") String salesOrderId,
            @Param("supplierId") String supplierId,
            @Param("taxAmount") BigDecimal taxAmount,
            @Param("totalAmount") BigDecimal totalAmount);

    @Insert("""
            INSERT INTO "PurchaseOrderItems" (
                "Id", "CreatedAt", "IsDeleted", "LineAmount", "ProductId", "PurchaseOrderId", "Quantity",
                "ReceivedQuantity", "Remark", "TaxRate", "UnitPrice")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, FALSE, #{lineAmount,jdbcType=NUMERIC},
                CAST(#{productId} AS uuid), CAST(#{purchaseOrderId} AS uuid), #{quantity,jdbcType=NUMERIC},
                0, COALESCE(#{remark}, ''), #{taxRate,jdbcType=NUMERIC}, #{unitPrice,jdbcType=NUMERIC})
            """)
    int insertPurchaseOrderItem(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("lineAmount") BigDecimal lineAmount,
            @Param("productId") String productId,
            @Param("purchaseOrderId") String purchaseOrderId,
            @Param("quantity") BigDecimal quantity,
            @Param("remark") String remark,
            @Param("taxRate") BigDecimal taxRate,
            @Param("unitPrice") BigDecimal unitPrice);

    @Select("""
            SELECT "Status" FROM "PurchaseOrders"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer purchaseOrderStatus(@Param("id") String id);

    @Update("""
            UPDATE "PurchaseOrders"
            SET "SupplierId" = COALESCE(CAST(NULLIF(#{supplierId,jdbcType=VARCHAR}, '') AS uuid), "SupplierId"),
                "ExpectedDeliveryDate" = COALESCE(#{expectedDeliveryDate,jdbcType=TIMESTAMP}, "ExpectedDeliveryDate"),
                "TotalAmount" = #{totalAmount,jdbcType=NUMERIC},
                "TaxAmount" = #{taxAmount,jdbcType=NUMERIC},
                "DiscountAmount" = #{discountAmount,jdbcType=NUMERIC},
                "FinalAmount" = #{finalAmount,jdbcType=NUMERIC},
                "Currency" = COALESCE(#{currency}, "Currency"),
                "Remark" = COALESCE(#{remark}, "Remark"),
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 0
            """)
    int updatePurchaseOrder(
            @Param("id") String id,
            @Param("supplierId") String supplierId,
            @Param("expectedDeliveryDate") LocalDateTime expectedDeliveryDate,
            @Param("totalAmount") BigDecimal totalAmount,
            @Param("taxAmount") BigDecimal taxAmount,
            @Param("discountAmount") BigDecimal discountAmount,
            @Param("finalAmount") BigDecimal finalAmount,
            @Param("currency") String currency,
            @Param("remark") String remark,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "PurchaseOrderItems"
            SET "IsDeleted" = TRUE, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "PurchaseOrderId" = CAST(#{orderId} AS uuid) AND "IsDeleted" = FALSE
            """)
    int retirePurchaseOrderItems(@Param("orderId") String orderId, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "PurchaseOrders"
            SET "Status" = 1, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 0
            """)
    int submitPurchaseOrder(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "PurchaseOrders"
            SET "Status" = 2, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 1
            """)
    int approvePurchaseOrder(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "PurchaseOrders"
            SET "Status" = 6, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
              AND "Status" = #{expected} AND "Status" NOT IN (4, 5)
            """)
    int cancelPurchaseOrder(
            @Param("id") String id, @Param("expected") int expected, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT o."Id" AS "id", o."OrderNo" AS "orderNo", o."SupplierId" AS "supplierId",
                    s."SupplierName" AS "supplierName",
                    to_char(o."OrderDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "orderDate",
                    to_char(o."ExpectedDeliveryDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "expectedDeliveryDate",
                    o."Status" AS "status", o."TotalAmount" AS "totalAmount", o."TaxAmount" AS "taxAmount",
                    o."DiscountAmount" AS "discountAmount", o."FinalAmount" AS "finalAmount",
                    o."Currency" AS "currency", o."Remark" AS "remark", o."SalesOrderId" AS "salesOrderId"
                FROM "PurchaseOrders" o
                LEFT JOIN "Suppliers" s ON s."Id" = o."SupplierId"
                WHERE o."Id" = CAST(#{id} AS uuid) AND o."IsDeleted" = FALSE
            ) row_data
            """)
    String findPurchaseOrder(@Param("id") String id);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT o."Id" AS "id", o."OrderNo" AS "orderNo", o."SupplierId" AS "supplierId",
                    s."SupplierName" AS "supplierName",
                    to_char(o."OrderDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "orderDate",
                    to_char(o."ExpectedDeliveryDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "expectedDeliveryDate",
                    o."Status" AS "status", o."TotalAmount" AS "totalAmount", o."TaxAmount" AS "taxAmount",
                    o."DiscountAmount" AS "discountAmount", o."FinalAmount" AS "finalAmount",
                    o."Currency" AS "currency", o."Remark" AS "remark", o."SalesOrderId" AS "salesOrderId"
                FROM "PurchaseOrders" o
                LEFT JOIN "Suppliers" s ON s."Id" = o."SupplierId"
                WHERE o."OrderNo" = #{orderNo} AND o."IsDeleted" = FALSE
            ) row_data
            """)
    String findPurchaseOrderByNo(@Param("orderNo") String orderNo);

    @Select("""
            SELECT "Id"::text FROM "PurchaseOrders"
            WHERE "OrderNo" = #{orderNo} AND "IsDeleted" = FALSE
            """)
    String purchaseOrderIdByNo(@Param("orderNo") String orderNo);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT "Id" AS "id", "ProductId" AS "productId", "Quantity" AS "quantity",
                    "ReceivedQuantity" AS "receivedQuantity", "UnitPrice" AS "unitPrice",
                    "TaxRate" AS "taxRate", "LineAmount" AS "lineAmount", "Remark" AS "remark"
                FROM "PurchaseOrderItems"
                WHERE "PurchaseOrderId" = CAST(#{orderId} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findPurchaseOrderItems(@Param("orderId") String orderId);

    @Insert("""
            INSERT INTO "PurchaseReceipts" (
                "Id", "CreatedAt", "IsDeleted", "Operator", "PurchaseOrderId", "ReceiptDate", "ReceiptNo",
                "Remark", "Status", "WarehouseCode")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, FALSE, #{operator},
                CAST(#{purchaseOrderId} AS uuid), #{receiptDate,jdbcType=TIMESTAMP}, #{receiptNo},
                COALESCE(#{remark}, ''), 0, #{warehouseCode})
            """)
    int insertPurchaseReceipt(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("operator") String operator,
            @Param("purchaseOrderId") String purchaseOrderId,
            @Param("receiptDate") LocalDateTime receiptDate,
            @Param("receiptNo") String receiptNo,
            @Param("remark") String remark,
            @Param("warehouseCode") String warehouseCode);

    @Insert("""
            INSERT INTO "PurchaseReceiptItems" (
                "Id", "BatchNo", "CreatedAt", "DefectiveQuantity", "IsDeleted", "ProductId",
                "PurchaseOrderItemId", "QualifiedQuantity", "Quantity", "ReceiptId")
            VALUES (
                CAST(#{id} AS uuid), COALESCE(#{batchNo}, ''), #{createdAt,jdbcType=TIMESTAMP},
                #{defectiveQuantity,jdbcType=NUMERIC}, FALSE, CAST(#{productId} AS uuid),
                CAST(#{purchaseOrderItemId} AS uuid), #{qualifiedQuantity,jdbcType=NUMERIC},
                #{quantity,jdbcType=NUMERIC}, CAST(#{receiptId} AS uuid))
            """)
    int insertPurchaseReceiptItem(
            @Param("id") String id,
            @Param("batchNo") String batchNo,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("defectiveQuantity") BigDecimal defectiveQuantity,
            @Param("productId") String productId,
            @Param("purchaseOrderItemId") String purchaseOrderItemId,
            @Param("qualifiedQuantity") BigDecimal qualifiedQuantity,
            @Param("quantity") BigDecimal quantity,
            @Param("receiptId") String receiptId);

    @Select("""
            SELECT "Status" FROM "PurchaseReceipts"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer purchaseReceiptStatus(@Param("id") String id);

    @Select("""
            SELECT "PurchaseOrderId"::text FROM "PurchaseReceipts"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    String purchaseReceiptOrderId(@Param("id") String id);

    @Update("""
            UPDATE "PurchaseReceipts"
            SET "Status" = 1, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" IN (0, 2)
            """)
    int completePurchaseReceipt(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "PurchaseOrders"
            SET "Status" = CASE
                    WHEN NOT EXISTS (
                        SELECT 1 FROM "PurchaseOrderItems" i
                        WHERE i."PurchaseOrderId" = "PurchaseOrders"."Id"
                          AND i."IsDeleted" = FALSE
                          AND i."ReceivedQuantity" < i."Quantity")
                    THEN 4 ELSE 3 END,
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    int refreshPurchaseOrderReceiptStatus(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT i."PurchaseOrderItemId"::text AS "orderItemId", i."ProductId"::text AS "productId",
                    i."Quantity" AS "quantity", i."QualifiedQuantity" AS "qualifiedQuantity",
                    r."WarehouseCode" AS "warehouseCode", r."ReceiptNo" AS "receiptNo", r."Operator" AS "operator"
                FROM "PurchaseReceiptItems" i
                JOIN "PurchaseReceipts" r ON r."Id" = i."ReceiptId"
                WHERE i."ReceiptId" = CAST(#{id} AS uuid) AND i."IsDeleted" = FALSE AND r."IsDeleted" = FALSE
            ) row_data
            """)
    String receiptPostingLines(@Param("id") String id);

    @Select("""
            SELECT "Id"::text FROM "Warehouses"
            WHERE "WarehouseCode" = #{code} AND "IsDeleted" = FALSE
            ORDER BY "Id"
            LIMIT 1
            """)
    String warehouseId(@Param("code") String code);

    @Update("""
            UPDATE "PurchaseOrderItems"
            SET "ReceivedQuantity" = "ReceivedQuantity" + #{quantity},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
              AND "ReceivedQuantity" + #{quantity} <= "Quantity"
            """)
    int addReceivedQuantity(
            @Param("id") String id, @Param("quantity") BigDecimal quantity, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT r."Id" AS "id", r."ReceiptNo" AS "receiptNo", r."PurchaseOrderId" AS "purchaseOrderId",
                    o."OrderNo" AS "purchaseOrderNo",
                    to_char(r."ReceiptDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "receiptDate",
                    r."Status" AS "status", r."WarehouseCode" AS "warehouseCode",
                    r."Operator" AS "operator", r."Remark" AS "remark"
                FROM "PurchaseReceipts" r
                LEFT JOIN "PurchaseOrders" o ON o."Id" = r."PurchaseOrderId"
                WHERE r."Id" = CAST(#{id} AS uuid) AND r."IsDeleted" = FALSE
            ) row_data
            """)
    String findPurchaseReceipt(@Param("id") String id);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT "Id" AS "id", "PurchaseOrderItemId" AS "purchaseOrderItemId",
                    "ProductId" AS "productId", "Quantity" AS "quantity",
                    "QualifiedQuantity" AS "qualifiedQuantity", "DefectiveQuantity" AS "defectiveQuantity",
                    "BatchNo" AS "batchNo"
                FROM "PurchaseReceiptItems"
                WHERE "ReceiptId" = CAST(#{receiptId} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findPurchaseReceiptItems(@Param("receiptId") String receiptId);

    @Select("""
            SELECT COUNT(1) FROM "PurchaseReceipts" r
            WHERE r."IsDeleted" = FALSE
              AND (CAST(#{purchaseOrderId,jdbcType=VARCHAR} AS varchar) IS NULL
                   OR r."PurchaseOrderId" = CAST(#{purchaseOrderId,jdbcType=VARCHAR} AS uuid))
              AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR r."Status" = #{status,jdbcType=INTEGER})
            """)
    long countPurchaseReceipts(@Param("purchaseOrderId") String purchaseOrderId, @Param("status") Integer status);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."receiptDate" DESC), '[]'::jsonb)::text
            FROM (
                SELECT r."Id" AS "id", r."ReceiptNo" AS "receiptNo", r."PurchaseOrderId" AS "purchaseOrderId",
                    to_char(r."ReceiptDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "receiptDate",
                    r."Status" AS "status", r."WarehouseCode" AS "warehouseCode"
                FROM "PurchaseReceipts" r
                WHERE r."IsDeleted" = FALSE
                  AND (CAST(#{purchaseOrderId,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR r."PurchaseOrderId" = CAST(#{purchaseOrderId,jdbcType=VARCHAR} AS uuid))
                  AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR r."Status" = #{status,jdbcType=INTEGER})
                ORDER BY r."ReceiptDate" DESC, r."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectPurchaseReceipts(
            @Param("purchaseOrderId") String purchaseOrderId,
            @Param("status") Integer status,
            @Param("offset") long offset,
            @Param("limit") int limit);
}
