-- 从 EF 模型快照移植的 ERP 表。只创建 PostgreSQL schema erp。
-- 来源：src/AiNativeERP.Infrastructure/Migrations/ErpDbContextModelSnapshot.cs
-- 不读取、不修改 SQL Server，也不删除或更改 public 下的对象。
-- datetime2 写成 timestamp（无时区），bit 写成 boolean，uniqueidentifier 写成 uuid。
-- nvarchar(n) 写成 varchar(n)，nvarchar(max) 写成 text。
-- 外键按现行模型使用 ON DELETE NO ACTION，不沿用早期迁移里的级联删除。
-- 采购发票与销售发票共用 Invoices。派生列允许为空。
-- SalesOrderItems 末尾三列只在 PostgreSQL 新增，从 SQL Server 复制来的行留空。
-- ConversationSession 和 ToolApprovalRequest 还没有 EF 迁移，因此这里不建。

CREATE SCHEMA IF NOT EXISTS erp;

CREATE TABLE erp."AccountsPayable" (
    "Id" uuid NOT NULL,
    "BalanceAmount" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "DueDate" timestamp NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "PaidAmount" numeric(18,2) NOT NULL,
    "PayableAmount" numeric(18,2) NOT NULL,
    "PayableNo" varchar(50) NOT NULL,
    "PurchaseInvoiceId" uuid NULL,
    "Remark" varchar(500) NOT NULL,
    "Status" integer NOT NULL,
    "SupplierId" uuid NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_AccountsPayable" PRIMARY KEY ("Id")
);

CREATE TABLE erp."AccountsReceivable" (
    "Id" uuid NOT NULL,
    "BalanceAmount" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "CustomerId" uuid NOT NULL,
    "DueDate" timestamp NOT NULL,
    "InvoiceId" uuid NULL,
    "IsDeleted" boolean NOT NULL,
    "ReceivableAmount" numeric(18,2) NOT NULL,
    "ReceivableNo" varchar(50) NOT NULL,
    "ReceivedAmount" numeric(18,2) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "Status" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_AccountsReceivable" PRIMARY KEY ("Id")
);

CREATE TABLE erp."AlertRecords" (
    "Id" uuid NOT NULL,
    "AcknowledgedAt" timestamp NULL,
    "AcknowledgedBy" text NULL,
    "AlertData" text NULL,
    "AlertLevel" text NOT NULL,
    "AlertRuleId" uuid NOT NULL,
    "AlertRuleName" text NOT NULL,
    "AlertType" text NOT NULL,
    "Content" text NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "ResolutionNotes" text NULL,
    "ResolvedAt" timestamp NULL,
    "ResolvedBy" text NULL,
    "Status" text NOT NULL,
    "TenantId" uuid NOT NULL,
    "Title" text NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_AlertRecords" PRIMARY KEY ("Id")
);

