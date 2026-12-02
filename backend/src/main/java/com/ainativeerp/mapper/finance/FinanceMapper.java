package com.ainativeerp.mapper.finance;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface FinanceMapper {

    @Select("""
            SELECT to_jsonb(row_data)::text
            FROM (
                SELECT
                    "Id" AS "id", "InvoiceNo" AS "invoiceNo", "Type" AS "type",
                    "CustomerId" AS "customerId", "SalesOrderId" AS "salesOrderId",
                    to_char("InvoiceDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "invoiceDate",
                    to_char("DueDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "dueDate",
                    "TotalAmount" AS "totalAmount", "TaxAmount" AS "taxAmount",
                    "PaidAmount" AS "paidAmount", "Status" AS "status", "Remark" AS "remark"
                FROM "Invoices"
                WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findInvoice(@Param("id") String id);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data) ORDER BY row_data."paymentDate" DESC), '[]'::jsonb)::text
            FROM (
                SELECT
                    "Id" AS "id", "PaymentNo" AS "paymentNo", "InvoiceId" AS "invoiceId",
                    "Type" AS "type", "Amount" AS "amount",
                    to_char("PaymentDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "paymentDate",
                    "Method" AS "method", "ReferenceNo" AS "referenceNo", "Remark" AS "remark"
                FROM "Payments"
                WHERE "InvoiceId" = CAST(#{invoiceId} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findPayments(@Param("invoiceId") String invoiceId);

    @Insert("""
            INSERT INTO "Invoices" (
                "Id", "CreatedAt", "CustomerId", "Discriminator", "DueDate", "InvoiceDate",
                "InvoiceNo", "IsDeleted", "PaidAmount", "Remark", "SalesOrderId", "Status",
                "TaxAmount", "TotalAmount", "Type")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, CAST(#{customerId} AS uuid), 'Invoice',
                #{dueDate,jdbcType=TIMESTAMP}, #{invoiceDate,jdbcType=TIMESTAMP}, #{invoiceNo}, FALSE, 0,
                COALESCE(#{remark}, ''), CAST(NULLIF(#{salesOrderId,jdbcType=VARCHAR}, '') AS uuid), 0,
                #{taxAmount,jdbcType=NUMERIC}, #{totalAmount,jdbcType=NUMERIC}, #{type})
            """)
    int insertInvoice(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("customerId") String customerId,
            @Param("dueDate") LocalDateTime dueDate,
            @Param("invoiceDate") LocalDateTime invoiceDate,
            @Param("invoiceNo") String invoiceNo,
            @Param("remark") String remark,
            @Param("salesOrderId") String salesOrderId,
            @Param("taxAmount") BigDecimal taxAmount,
            @Param("totalAmount") BigDecimal totalAmount,
            @Param("type") int type);

    @Select("""
            SELECT "Status" FROM "Invoices"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer invoiceStatus(@Param("id") String id);

    @Update("""
            UPDATE "Invoices"
            SET "Status" = #{next}, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = #{expected}
            """)
    int updateInvoiceStatus(
            @Param("id") String id,
            @Param("expected") int expected,
            @Param("next") int next,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Insert("""
            INSERT INTO "Payments" (
                "Id", "Amount", "CreatedAt", "InvoiceId", "IsDeleted", "Method", "PaymentDate",
                "PaymentNo", "ReferenceNo", "Remark", "Type")
            VALUES (
                CAST(#{id} AS uuid), #{amount,jdbcType=NUMERIC}, #{createdAt,jdbcType=TIMESTAMP},
                CAST(#{invoiceId} AS uuid), FALSE, #{method}, #{paymentDate,jdbcType=TIMESTAMP},
                #{paymentNo}, COALESCE(#{referenceNo}, ''), COALESCE(#{remark}, ''), #{type})
            """)
    int insertPayment(
            @Param("id") String id,
            @Param("amount") BigDecimal amount,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("invoiceId") String invoiceId,
            @Param("method") int method,
            @Param("paymentDate") LocalDateTime paymentDate,
            @Param("paymentNo") String paymentNo,
            @Param("referenceNo") String referenceNo,
            @Param("remark") String remark,
            @Param("type") int type);

    @Update("""
            UPDATE "Invoices"
            SET "PaidAmount" = "PaidAmount" + #{amount,jdbcType=NUMERIC},
                "Status" = CASE
                    WHEN "PaidAmount" + #{amount,jdbcType=NUMERIC} >= "TotalAmount" + "TaxAmount" THEN 3
                    WHEN "PaidAmount" + #{amount,jdbcType=NUMERIC} > 0 THEN 2
                    ELSE "Status"
                END,
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" <> 3 AND "Status" <> 5
              AND #{amount,jdbcType=NUMERIC} > 0
              AND "PaidAmount" + #{amount,jdbcType=NUMERIC} <= "TotalAmount" + "TaxAmount"
            """)
    int applyInvoicePayment(
            @Param("id") String id, @Param("amount") BigDecimal amount, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT "Id" AS "id", "PaymentNo" AS "paymentNo", "InvoiceId" AS "invoiceId",
                    "Type" AS "type", "Amount" AS "amount",
                    to_char("PaymentDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "paymentDate",
                    "Method" AS "method", "ReferenceNo" AS "referenceNo", "Remark" AS "remark"
                FROM "Payments"
                WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findPayment(@Param("id") String id);

    @Insert("""
            INSERT INTO "Expenses" (
                "Id", "Amount", "ApprovedBy", "Category", "CreatedAt", "Description",
                "ExpenseDate", "ExpenseNo", "IsDeleted", "Status")
            VALUES (
                CAST(#{id} AS uuid), #{amount,jdbcType=NUMERIC}, '', #{category},
                #{createdAt,jdbcType=TIMESTAMP}, COALESCE(#{description}, ''), #{expenseDate,jdbcType=TIMESTAMP},
                #{expenseNo}, FALSE, 0)
            """)
    int insertExpense(
            @Param("id") String id,
            @Param("amount") BigDecimal amount,
            @Param("category") int category,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("description") String description,
            @Param("expenseDate") LocalDateTime expenseDate,
            @Param("expenseNo") String expenseNo);

    @Insert("""
            INSERT INTO "ExpenseAttachments" (
                "Id", "CreatedAt", "ExpenseId", "FileName", "FilePath", "FileSize", "FileType", "IsDeleted")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, CAST(#{expenseId} AS uuid),
                #{fileName}, #{filePath}, #{fileSize}, #{fileType}, FALSE)
            """)
    int insertAttachment(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("expenseId") String expenseId,
            @Param("fileName") String fileName,
            @Param("filePath") String filePath,
            @Param("fileSize") long fileSize,
            @Param("fileType") String fileType);

    @Select("""
            SELECT "Status" FROM "Expenses" WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer expenseStatus(@Param("id") String id);

    @Update("""
            UPDATE "Expenses"
            SET "Status" = #{next}, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = #{expected}
            """)
    int updateExpenseStatus(
            @Param("id") String id,
            @Param("expected") int expected,
            @Param("next") int next,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT "Id" AS "id", "ExpenseNo" AS "expenseNo", "Category" AS "category",
                    "Amount" AS "amount",
                    to_char("ExpenseDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "expenseDate",
                    "Status" AS "status", "Description" AS "description", "ApprovedBy" AS "approvedBy"
                FROM "Expenses"
                WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findExpense(@Param("id") String id);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT "Id" AS "id", "FileName" AS "fileName", "FilePath" AS "filePath",
                    "FileSize" AS "fileSize", "FileType" AS "fileType"
                FROM "ExpenseAttachments"
                WHERE "ExpenseId" = CAST(#{expenseId} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findAttachments(@Param("expenseId") String expenseId);

    @Insert("""
            INSERT INTO "AccountsReceivable" (
                "Id", "BalanceAmount", "CreatedAt", "CustomerId", "DueDate", "InvoiceId", "IsDeleted",
                "ReceivableAmount", "ReceivableNo", "ReceivedAmount", "Remark", "Status")
            VALUES (
                CAST(#{id} AS uuid), #{amount,jdbcType=NUMERIC}, #{createdAt,jdbcType=TIMESTAMP},
                CAST(#{customerId} AS uuid), #{dueDate,jdbcType=TIMESTAMP},
                CAST(NULLIF(#{invoiceId,jdbcType=VARCHAR}, '') AS uuid), FALSE,
                #{amount,jdbcType=NUMERIC}, #{receivableNo}, 0, COALESCE(#{remark}, ''), 0)
            """)
    int insertReceivable(
            @Param("id") String id,
            @Param("amount") BigDecimal amount,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("customerId") String customerId,
            @Param("dueDate") LocalDateTime dueDate,
            @Param("invoiceId") String invoiceId,
            @Param("receivableNo") String receivableNo,
            @Param("remark") String remark);

    @Select("""
            SELECT "Status" FROM "AccountsReceivable"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer receivableStatus(@Param("id") String id);

    @Update("""
            UPDATE "AccountsReceivable"
            SET "ReceivedAmount" = "ReceivedAmount" + #{amount,jdbcType=NUMERIC},
                "BalanceAmount" = "ReceivableAmount" - ("ReceivedAmount" + #{amount,jdbcType=NUMERIC}),
                "Status" = CASE
                    WHEN "ReceivedAmount" + #{amount,jdbcType=NUMERIC} >= "ReceivableAmount" THEN 2
                    WHEN "ReceivedAmount" + #{amount,jdbcType=NUMERIC} > 0 THEN 1
                    ELSE "Status"
                END,
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" <> 2
              AND #{amount,jdbcType=NUMERIC} > 0
              AND "ReceivedAmount" + #{amount,jdbcType=NUMERIC} <= "ReceivableAmount"
            """)
    int applyReceivablePayment(
            @Param("id") String id, @Param("amount") BigDecimal amount, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT r."Id" AS "id", r."ReceivableNo" AS "receivableNo", r."CustomerId" AS "customerId",
                    c."CustomerName" AS "customerName", r."InvoiceId" AS "invoiceId",
                    r."ReceivableAmount" AS "receivableAmount", r."ReceivedAmount" AS "receivedAmount",
                    r."BalanceAmount" AS "balanceAmount",
                    to_char(r."DueDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "dueDate",
                    r."Status" AS "status", r."Remark" AS "remark"
                FROM "AccountsReceivable" r
                LEFT JOIN "Customers" c ON c."Id" = r."CustomerId"
                WHERE r."Id" = CAST(#{id} AS uuid) AND r."IsDeleted" = FALSE
            ) row_data
            """)
    String findReceivable(@Param("id") String id);

    @Select("""
            SELECT COUNT(1) FROM "AccountsReceivable" r
            WHERE r."IsDeleted" = FALSE
              AND (CAST(#{customerId,jdbcType=VARCHAR} AS varchar) IS NULL
                   OR r."CustomerId" = CAST(#{customerId,jdbcType=VARCHAR} AS uuid))
              AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR r."Status" = #{status,jdbcType=INTEGER})
              AND (CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL OR r."DueDate" >= #{startDate,jdbcType=TIMESTAMP})
              AND (CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL OR r."DueDate" <= #{endDate,jdbcType=TIMESTAMP})
            """)
    long countReceivables(
            @Param("customerId") String customerId,
            @Param("status") Integer status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."dueDate" DESC), '[]'::jsonb)::text
            FROM (
                SELECT r."Id" AS "id", r."ReceivableNo" AS "receivableNo", r."CustomerId" AS "customerId",
                    c."CustomerName" AS "customerName", r."ReceivableAmount" AS "receivableAmount",
                    r."ReceivedAmount" AS "receivedAmount", r."BalanceAmount" AS "balanceAmount",
                    to_char(r."DueDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "dueDate", r."Status" AS "status"
                FROM "AccountsReceivable" r
                LEFT JOIN "Customers" c ON c."Id" = r."CustomerId"
                WHERE r."IsDeleted" = FALSE
                  AND (CAST(#{customerId,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR r."CustomerId" = CAST(#{customerId,jdbcType=VARCHAR} AS uuid))
                  AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR r."Status" = #{status,jdbcType=INTEGER})
                  AND (CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL OR r."DueDate" >= #{startDate,jdbcType=TIMESTAMP})
                  AND (CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL OR r."DueDate" <= #{endDate,jdbcType=TIMESTAMP})
                ORDER BY r."DueDate" DESC, r."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectReceivables(
            @Param("customerId") String customerId,
            @Param("status") Integer status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("offset") long offset,
            @Param("limit") int limit);

    @Insert("""
            INSERT INTO "AccountsPayable" (
                "Id", "BalanceAmount", "CreatedAt", "DueDate", "IsDeleted", "PaidAmount",
                "PayableAmount", "PayableNo", "PurchaseInvoiceId", "Remark", "Status", "SupplierId")
            VALUES (
                CAST(#{id} AS uuid), #{amount,jdbcType=NUMERIC}, #{createdAt,jdbcType=TIMESTAMP},
                #{dueDate,jdbcType=TIMESTAMP}, FALSE, 0, #{amount,jdbcType=NUMERIC}, #{payableNo},
                CAST(NULLIF(#{purchaseInvoiceId,jdbcType=VARCHAR}, '') AS uuid), COALESCE(#{remark}, ''), 0,
                CAST(#{supplierId} AS uuid))
            """)
    int insertPayable(
            @Param("id") String id,
            @Param("amount") BigDecimal amount,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("dueDate") LocalDateTime dueDate,
            @Param("payableNo") String payableNo,
            @Param("purchaseInvoiceId") String purchaseInvoiceId,
            @Param("remark") String remark,
            @Param("supplierId") String supplierId);

    @Select("""
            SELECT "Status" FROM "AccountsPayable"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer payableStatus(@Param("id") String id);

    @Update("""
            UPDATE "AccountsPayable"
            SET "PaidAmount" = "PaidAmount" + #{amount,jdbcType=NUMERIC},
                "BalanceAmount" = "PayableAmount" - ("PaidAmount" + #{amount,jdbcType=NUMERIC}),
                "Status" = CASE
                    WHEN "PaidAmount" + #{amount,jdbcType=NUMERIC} >= "PayableAmount" THEN 2
                    WHEN "PaidAmount" + #{amount,jdbcType=NUMERIC} > 0 THEN 1
                    ELSE "Status"
                END,
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" <> 2
              AND #{amount,jdbcType=NUMERIC} > 0
              AND "PaidAmount" + #{amount,jdbcType=NUMERIC} <= "PayableAmount"
            """)
    int applyPayablePayment(
            @Param("id") String id, @Param("amount") BigDecimal amount, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT p."Id" AS "id", p."PayableNo" AS "payableNo", p."SupplierId" AS "supplierId",
                    s."SupplierName" AS "supplierName", p."PurchaseInvoiceId" AS "purchaseInvoiceId",
                    p."PayableAmount" AS "payableAmount", p."PaidAmount" AS "paidAmount",
                    p."BalanceAmount" AS "balanceAmount",
                    to_char(p."DueDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "dueDate",
                    p."Status" AS "status", p."Remark" AS "remark"
                FROM "AccountsPayable" p
                LEFT JOIN "Suppliers" s ON s."Id" = p."SupplierId"
                WHERE p."Id" = CAST(#{id} AS uuid) AND p."IsDeleted" = FALSE
            ) row_data
            """)
    String findPayable(@Param("id") String id);

    @Select("""
            SELECT COUNT(1) FROM "AccountsPayable" p
            WHERE p."IsDeleted" = FALSE
              AND (CAST(#{supplierId,jdbcType=VARCHAR} AS varchar) IS NULL
                   OR p."SupplierId" = CAST(#{supplierId,jdbcType=VARCHAR} AS uuid))
              AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR p."Status" = #{status,jdbcType=INTEGER})
              AND (CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL OR p."DueDate" >= #{startDate,jdbcType=TIMESTAMP})
              AND (CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL OR p."DueDate" <= #{endDate,jdbcType=TIMESTAMP})
            """)
    long countPayables(
            @Param("supplierId") String supplierId,
            @Param("status") Integer status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."dueDate" DESC), '[]'::jsonb)::text
            FROM (
                SELECT p."Id" AS "id", p."PayableNo" AS "payableNo", p."SupplierId" AS "supplierId",
                    s."SupplierName" AS "supplierName", p."PayableAmount" AS "payableAmount",
                    p."PaidAmount" AS "paidAmount", p."BalanceAmount" AS "balanceAmount",
                    to_char(p."DueDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "dueDate", p."Status" AS "status"
                FROM "AccountsPayable" p
                LEFT JOIN "Suppliers" s ON s."Id" = p."SupplierId"
                WHERE p."IsDeleted" = FALSE
                  AND (CAST(#{supplierId,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR p."SupplierId" = CAST(#{supplierId,jdbcType=VARCHAR} AS uuid))
                  AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR p."Status" = #{status,jdbcType=INTEGER})
                  AND (CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL OR p."DueDate" >= #{startDate,jdbcType=TIMESTAMP})
                  AND (CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL OR p."DueDate" <= #{endDate,jdbcType=TIMESTAMP})
                ORDER BY p."DueDate" DESC, p."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectPayables(
            @Param("supplierId") String supplierId,
            @Param("status") Integer status,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("offset") long offset,
            @Param("limit") int limit);
}
