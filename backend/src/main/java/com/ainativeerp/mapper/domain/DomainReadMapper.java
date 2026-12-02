package com.ainativeerp.mapper.domain;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

/**
 * 页面列表的 PostgreSQL 只读查询。嵌套对象只带页面要用的名称，不选证件号和工资。
 */
@Mapper
@Profile("postgres & sales-pilot & master-data-pilot")
public interface DomainReadMapper {

    @Select("SELECT COUNT(1) FROM \"InventoryTransactions\" WHERE \"IsDeleted\" = FALSE")
    long countInventoryTransactions();

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."transactionDate" DESC, page_row."id"), '[]'::jsonb)::text
            FROM (
                SELECT
                    t."Id" AS "id",
                    t."ProductId" AS "productId",
                    t."TransactionDate" AS "transactionDate",
                    t."Type" AS "type",
                    t."Quantity" AS "quantity",
                    jsonb_build_object('productName', p."ProductName") AS "product",
                    jsonb_build_object('warehouseName', w."WarehouseName") AS "warehouse"
                FROM "InventoryTransactions" t
                LEFT JOIN "Products" p ON p."Id" = t."ProductId"
                LEFT JOIN "Warehouses" w ON w."Id" = t."WarehouseId"
                WHERE t."IsDeleted" = FALSE
                ORDER BY t."TransactionDate" DESC, t."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectInventoryTransactions(@Param("offset") long offset, @Param("limit") int limit);

    @Select("SELECT COUNT(1) FROM \"Employees\" WHERE \"IsDeleted\" = FALSE")
    long countEmployees();

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."employeeCode", page_row."id"), '[]'::jsonb)::text
            FROM (
                SELECT
                    e."Id" AS "id",
                    e."EmployeeCode" AS "employeeCode",
                    e."Name" AS "name",
                    e."DepartmentId" AS "departmentId",
                    e."Position" AS "position",
                    e."Status" AS "status",
                    CASE WHEN d."Id" IS NULL THEN NULL
                         ELSE jsonb_build_object('departmentName', d."DepartmentName", 'departmentCode', d."DepartmentCode")
                    END AS "department"
                FROM "Employees" e
                LEFT JOIN "Departments" d ON d."Id" = e."DepartmentId"
                WHERE e."IsDeleted" = FALSE
                ORDER BY e."EmployeeCode", e."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectEmployees(@Param("offset") long offset, @Param("limit") int limit);

    @Select("SELECT COUNT(1) FROM \"Attendances\" WHERE \"IsDeleted\" = FALSE")
    long countAttendances();

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."attendanceDate" DESC, page_row."id"), '[]'::jsonb)::text
            FROM (
                SELECT
                    a."Id" AS "id",
                    a."EmployeeId" AS "employeeId",
                    a."AttendanceDate" AS "attendanceDate",
                    a."CheckInTime" AS "checkInTime",
                    a."CheckOutTime" AS "checkOutTime",
                    a."Status" AS "status",
                    jsonb_build_object('name', e."Name") AS "employee"
                FROM "Attendances" a
                LEFT JOIN "Employees" e ON e."Id" = a."EmployeeId"
                WHERE a."IsDeleted" = FALSE
                ORDER BY a."AttendanceDate" DESC, a."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectAttendances(@Param("offset") long offset, @Param("limit") int limit);

    @Select("SELECT COUNT(1) FROM \"PurchaseOrders\" WHERE \"IsDeleted\" = FALSE")
    long countPurchaseOrders();

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."orderDate" DESC, page_row."id"), '[]'::jsonb)::text
            FROM (
                SELECT
                    o."Id" AS "id",
                    o."OrderNo" AS "orderNo",
                    o."OrderDate" AS "orderDate",
                    o."Status" AS "status",
                    o."TotalAmount" AS "totalAmount",
                    jsonb_build_object('supplierName', s."SupplierName") AS "supplier",
                    COALESCE((
                        SELECT jsonb_agg(jsonb_build_object(
                            'productId', i."ProductId",
                            'productName', pr."ProductName",
                            'quantity', i."Quantity",
                            'unitPrice', i."UnitPrice",
                            'taxRate', i."TaxRate"
                        ) ORDER BY i."Id")
                        FROM "PurchaseOrderItems" i
                        LEFT JOIN "Products" pr ON pr."Id" = i."ProductId"
                        WHERE i."PurchaseOrderId" = o."Id" AND i."IsDeleted" = FALSE
                    ), '[]'::jsonb) AS "items"
                FROM "PurchaseOrders" o
                LEFT JOIN "Suppliers" s ON s."Id" = o."SupplierId"
                WHERE o."IsDeleted" = FALSE
                ORDER BY o."OrderDate" DESC, o."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectPurchaseOrders(@Param("offset") long offset, @Param("limit") int limit);

    @Select("SELECT COUNT(1) FROM \"ProductionOrders\" WHERE \"IsDeleted\" = FALSE")
    long countProductionOrders();

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."startDate" DESC NULLS LAST, page_row."id"), '[]'::jsonb)::text
            FROM (
                SELECT
                    o."Id" AS "id",
                    o."OrderNo" AS "orderNo",
                    o."ProductId" AS "productId",
                    o."PlannedQuantity" AS "plannedQuantity",
                    o."Status" AS "status",
                    o."StartDate" AS "startDate",
                    o."EndDate" AS "endDate",
                    jsonb_build_object('productName', p."ProductName") AS "product"
                FROM "ProductionOrders" o
                LEFT JOIN "Products" p ON p."Id" = o."ProductId"
                WHERE o."IsDeleted" = FALSE
                ORDER BY o."StartDate" DESC NULLS LAST, o."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectProductionOrders(@Param("offset") long offset, @Param("limit") int limit);

    @Select("SELECT COUNT(1) FROM \"BillOfMaterials\" WHERE \"IsDeleted\" = FALSE")
    long countBoms();

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."bomCode", page_row."id"), '[]'::jsonb)::text
            FROM (
                SELECT
                    b."Id" AS "id",
                    b."BomCode" AS "bomCode",
                    b."BomName" AS "bomName",
                    b."Version" AS "version",
                    b."IsActive" AS "isActive",
                    b."ParentProductId" AS "parentProductId"
                FROM "BillOfMaterials" b
                WHERE b."IsDeleted" = FALSE
                ORDER BY b."BomCode", b."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectBoms(@Param("offset") long offset, @Param("limit") int limit);

    @Select("SELECT COUNT(1) FROM \"Invoices\" WHERE \"IsDeleted\" = FALSE")
    long countInvoices();

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."invoiceDate" DESC, page_row."id"), '[]'::jsonb)::text
            FROM (
                SELECT
                    i."Id" AS "id",
                    i."InvoiceNo" AS "invoiceNo",
                    i."TotalAmount" AS "totalAmount",
                    i."Type" AS "type",
                    i."Status" AS "status",
                    i."InvoiceDate" AS "invoiceDate",
                    jsonb_build_object('customerName', c."CustomerName") AS "customer"
                FROM "Invoices" i
                LEFT JOIN "Customers" c ON c."Id" = i."CustomerId"
                WHERE i."IsDeleted" = FALSE
                ORDER BY i."InvoiceDate" DESC, i."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectInvoices(@Param("offset") long offset, @Param("limit") int limit);

    @Select("SELECT COUNT(1) FROM \"Expenses\" WHERE \"IsDeleted\" = FALSE")
    long countExpenses();

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."expenseDate" DESC, page_row."id"), '[]'::jsonb)::text
            FROM (
                SELECT
                    e."Id" AS "id",
                    e."ExpenseNo" AS "expenseNo",
                    e."Description" AS "description",
                    e."Amount" AS "amount",
                    e."Category" AS "category",
                    e."Status" AS "status",
                    e."ExpenseDate" AS "expenseDate"
                FROM "Expenses" e
                WHERE e."IsDeleted" = FALSE
                ORDER BY e."ExpenseDate" DESC, e."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectExpenses(@Param("offset") long offset, @Param("limit") int limit);

    @Select("SELECT COUNT(1) FROM \"Payments\" WHERE \"IsDeleted\" = FALSE")
    long countPayments();

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."paymentDate" DESC, page_row."id"), '[]'::jsonb)::text
            FROM (
                SELECT
                    p."Id" AS "id",
                    p."PaymentNo" AS "paymentNo",
                    p."ReferenceNo" AS "referenceNo",
                    p."Amount" AS "amount",
                    p."Method" AS "method",
                    p."PaymentDate" AS "paymentDate"
                FROM "Payments" p
                WHERE p."IsDeleted" = FALSE
                ORDER BY p."PaymentDate" DESC, p."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectPayments(@Param("offset") long offset, @Param("limit") int limit);
}