CREATE TABLE erp."AlertRules" (
    "Id" uuid NOT NULL,
    "AlertLevel" text NOT NULL,
    "CheckFrequencyMinutes" integer NOT NULL,
    "Condition" text NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Description" text NULL,
    "IsDeleted" boolean NOT NULL,
    "IsEnabled" boolean NOT NULL,
    "LastCheckedAt" timestamp NULL,
    "NotificationMethods" text NULL,
    "NotificationRecipients" text NULL,
    "RuleName" text NOT NULL,
    "RuleType" text NOT NULL,
    "TenantId" uuid NOT NULL,
    "TriggerCount" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_AlertRules" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Attendances" (
    "Id" uuid NOT NULL,
    "AttendanceDate" timestamp NOT NULL,
    "CheckInTime" time NULL,
    "CheckOutTime" time NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "EmployeeId" uuid NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "OvertimeHours" numeric(18,2) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "Status" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WorkHours" numeric(18,2) NOT NULL,
    CONSTRAINT "PK_Attendances" PRIMARY KEY ("Id")
);

CREATE TABLE erp."AuditLogs" (
    "Id" uuid NOT NULL,
    "Action" text NOT NULL,
    "AdditionalData" text NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Description" text NULL,
    "EntityId" text NULL,
    "EntityType" text NOT NULL,
    "ExecutionTimeMs" bigint NULL,
    "HttpMethod" text NULL,
    "IpAddress" text NULL,
    "IsDeleted" boolean NOT NULL,
    "NewValues" text NULL,
    "OldValues" text NULL,
    "RequestUrl" text NULL,
    "StatusCode" integer NULL,
    "TenantId" uuid NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "UserAgent" text NULL,
    "UserId" text NULL,
    "UserName" text NULL,
    CONSTRAINT "PK_AuditLogs" PRIMARY KEY ("Id")
);

CREATE TABLE erp."BillOfMaterials" (
    "Id" uuid NOT NULL,
    "BomCode" varchar(50) NOT NULL,
    "BomName" varchar(200) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "EffectiveDate" timestamp NOT NULL,
    "ExpiryDate" timestamp NULL,
    "IsActive" boolean NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "ParentProductId" uuid NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "Version" varchar(20) NOT NULL,
    CONSTRAINT "PK_BillOfMaterials" PRIMARY KEY ("Id")
);

CREATE TABLE erp."BomItems" (
    "Id" uuid NOT NULL,
    "BomId" uuid NOT NULL,
    "ComponentProductId" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "Quantity" numeric(18,2) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "ScrapRate" numeric(18,2) NOT NULL,
    "Sequence" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_BomItems" PRIMARY KEY ("Id")
);

CREATE TABLE erp."ConversationMessages" (
    "Id" bigint GENERATED BY DEFAULT AS IDENTITY NOT NULL,
    "Content" text NOT NULL,
    "ConversationId" varchar(100) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "Role" varchar(20) NOT NULL,
    "TenantId" varchar(50) NULL,
    "UserId" varchar(50) NULL,
    CONSTRAINT "PK_ConversationMessages" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Customers" (
    "Id" uuid NOT NULL,
    "Address" text NULL,
    "City" text NULL,
    "ContactEmail" text NULL,
    "ContactPerson" text NULL,
    "ContactPhone" text NULL,
    "Country" text NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "CreditLimit" numeric(18,2) NOT NULL,
    "CurrentBalance" numeric(18,2) NOT NULL,
    "CustomerCode" varchar(450) NOT NULL,
    "CustomerName" text NOT NULL,
    "Industry" text NULL,
    "IsDeleted" boolean NOT NULL,
    "Level" integer NOT NULL,
    "Notes" text NULL,
    "Province" text NULL,
    "Status" integer NOT NULL,
    "TenantId" uuid NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_Customers" PRIMARY KEY ("Id")
);

CREATE TABLE erp."CustomerContacts" (
    "Id" uuid NOT NULL,
    "ContactName" text NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "CustomerId" uuid NOT NULL,
    "Email" text NULL,
    "IsDeleted" boolean NOT NULL,
    "IsPrimary" boolean NOT NULL,
    "Phone" text NULL,
    "Position" text NULL,
    "TenantId" uuid NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_CustomerContacts" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Departments" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "DepartmentCode" varchar(50) NOT NULL,
    "DepartmentName" varchar(200) NOT NULL,
    "IsActive" boolean NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "Level" integer NOT NULL,
    "Manager" varchar(100) NOT NULL,
    "ParentDepartmentId" uuid NULL,
    "Phone" varchar(50) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_Departments" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Employees" (
    "Id" uuid NOT NULL,
    "Address" varchar(500) NOT NULL,
    "BaseSalary" numeric(18,2) NOT NULL,
    "BirthDate" timestamp NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "DepartmentId" uuid NOT NULL,
    "Email" varchar(200) NOT NULL,
    "EmployeeCode" varchar(50) NOT NULL,
    "Gender" integer NOT NULL,
    "HireDate" timestamp NOT NULL,
    "IdCard" varchar(50) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "Name" varchar(100) NOT NULL,
    "Phone" varchar(50) NOT NULL,
    "Position" varchar(100) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "Status" integer NOT NULL,
    "TerminationDate" timestamp NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_Employees" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Expenses" (
    "Id" uuid NOT NULL,
    "Amount" numeric(18,2) NOT NULL,
    "ApprovedBy" varchar(100) NOT NULL,
    "Category" integer NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Description" varchar(500) NOT NULL,
    "ExpenseDate" timestamp NOT NULL,
    "ExpenseNo" varchar(50) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "Status" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_Expenses" PRIMARY KEY ("Id")
);

CREATE TABLE erp."ExpenseAttachments" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "ExpenseId" uuid NOT NULL,
    "FileName" varchar(200) NOT NULL,
    "FilePath" varchar(500) NOT NULL,
    "FileSize" bigint NOT NULL,
    "FileType" varchar(50) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_ExpenseAttachments" PRIMARY KEY ("Id")
);

CREATE TABLE erp."FinanceDashboards" (
    "Id" uuid NOT NULL,
    "CashFlow" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "ExpenseCategories" varchar(2000) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "NetProfit" numeric(18,2) NOT NULL,
    "PaidAmount" numeric(18,2) NOT NULL,
    "ProfitMargin" numeric(18,2) NOT NULL,
    "ReceivedAmount" numeric(18,2) NOT NULL,
    "RevenueExpenseTrend" varchar(2000) NOT NULL,
    "StatDate" timestamp NOT NULL,
    "TotalExpense" numeric(18,2) NOT NULL,
    "TotalPayable" numeric(18,2) NOT NULL,
    "TotalReceivable" numeric(18,2) NOT NULL,
    "TotalRevenue" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_FinanceDashboards" PRIMARY KEY ("Id")
);

CREATE TABLE erp."InventoryBalances" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "LastUpdated" timestamp NOT NULL,
    "ProductId" uuid NOT NULL,
    "QuantityOnHand" integer NOT NULL,
    "QuantityReserved" integer NOT NULL,
    "TenantId" uuid NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WarehouseId" uuid NULL,
    CONSTRAINT "PK_InventoryBalances" PRIMARY KEY ("Id")
);

CREATE TABLE erp."InventoryCounts" (
    "Id" uuid NOT NULL,
    "CountDate" timestamp NOT NULL,
    "CountNo" varchar(50) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "Operator" varchar(100) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "Status" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WarehouseId" uuid NULL,
    CONSTRAINT "PK_InventoryCounts" PRIMARY KEY ("Id")
);

CREATE TABLE erp."InventoryCountItems" (
    "Id" uuid NOT NULL,
    "ActualQuantity" numeric(18,2) NOT NULL,
    "BookQuantity" numeric(18,2) NOT NULL,
    "CountId" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Difference" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "ProductId" uuid NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_InventoryCountItems" PRIMARY KEY ("Id")
);

CREATE TABLE erp."InventoryDashboards" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "LowStockProducts" integer NOT NULL,
    "OutOfStockProducts" integer NOT NULL,
    "SlowMovingProducts" integer NOT NULL,
    "StatDate" timestamp NOT NULL,
    "StockAlerts" varchar(2000) NOT NULL,
    "StockDistribution" varchar(2000) NOT NULL,
    "TotalProducts" integer NOT NULL,
    "TotalQuantity" numeric(18,2) NOT NULL,
    "TotalValue" numeric(18,2) NOT NULL,
    "TurnoverRate" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_InventoryDashboards" PRIMARY KEY ("Id")
);

CREATE TABLE erp."InventoryMovements" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "FromWarehouseId" uuid NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "MovementDate" timestamp NOT NULL,
    "MovementNo" varchar(50) NOT NULL,
    "Operator" varchar(100) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "Status" integer NOT NULL,
    "ToWarehouseId" uuid NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_InventoryMovements" PRIMARY KEY ("Id")
);

CREATE TABLE erp."InventoryMovementItems" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "MovementId" uuid NOT NULL,
    "ProductId" uuid NOT NULL,
    "Quantity" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_InventoryMovementItems" PRIMARY KEY ("Id")
);

CREATE TABLE erp."InventoryTransactions" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "Operator" varchar(100) NOT NULL,
    "ProductId" uuid NOT NULL,
    "Quantity" numeric(18,2) NOT NULL,
    "ReferenceNo" varchar(100) NOT NULL,
    "ReferenceType" varchar(50) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "TransactionDate" timestamp NOT NULL,
    "TransactionNo" varchar(50) NOT NULL,
    "Type" integer NOT NULL,
    "UnitCost" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WarehouseId" uuid NULL,
    CONSTRAINT "PK_InventoryTransactions" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Invoices" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "CustomerId" uuid NOT NULL,
    "Discriminator" varchar(21) NOT NULL,
    "DueDate" timestamp NOT NULL,
    "InvoiceDate" timestamp NOT NULL,
    "InvoiceNo" varchar(50) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "PaidAmount" numeric(18,2) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "SalesOrderId" uuid NULL,
    "Status" integer NOT NULL,
    "TaxAmount" numeric(18,2) NOT NULL,
    "TotalAmount" numeric(18,2) NOT NULL,
    "Type" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "PurchaseOrderId" uuid NULL,
    "SupplierId" uuid NULL,
    CONSTRAINT "PK_Invoices" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Leaves" (
    "Id" uuid NOT NULL,
    "ApprovalDate" timestamp NULL,
    "ApprovedBy" varchar(100) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Days" numeric(18,2) NOT NULL,
    "EmployeeId" uuid NOT NULL,
    "EndDate" timestamp NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "Reason" varchar(500) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "StartDate" timestamp NOT NULL,
    "Status" integer NOT NULL,
    "Type" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_Leaves" PRIMARY KEY ("Id")
);

CREATE TABLE erp."MaterialIssues" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "IssueDate" timestamp NOT NULL,
    "IssueNo" varchar(50) NOT NULL,
    "IssuedBy" varchar(100) NOT NULL,
    "ProductionOrderId" uuid NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "Status" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_MaterialIssues" PRIMARY KEY ("Id")
);

CREATE TABLE erp."MaterialIssueItems" (
    "Id" uuid NOT NULL,
    "BatchNo" varchar(100) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "IssuedQuantity" numeric(18,2) NOT NULL,
    "MaterialIssueId" uuid NOT NULL,
    "ProductId" uuid NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "RequiredQuantity" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_MaterialIssueItems" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Payments" (
    "Id" uuid NOT NULL,
    "Amount" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "InvoiceId" uuid NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "Method" integer NOT NULL,
    "PaymentDate" timestamp NOT NULL,
    "PaymentNo" varchar(50) NOT NULL,
    "ReferenceNo" varchar(100) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "Type" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_Payments" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Products" (
    "Id" uuid NOT NULL,
    "Brand" text NULL,
    "Category" text NULL,
    "CostPrice" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Description" text NULL,
    "IsActive" boolean NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "LeadTimeDays" integer NOT NULL,
    "MinPrice" numeric(18,2) NOT NULL,
    "ProductCode" varchar(450) NOT NULL,
    "ProductName" text NOT NULL,
    "SafetyStockLevel" integer NOT NULL,
    "Specifications" text NULL,
    "StandardPrice" numeric(18,2) NOT NULL,
    "TenantId" uuid NOT NULL,
    "Unit" text NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "Weight" numeric(18,2) NOT NULL,
    CONSTRAINT "PK_Products" PRIMARY KEY ("Id")
);

CREATE TABLE erp."ProductCosts" (
    "Id" uuid NOT NULL,
    "CostDate" timestamp NOT NULL,
    "CostMethod" varchar(50) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "LaborCost" numeric(18,2) NOT NULL,
    "MaterialCost" numeric(18,2) NOT NULL,
    "OverheadCost" numeric(18,2) NOT NULL,
    "ProductId" uuid NOT NULL,
    "TotalCost" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_ProductCosts" PRIMARY KEY ("Id")
);

CREATE TABLE erp."ProductionDashboards" (
    "Id" uuid NOT NULL,
    "CompletedQuantity" numeric(18,2) NOT NULL,
    "CompletionRate" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "DefectiveQuantity" numeric(18,2) NOT NULL,
    "EquipmentUtilization" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "PlannedQuantity" numeric(18,2) NOT NULL,
    "ProductionTrend" varchar(2000) NOT NULL,
    "QualifiedQuantity" numeric(18,2) NOT NULL,
    "QualityRate" numeric(18,2) NOT NULL,
    "StatDate" timestamp NOT NULL,
    "TotalProductionOrders" integer NOT NULL,
    "TotalWorkOrders" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WorkOrderStatus" varchar(2000) NOT NULL,
    CONSTRAINT "PK_ProductionDashboards" PRIMARY KEY ("Id")
);

CREATE TABLE erp."ProductionOrders" (
    "Id" uuid NOT NULL,
    "BomId" uuid NULL,
    "CompletedQuantity" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "EndDate" timestamp NULL,
    "IsDeleted" boolean NOT NULL,
    "OrderNo" varchar(50) NOT NULL,
    "PlannedQuantity" numeric(18,2) NOT NULL,
    "ProductId" uuid NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "RoutingId" uuid NULL,
    "SalesOrderId" uuid NULL,
    "StartDate" timestamp NOT NULL,
    "Status" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WorkCenter" varchar(100) NOT NULL,
    CONSTRAINT "PK_ProductionOrders" PRIMARY KEY ("Id")
);

CREATE TABLE erp."ProductionOrderItems" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "IssuedQuantity" numeric(18,2) NOT NULL,
    "ProductId" uuid NOT NULL,
    "ProductionOrderId" uuid NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "RequiredQuantity" numeric(18,2) NOT NULL,
    "ReturnedQuantity" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_ProductionOrderItems" PRIMARY KEY ("Id")
);

CREATE TABLE erp."PurchaseOrders" (
    "Id" uuid NOT NULL,
    "ActualDeliveryDate" timestamp NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Currency" varchar(10) NOT NULL,
    "DiscountAmount" numeric(18,2) NOT NULL,
    "ExpectedDeliveryDate" timestamp NULL,
    "FinalAmount" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "OrderDate" timestamp NOT NULL,
    "OrderNo" varchar(50) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "SalesOrderId" uuid NULL,
    "Status" integer NOT NULL,
    "SupplierId" uuid NOT NULL,
    "TaxAmount" numeric(18,2) NOT NULL,
    "TotalAmount" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_PurchaseOrders" PRIMARY KEY ("Id")
);

CREATE TABLE erp."PurchaseOrderItems" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "LineAmount" numeric(18,2) NOT NULL,
    "ProductId" uuid NOT NULL,
    "PurchaseOrderId" uuid NOT NULL,
    "Quantity" numeric(18,2) NOT NULL,
    "ReceivedQuantity" numeric(18,2) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "TaxRate" numeric(18,2) NOT NULL,
    "UnitPrice" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_PurchaseOrderItems" PRIMARY KEY ("Id")
);

CREATE TABLE erp."PurchaseReceipts" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "Operator" varchar(100) NOT NULL,
    "PurchaseOrderId" uuid NOT NULL,
    "ReceiptDate" timestamp NOT NULL,
    "ReceiptNo" varchar(50) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "Status" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WarehouseCode" varchar(50) NOT NULL,
    CONSTRAINT "PK_PurchaseReceipts" PRIMARY KEY ("Id")
);

CREATE TABLE erp."PurchaseReceiptItems" (
    "Id" uuid NOT NULL,
    "BatchNo" varchar(100) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "DefectiveQuantity" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "ProductId" uuid NOT NULL,
    "PurchaseOrderItemId" uuid NOT NULL,
    "QualifiedQuantity" numeric(18,2) NOT NULL,
    "Quantity" numeric(18,2) NOT NULL,
    "ReceiptId" uuid NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_PurchaseReceiptItems" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Routings" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsActive" boolean NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "ProductId" uuid NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "RoutingCode" varchar(50) NOT NULL,
    "RoutingName" varchar(200) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_Routings" PRIMARY KEY ("Id")
);

CREATE TABLE erp."RoutingOperations" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Description" varchar(500) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "OperationName" varchar(200) NOT NULL,
    "RoutingId" uuid NOT NULL,
    "Sequence" integer NOT NULL,
    "StandardTime" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WorkCenter" varchar(100) NOT NULL,
    CONSTRAINT "PK_RoutingOperations" PRIMARY KEY ("Id")
);

CREATE TABLE erp."SalaryRecords" (
    "Id" uuid NOT NULL,
    "Allowance" numeric(18,2) NOT NULL,
    "BaseSalary" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Deduction" numeric(18,2) NOT NULL,
    "EmployeeId" uuid NOT NULL,
    "HousingFund" numeric(18,2) NOT NULL,
    "IncomeTax" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "NetSalary" numeric(18,2) NOT NULL,
    "OvertimePay" numeric(18,2) NOT NULL,
    "PaymentDate" timestamp NOT NULL,
    "PerformanceSalary" numeric(18,2) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "SalaryMonth" varchar(7) NOT NULL,
    "SocialSecurity" numeric(18,2) NOT NULL,
    "Status" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_SalaryRecords" PRIMARY KEY ("Id")
);

CREATE TABLE erp."SalesDashboards" (
    "Id" uuid NOT NULL,
    "CompletedOrders" integer NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "GrowthRate" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "NewCustomers" integer NOT NULL,
    "SalesTrend" varchar(2000) NOT NULL,
    "ShippedOrders" integer NOT NULL,
    "StatDate" timestamp NOT NULL,
    "TopProducts" varchar(2000) NOT NULL,
    "TotalCustomers" integer NOT NULL,
    "TotalOrderAmount" numeric(18,2) NOT NULL,
    "TotalOrders" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_SalesDashboards" PRIMARY KEY ("Id")
);

CREATE TABLE erp."SalesOrders" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "CustomerId" uuid NOT NULL,
    "DeliveryDate" timestamp NULL,
    "DiscountAmount" numeric(18,2) NOT NULL,
    "GrossMargin" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "NetAmount" numeric(18,2) NOT NULL,
    "Notes" text NULL,
    "OrderDate" timestamp NOT NULL,
    "OrderNumber" varchar(450) NOT NULL,
    "PaymentTerms" text NULL,
    "SalesPerson" text NULL,
    "ShippingAddress" text NULL,
    "Status" integer NOT NULL,
    "TaxAmount" numeric(18,2) NOT NULL,
    "TenantId" uuid NOT NULL,
    "TotalAmount" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_SalesOrders" PRIMARY KEY ("Id")
);

CREATE TABLE erp."SalesOrderItems" (
    "Id" uuid NOT NULL,
    "CostPrice" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Discount" numeric(18,2) NOT NULL,
    "GrossMargin" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "LineTotal" numeric(18,2) NOT NULL,
    "Notes" text NULL,
    "ProductId" uuid NOT NULL,
    "Quantity" integer NOT NULL,
    "SalesOrderId" uuid NOT NULL,
    "TenantId" uuid NOT NULL,
    "UnitPrice" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "ProductNameAtOrder" text NULL,
    "ProductCodeAtOrder" text NULL,
    "UnitAtOrder" text NULL,
    CONSTRAINT "PK_SalesOrderItems" PRIMARY KEY ("Id")
);

CREATE TABLE erp."SalesQuotations" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "CustomerId" uuid NOT NULL,
    "DiscountAmount" numeric(18,2) NOT NULL,
    "GrossMargin" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "NetAmount" numeric(18,2) NOT NULL,
    "Notes" text NULL,
    "QuotationDate" timestamp NOT NULL,
    "QuotationNumber" text NOT NULL,
    "SalesPerson" text NULL,
    "Status" integer NOT NULL,
    "TaxAmount" numeric(18,2) NOT NULL,
    "TenantId" uuid NOT NULL,
    "TotalAmount" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "ValidUntil" timestamp NULL,
    CONSTRAINT "PK_SalesQuotations" PRIMARY KEY ("Id")
);

CREATE TABLE erp."SalesQuotationItems" (
    "Id" uuid NOT NULL,
    "CostPrice" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Discount" numeric(18,2) NOT NULL,
    "GrossMargin" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "LineTotal" numeric(18,2) NOT NULL,
    "Notes" text NULL,
    "ProductId" uuid NOT NULL,
    "Quantity" integer NOT NULL,
    "SalesQuotationId" uuid NOT NULL,
    "TenantId" uuid NOT NULL,
    "UnitPrice" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_SalesQuotationItems" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Suppliers" (
    "Id" uuid NOT NULL,
    "Address" varchar(500) NOT NULL,
    "BankAccount" varchar(100) NOT NULL,
    "BankName" varchar(200) NOT NULL,
    "ContactEmail" varchar(200) NOT NULL,
    "ContactPerson" varchar(100) NOT NULL,
    "ContactPhone" varchar(50) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "CreditLimit" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "Level" integer NOT NULL,
    "PaymentTerms" integer NOT NULL,
    "Status" integer NOT NULL,
    "SupplierCode" varchar(50) NOT NULL,
    "SupplierName" varchar(200) NOT NULL,
    "TaxNumber" varchar(50) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_Suppliers" PRIMARY KEY ("Id")
);

CREATE TABLE erp."SupplierContacts" (
    "Id" uuid NOT NULL,
    "ContactName" varchar(100) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "Email" varchar(200) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "IsPrimary" boolean NOT NULL,
    "Phone" varchar(50) NOT NULL,
    "Position" varchar(100) NOT NULL,
    "SupplierId" uuid NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_SupplierContacts" PRIMARY KEY ("Id")
);

CREATE TABLE erp."SupplierProductPrices" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "EffectiveDate" timestamp NOT NULL,
    "ExpiryDate" timestamp NULL,
    "IsActive" boolean NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "MinOrderQuantity" numeric(18,2) NOT NULL,
    "ProductId" uuid NOT NULL,
    "SupplierId" uuid NOT NULL,
    "UnitPrice" numeric(18,2) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    CONSTRAINT "PK_SupplierProductPrices" PRIMARY KEY ("Id")
);

CREATE TABLE erp."Warehouses" (
    "Id" uuid NOT NULL,
    "Address" varchar(500) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsActive" boolean NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "Manager" varchar(100) NOT NULL,
    "Phone" varchar(50) NOT NULL,
    "Type" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WarehouseCode" varchar(50) NOT NULL,
    "WarehouseName" varchar(200) NOT NULL,
    CONSTRAINT "PK_Warehouses" PRIMARY KEY ("Id")
);

CREATE TABLE erp."WarehouseZones" (
    "Id" uuid NOT NULL,
    "Capacity" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    "Type" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WarehouseId" uuid NOT NULL,
    "ZoneCode" varchar(50) NOT NULL,
    "ZoneName" varchar(200) NOT NULL,
    CONSTRAINT "PK_WarehouseZones" PRIMARY KEY ("Id")
);

CREATE TABLE erp."WorkOrders" (
    "Id" uuid NOT NULL,
    "AssignedTo" varchar(100) NOT NULL,
    "CompletedQuantity" numeric(18,2) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "DefectiveQuantity" numeric(18,2) NOT NULL,
    "EndDate" timestamp NULL,
    "IsDeleted" boolean NOT NULL,
    "OperationName" varchar(200) NOT NULL,
    "PlannedQuantity" numeric(18,2) NOT NULL,
    "ProductionOrderId" uuid NOT NULL,
    "QualifiedQuantity" numeric(18,2) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "RoutingOperationId" uuid NULL,
    "StartDate" timestamp NULL,
    "Status" integer NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WorkCenter" varchar(100) NOT NULL,
    "WorkOrderNo" varchar(50) NOT NULL,
    CONSTRAINT "PK_WorkOrders" PRIMARY KEY ("Id")
);

CREATE TABLE erp."WorkOrderReports" (
    "Id" uuid NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "DefectiveQuantity" numeric(18,2) NOT NULL,
    "IsDeleted" boolean NOT NULL,
    "QualifiedQuantity" numeric(18,2) NOT NULL,
    "Remark" varchar(500) NOT NULL,
    "ReportQuantity" numeric(18,2) NOT NULL,
    "ReportTime" timestamp NOT NULL,
    "ReportedBy" varchar(100) NOT NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "WorkOrderId" uuid NOT NULL,
    CONSTRAINT "PK_WorkOrderReports" PRIMARY KEY ("Id")
);

CREATE UNIQUE INDEX ux_accountspayable_payableno ON erp."AccountsPayable" ("PayableNo");
CREATE INDEX ix_accountspayable_purchaseinvoiceid ON erp."AccountsPayable" ("PurchaseInvoiceId");
CREATE INDEX ix_accountspayable_supplierid_duedate ON erp."AccountsPayable" ("SupplierId", "DueDate");
CREATE INDEX ix_accountsreceivable_invoiceid ON erp."AccountsReceivable" ("InvoiceId");
CREATE UNIQUE INDEX ux_accountsreceivable_receivableno ON erp."AccountsReceivable" ("ReceivableNo");
CREATE INDEX ix_accountsreceivable_customerid_duedate ON erp."AccountsReceivable" ("CustomerId", "DueDate");
CREATE INDEX ix_attendances_employeeid_attendancedate ON erp."Attendances" ("EmployeeId", "AttendanceDate");
CREATE UNIQUE INDEX ux_billofmaterials_bomcode ON erp."BillOfMaterials" ("BomCode");
CREATE INDEX ix_billofmaterials_parentproductid_version ON erp."BillOfMaterials" ("ParentProductId", "Version");
CREATE INDEX ix_bomitems_bomid ON erp."BomItems" ("BomId");
CREATE INDEX ix_bomitems_componentproductid ON erp."BomItems" ("ComponentProductId");
CREATE INDEX ix_conversationmessages_conversationid ON erp."ConversationMessages" ("ConversationId");
CREATE INDEX ix_conversationmessages_conversationid_createdat ON erp."ConversationMessages" ("ConversationId", "CreatedAt");
CREATE UNIQUE INDEX ux_customers_tenantid_customercode ON erp."Customers" ("TenantId", "CustomerCode");
CREATE INDEX ix_customercontacts_customerid ON erp."CustomerContacts" ("CustomerId");
CREATE UNIQUE INDEX ux_departments_departmentcode ON erp."Departments" ("DepartmentCode");
CREATE INDEX ix_departments_parentdepartmentid ON erp."Departments" ("ParentDepartmentId");
CREATE INDEX ix_employees_departmentid ON erp."Employees" ("DepartmentId");
CREATE UNIQUE INDEX ux_employees_employeecode ON erp."Employees" ("EmployeeCode");
CREATE UNIQUE INDEX ux_expenses_expenseno ON erp."Expenses" ("ExpenseNo");
CREATE INDEX ix_expenses_category_expensedate ON erp."Expenses" ("Category", "ExpenseDate");
CREATE INDEX ix_expenseattachments_expenseid ON erp."ExpenseAttachments" ("ExpenseId");
CREATE UNIQUE INDEX ux_financedashboards_statdate ON erp."FinanceDashboards" ("StatDate");
CREATE INDEX ix_inventorybalances_productid ON erp."InventoryBalances" ("ProductId");
CREATE UNIQUE INDEX ux_inventorycounts_countno ON erp."InventoryCounts" ("CountNo");
CREATE INDEX ix_inventorycounts_warehouseid ON erp."InventoryCounts" ("WarehouseId");
CREATE INDEX ix_inventorycountitems_countid ON erp."InventoryCountItems" ("CountId");
CREATE INDEX ix_inventorycountitems_productid ON erp."InventoryCountItems" ("ProductId");
CREATE UNIQUE INDEX ux_inventorydashboards_statdate ON erp."InventoryDashboards" ("StatDate");
CREATE UNIQUE INDEX ux_inventorymovements_movementno ON erp."InventoryMovements" ("MovementNo");
CREATE INDEX ix_inventorymovements_towarehouseid ON erp."InventoryMovements" ("ToWarehouseId");
CREATE INDEX ix_inventorymovements_fromwarehouseid_towarehouseid ON erp."InventoryMovements" ("FromWarehouseId", "ToWarehouseId");
CREATE INDEX ix_inventorymovementitems_movementid ON erp."InventoryMovementItems" ("MovementId");
CREATE INDEX ix_inventorymovementitems_productid ON erp."InventoryMovementItems" ("ProductId");
CREATE UNIQUE INDEX ux_inventorytransactions_transactionno ON erp."InventoryTransactions" ("TransactionNo");
CREATE INDEX ix_inventorytransactions_warehouseid ON erp."InventoryTransactions" ("WarehouseId");
CREATE INDEX ix_inventorytransactions_productid_transactiondate ON erp."InventoryTransactions" ("ProductId", "TransactionDate");
CREATE UNIQUE INDEX ux_invoices_invoiceno ON erp."Invoices" ("InvoiceNo");
CREATE INDEX ix_invoices_salesorderid ON erp."Invoices" ("SalesOrderId");
CREATE INDEX ix_invoices_customerid_invoicedate ON erp."Invoices" ("CustomerId", "InvoiceDate");
CREATE INDEX ix_invoices_purchaseorderid ON erp."Invoices" ("PurchaseOrderId");
CREATE INDEX ix_invoices_supplierid ON erp."Invoices" ("SupplierId");
CREATE INDEX ix_leaves_employeeid_startdate ON erp."Leaves" ("EmployeeId", "StartDate");
CREATE UNIQUE INDEX ux_materialissues_issueno ON erp."MaterialIssues" ("IssueNo");
CREATE INDEX ix_materialissues_productionorderid ON erp."MaterialIssues" ("ProductionOrderId");
CREATE INDEX ix_materialissueitems_materialissueid ON erp."MaterialIssueItems" ("MaterialIssueId");
CREATE INDEX ix_materialissueitems_productid ON erp."MaterialIssueItems" ("ProductId");
CREATE INDEX ix_payments_invoiceid ON erp."Payments" ("InvoiceId");
CREATE UNIQUE INDEX ux_payments_paymentno ON erp."Payments" ("PaymentNo");
CREATE UNIQUE INDEX ux_products_tenantid_productcode ON erp."Products" ("TenantId", "ProductCode");
CREATE INDEX ix_productcosts_productid_costdate ON erp."ProductCosts" ("ProductId", "CostDate");
CREATE UNIQUE INDEX ux_productiondashboards_statdate ON erp."ProductionDashboards" ("StatDate");
CREATE INDEX ix_productionorders_bomid ON erp."ProductionOrders" ("BomId");
CREATE UNIQUE INDEX ux_productionorders_orderno ON erp."ProductionOrders" ("OrderNo");
CREATE INDEX ix_productionorders_routingid ON erp."ProductionOrders" ("RoutingId");
CREATE INDEX ix_productionorders_salesorderid ON erp."ProductionOrders" ("SalesOrderId");
CREATE INDEX ix_productionorders_productid_status ON erp."ProductionOrders" ("ProductId", "Status");
CREATE INDEX ix_productionorderitems_productid ON erp."ProductionOrderItems" ("ProductId");
CREATE INDEX ix_productionorderitems_productionorderid ON erp."ProductionOrderItems" ("ProductionOrderId");
CREATE UNIQUE INDEX ux_purchaseorders_orderno ON erp."PurchaseOrders" ("OrderNo");
CREATE INDEX ix_purchaseorders_salesorderid ON erp."PurchaseOrders" ("SalesOrderId");
CREATE INDEX ix_purchaseorders_supplierid ON erp."PurchaseOrders" ("SupplierId");
CREATE INDEX ix_purchaseorderitems_productid ON erp."PurchaseOrderItems" ("ProductId");
CREATE INDEX ix_purchaseorderitems_purchaseorderid ON erp."PurchaseOrderItems" ("PurchaseOrderId");
CREATE INDEX ix_purchasereceipts_purchaseorderid ON erp."PurchaseReceipts" ("PurchaseOrderId");
CREATE UNIQUE INDEX ux_purchasereceipts_receiptno ON erp."PurchaseReceipts" ("ReceiptNo");
CREATE INDEX ix_purchasereceiptitems_productid ON erp."PurchaseReceiptItems" ("ProductId");
CREATE INDEX ix_purchasereceiptitems_receiptid ON erp."PurchaseReceiptItems" ("ReceiptId");
CREATE INDEX ix_routings_productid ON erp."Routings" ("ProductId");
CREATE UNIQUE INDEX ux_routings_routingcode ON erp."Routings" ("RoutingCode");
CREATE INDEX ix_routingoperations_routingid ON erp."RoutingOperations" ("RoutingId");
CREATE UNIQUE INDEX ux_salaryrecords_employeeid_salarymonth ON erp."SalaryRecords" ("EmployeeId", "SalaryMonth");
CREATE UNIQUE INDEX ux_salesdashboards_statdate ON erp."SalesDashboards" ("StatDate");
CREATE INDEX ix_salesorders_customerid ON erp."SalesOrders" ("CustomerId");
CREATE UNIQUE INDEX ux_salesorders_tenantid_ordernumber ON erp."SalesOrders" ("TenantId", "OrderNumber");
CREATE INDEX ix_salesorderitems_productid ON erp."SalesOrderItems" ("ProductId");
CREATE INDEX ix_salesorderitems_salesorderid ON erp."SalesOrderItems" ("SalesOrderId");
CREATE INDEX ix_salesquotations_customerid ON erp."SalesQuotations" ("CustomerId");
CREATE INDEX ix_salesquotationitems_productid ON erp."SalesQuotationItems" ("ProductId");
CREATE INDEX ix_salesquotationitems_salesquotationid ON erp."SalesQuotationItems" ("SalesQuotationId");
CREATE UNIQUE INDEX ux_suppliers_suppliercode ON erp."Suppliers" ("SupplierCode");
CREATE INDEX ix_suppliers_suppliername ON erp."Suppliers" ("SupplierName");
CREATE INDEX ix_suppliercontacts_supplierid ON erp."SupplierContacts" ("SupplierId");
CREATE INDEX ix_supplierproductprices_productid ON erp."SupplierProductPrices" ("ProductId");
CREATE INDEX ix_supplierproductprices_supplierid_productid ON erp."SupplierProductPrices" ("SupplierId", "ProductId");
CREATE UNIQUE INDEX ux_warehouses_warehousecode ON erp."Warehouses" ("WarehouseCode");
CREATE INDEX ix_warehouses_warehousename ON erp."Warehouses" ("WarehouseName");
CREATE UNIQUE INDEX ux_warehousezones_warehouseid_zonecode ON erp."WarehouseZones" ("WarehouseId", "ZoneCode");
CREATE INDEX ix_workorders_productionorderid ON erp."WorkOrders" ("ProductionOrderId");
CREATE INDEX ix_workorders_routingoperationid ON erp."WorkOrders" ("RoutingOperationId");
CREATE UNIQUE INDEX ux_workorders_workorderno ON erp."WorkOrders" ("WorkOrderNo");
CREATE INDEX ix_workorderreports_workorderid ON erp."WorkOrderReports" ("WorkOrderId");

ALTER TABLE erp."AccountsPayable"
    ADD CONSTRAINT fk_accountspayable_purchaseinvoiceid
    FOREIGN KEY ("PurchaseInvoiceId")
    REFERENCES erp."Invoices" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."AccountsPayable"
    ADD CONSTRAINT fk_accountspayable_supplierid
    FOREIGN KEY ("SupplierId")
    REFERENCES erp."Suppliers" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."AccountsReceivable"
    ADD CONSTRAINT fk_accountsreceivable_customerid
    FOREIGN KEY ("CustomerId")
    REFERENCES erp."Customers" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."AccountsReceivable"
    ADD CONSTRAINT fk_accountsreceivable_invoiceid
    FOREIGN KEY ("InvoiceId")
    REFERENCES erp."Invoices" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."Attendances"
    ADD CONSTRAINT fk_attendances_employeeid
    FOREIGN KEY ("EmployeeId")
    REFERENCES erp."Employees" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."BillOfMaterials"
    ADD CONSTRAINT fk_billofmaterials_parentproductid
    FOREIGN KEY ("ParentProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."BomItems"
    ADD CONSTRAINT fk_bomitems_bomid
    FOREIGN KEY ("BomId")
    REFERENCES erp."BillOfMaterials" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."BomItems"
    ADD CONSTRAINT fk_bomitems_componentproductid
    FOREIGN KEY ("ComponentProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."CustomerContacts"
    ADD CONSTRAINT fk_customercontacts_customerid
    FOREIGN KEY ("CustomerId")
    REFERENCES erp."Customers" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."Departments"
    ADD CONSTRAINT fk_departments_parentdepartmentid
    FOREIGN KEY ("ParentDepartmentId")
    REFERENCES erp."Departments" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."Employees"
    ADD CONSTRAINT fk_employees_departmentid
    FOREIGN KEY ("DepartmentId")
    REFERENCES erp."Departments" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."ExpenseAttachments"
    ADD CONSTRAINT fk_expenseattachments_expenseid
    FOREIGN KEY ("ExpenseId")
    REFERENCES erp."Expenses" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."InventoryBalances"
    ADD CONSTRAINT fk_inventorybalances_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."InventoryCounts"
    ADD CONSTRAINT fk_inventorycounts_warehouseid
    FOREIGN KEY ("WarehouseId")
    REFERENCES erp."Warehouses" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."InventoryCountItems"
    ADD CONSTRAINT fk_inventorycountitems_countid
    FOREIGN KEY ("CountId")
    REFERENCES erp."InventoryCounts" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."InventoryCountItems"
    ADD CONSTRAINT fk_inventorycountitems_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."InventoryMovements"
    ADD CONSTRAINT fk_inventorymovements_fromwarehouseid
    FOREIGN KEY ("FromWarehouseId")
    REFERENCES erp."Warehouses" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."InventoryMovements"
    ADD CONSTRAINT fk_inventorymovements_towarehouseid
    FOREIGN KEY ("ToWarehouseId")
    REFERENCES erp."Warehouses" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."InventoryMovementItems"
    ADD CONSTRAINT fk_inventorymovementitems_movementid
    FOREIGN KEY ("MovementId")
    REFERENCES erp."InventoryMovements" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."InventoryMovementItems"
    ADD CONSTRAINT fk_inventorymovementitems_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."InventoryTransactions"
    ADD CONSTRAINT fk_inventorytransactions_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."InventoryTransactions"
    ADD CONSTRAINT fk_inventorytransactions_warehouseid
    FOREIGN KEY ("WarehouseId")
    REFERENCES erp."Warehouses" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."Invoices"
    ADD CONSTRAINT fk_invoices_customerid
    FOREIGN KEY ("CustomerId")
    REFERENCES erp."Customers" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."Invoices"
    ADD CONSTRAINT fk_invoices_salesorderid
    FOREIGN KEY ("SalesOrderId")
    REFERENCES erp."SalesOrders" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."Invoices"
    ADD CONSTRAINT fk_invoices_purchaseorderid
    FOREIGN KEY ("PurchaseOrderId")
    REFERENCES erp."PurchaseOrders" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."Invoices"
    ADD CONSTRAINT fk_invoices_supplierid
    FOREIGN KEY ("SupplierId")
    REFERENCES erp."Suppliers" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."Leaves"
    ADD CONSTRAINT fk_leaves_employeeid
    FOREIGN KEY ("EmployeeId")
    REFERENCES erp."Employees" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."MaterialIssues"
    ADD CONSTRAINT fk_materialissues_productionorderid
    FOREIGN KEY ("ProductionOrderId")
    REFERENCES erp."ProductionOrders" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."MaterialIssueItems"
    ADD CONSTRAINT fk_materialissueitems_materialissueid
    FOREIGN KEY ("MaterialIssueId")
    REFERENCES erp."MaterialIssues" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."MaterialIssueItems"
    ADD CONSTRAINT fk_materialissueitems_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."Payments"
    ADD CONSTRAINT fk_payments_invoiceid
    FOREIGN KEY ("InvoiceId")
    REFERENCES erp."Invoices" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."ProductCosts"
    ADD CONSTRAINT fk_productcosts_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."ProductionOrders"
    ADD CONSTRAINT fk_productionorders_bomid
    FOREIGN KEY ("BomId")
    REFERENCES erp."BillOfMaterials" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."ProductionOrders"
    ADD CONSTRAINT fk_productionorders_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."ProductionOrders"
    ADD CONSTRAINT fk_productionorders_routingid
    FOREIGN KEY ("RoutingId")
    REFERENCES erp."Routings" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."ProductionOrders"
    ADD CONSTRAINT fk_productionorders_salesorderid
    FOREIGN KEY ("SalesOrderId")
    REFERENCES erp."SalesOrders" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."ProductionOrderItems"
    ADD CONSTRAINT fk_productionorderitems_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."ProductionOrderItems"
    ADD CONSTRAINT fk_productionorderitems_productionorderid
    FOREIGN KEY ("ProductionOrderId")
    REFERENCES erp."ProductionOrders" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."PurchaseOrders"
    ADD CONSTRAINT fk_purchaseorders_salesorderid
    FOREIGN KEY ("SalesOrderId")
    REFERENCES erp."SalesOrders" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."PurchaseOrders"
    ADD CONSTRAINT fk_purchaseorders_supplierid
    FOREIGN KEY ("SupplierId")
    REFERENCES erp."Suppliers" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."PurchaseOrderItems"
    ADD CONSTRAINT fk_purchaseorderitems_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."PurchaseOrderItems"
    ADD CONSTRAINT fk_purchaseorderitems_purchaseorderid
    FOREIGN KEY ("PurchaseOrderId")
    REFERENCES erp."PurchaseOrders" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."PurchaseReceipts"
    ADD CONSTRAINT fk_purchasereceipts_purchaseorderid
    FOREIGN KEY ("PurchaseOrderId")
    REFERENCES erp."PurchaseOrders" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."PurchaseReceiptItems"
    ADD CONSTRAINT fk_purchasereceiptitems_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."PurchaseReceiptItems"
    ADD CONSTRAINT fk_purchasereceiptitems_receiptid
    FOREIGN KEY ("ReceiptId")
    REFERENCES erp."PurchaseReceipts" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."Routings"
    ADD CONSTRAINT fk_routings_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."RoutingOperations"
    ADD CONSTRAINT fk_routingoperations_routingid
    FOREIGN KEY ("RoutingId")
    REFERENCES erp."Routings" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."SalaryRecords"
    ADD CONSTRAINT fk_salaryrecords_employeeid
    FOREIGN KEY ("EmployeeId")
    REFERENCES erp."Employees" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."SalesOrders"
    ADD CONSTRAINT fk_salesorders_customerid
    FOREIGN KEY ("CustomerId")
    REFERENCES erp."Customers" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."SalesOrderItems"
    ADD CONSTRAINT fk_salesorderitems_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."SalesOrderItems"
    ADD CONSTRAINT fk_salesorderitems_salesorderid
    FOREIGN KEY ("SalesOrderId")
    REFERENCES erp."SalesOrders" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."SalesQuotations"
    ADD CONSTRAINT fk_salesquotations_customerid
    FOREIGN KEY ("CustomerId")
    REFERENCES erp."Customers" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."SalesQuotationItems"
    ADD CONSTRAINT fk_salesquotationitems_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."SalesQuotationItems"
    ADD CONSTRAINT fk_salesquotationitems_salesquotationid
    FOREIGN KEY ("SalesQuotationId")
    REFERENCES erp."SalesQuotations" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."SupplierContacts"
    ADD CONSTRAINT fk_suppliercontacts_supplierid
    FOREIGN KEY ("SupplierId")
    REFERENCES erp."Suppliers" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."SupplierProductPrices"
    ADD CONSTRAINT fk_supplierproductprices_productid
    FOREIGN KEY ("ProductId")
    REFERENCES erp."Products" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."SupplierProductPrices"
    ADD CONSTRAINT fk_supplierproductprices_supplierid
    FOREIGN KEY ("SupplierId")
    REFERENCES erp."Suppliers" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."WarehouseZones"
    ADD CONSTRAINT fk_warehousezones_warehouseid
    FOREIGN KEY ("WarehouseId")
    REFERENCES erp."Warehouses" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."WorkOrders"
    ADD CONSTRAINT fk_workorders_productionorderid
    FOREIGN KEY ("ProductionOrderId")
    REFERENCES erp."ProductionOrders" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."WorkOrders"
    ADD CONSTRAINT fk_workorders_routingoperationid
    FOREIGN KEY ("RoutingOperationId")
    REFERENCES erp."RoutingOperations" ("Id")
    ON DELETE NO ACTION;
ALTER TABLE erp."WorkOrderReports"
    ADD CONSTRAINT fk_workorderreports_workorderid
    FOREIGN KEY ("WorkOrderId")
    REFERENCES erp."WorkOrders" ("Id")
    ON DELETE NO ACTION;

COMMENT ON COLUMN erp."Invoices"."PurchaseOrderId" IS '采购发票与销售发票共用本表，此列只在对应类型的行上有值。';
COMMENT ON COLUMN erp."Invoices"."SupplierId" IS '采购发票与销售发票共用本表，此列只在对应类型的行上有值。';
COMMENT ON COLUMN erp."SalesOrderItems"."ProductNameAtOrder" IS '下单时复制的产品名称。产品改名或删除后不回写。';
COMMENT ON COLUMN erp."SalesOrderItems"."ProductCodeAtOrder" IS '下单时复制的产品编码。';
COMMENT ON COLUMN erp."SalesOrderItems"."UnitAtOrder" IS '下单时复制的计量单位。';
