package com.ainativeerp.mapper.dashboard;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.ainativeerp.model.dashboard.BoardRow;
import com.ainativeerp.model.dashboard.DashboardBoards;
import com.ainativeerp.model.dashboard.DashboardFacts;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface DashboardMapper {

    String RANGE = """
            AND "OrderDate" >= CAST(#{start,jdbcType=TIMESTAMP} AS timestamp)
            AND "OrderDate" < CAST(#{end,jdbcType=TIMESTAMP} AS timestamp)
            """;

    @Select("""
            SELECT
                "StatDate" AS statDate,
                "TotalOrders" AS totalOrders,
                "TotalOrderAmount" AS totalOrderAmount,
                "GrowthRate" AS growthRate,
                "TotalCustomers" AS totalCustomers,
                "NewCustomers" AS newCustomers
            FROM "SalesDashboards"
            WHERE "IsDeleted" = FALSE
            ORDER BY "StatDate" DESC
            LIMIT 1
            """)
    DashboardBoards.Sales selectLatestSales();

    @Select("""
            SELECT
                "TotalProducts" AS totalProducts,
                "TotalValue" AS totalValue,
                "TurnoverRate" AS turnoverRate,
                "LowStockProducts" AS lowStockProducts,
                "OutOfStockProducts" AS outOfStockProducts
            FROM "InventoryDashboards"
            WHERE "IsDeleted" = FALSE
            ORDER BY "StatDate" DESC
            LIMIT 1
            """)
    DashboardBoards.Inventory selectLatestInventory();

    @Select("""
            SELECT
                "TotalProductionOrders" AS totalProductionOrders,
                "CompletionRate" AS completionRate,
                "QualityRate" AS qualityRate,
                "EquipmentUtilization" AS equipmentUtilization
            FROM "ProductionDashboards"
            WHERE "IsDeleted" = FALSE
            ORDER BY "StatDate" DESC
            LIMIT 1
            """)
    DashboardBoards.Production selectLatestProduction();

    @Select("""
            SELECT
                "TotalRevenue" AS totalRevenue,
                "NetProfit" AS netProfit,
                "ProfitMargin" AS profitMargin,
                "CashFlow" AS cashFlow,
                "TotalReceivable" AS totalReceivable,
                "TotalPayable" AS totalPayable
            FROM "FinanceDashboards"
            WHERE "IsDeleted" = FALSE
            ORDER BY "StatDate" DESC
            LIMIT 1
            """)
    DashboardBoards.Finance selectLatestFinance();

    @Select("""
            SELECT
                "Id"::text AS id,
                "StatDate" AS statDate,
                "CreatedAt" AS createdAt,
                "CreatedBy" AS createdBy,
                "UpdatedAt" AS updatedAt,
                "UpdatedBy" AS updatedBy,
                "IsDeleted" AS deleted,
                "TotalOrders" AS totalOrders,
                "TotalOrderAmount" AS totalOrderAmount,
                "ShippedOrders" AS shippedOrders,
                "CompletedOrders" AS completedOrders,
                "TotalCustomers" AS totalCustomers,
                "NewCustomers" AS newCustomers,
                "TopProducts" AS topProducts,
                "SalesTrend" AS salesTrend,
                "GrowthRate" AS growthRate
            FROM "SalesDashboards"
            WHERE "StatDate" = CAST(#{statDate,jdbcType=TIMESTAMP} AS timestamp)
            LIMIT 1
            """)
    BoardRow selectSalesOn(@Param("statDate") LocalDateTime statDate);

    @Select("""
            SELECT
                "Id"::text AS id,
                "StatDate" AS statDate,
                "CreatedAt" AS createdAt,
                "CreatedBy" AS createdBy,
                "UpdatedAt" AS updatedAt,
                "UpdatedBy" AS updatedBy,
                "IsDeleted" AS deleted,
                "TotalOrders" AS totalOrders,
                "TotalOrderAmount" AS totalOrderAmount,
                "ShippedOrders" AS shippedOrders,
                "CompletedOrders" AS completedOrders,
                "TotalCustomers" AS totalCustomers,
                "NewCustomers" AS newCustomers,
                "TopProducts" AS topProducts,
                "SalesTrend" AS salesTrend,
                "GrowthRate" AS growthRate
            FROM "SalesDashboards"
            ORDER BY "StatDate" DESC
            LIMIT 1
            """)
    BoardRow selectLatestSalesBoard();

    @Select("""
            SELECT
                "Id"::text AS id,
                "StatDate" AS statDate,
                "CreatedAt" AS createdAt,
                "CreatedBy" AS createdBy,
                "UpdatedAt" AS updatedAt,
                "UpdatedBy" AS updatedBy,
                "IsDeleted" AS deleted,
                "TotalProducts" AS totalProducts,
                "TotalQuantity" AS totalQuantity,
                "TotalValue" AS totalValue,
                "LowStockProducts" AS lowStockProducts,
                "OutOfStockProducts" AS outOfStockProducts,
                "SlowMovingProducts" AS slowMovingProducts,
                "TurnoverRate" AS turnoverRate,
                "StockAlerts" AS stockAlerts,
                "StockDistribution" AS stockDistribution
            FROM "InventoryDashboards"
            WHERE "StatDate" = CAST(#{statDate,jdbcType=TIMESTAMP} AS timestamp)
            LIMIT 1
            """)
    BoardRow selectInventoryOn(@Param("statDate") LocalDateTime statDate);

    @Select("""
            SELECT
                "Id"::text AS id,
                "StatDate" AS statDate,
                "CreatedAt" AS createdAt,
                "CreatedBy" AS createdBy,
                "UpdatedAt" AS updatedAt,
                "UpdatedBy" AS updatedBy,
                "IsDeleted" AS deleted,
                "TotalProducts" AS totalProducts,
                "TotalQuantity" AS totalQuantity,
                "TotalValue" AS totalValue,
                "LowStockProducts" AS lowStockProducts,
                "OutOfStockProducts" AS outOfStockProducts,
                "SlowMovingProducts" AS slowMovingProducts,
                "TurnoverRate" AS turnoverRate,
                "StockAlerts" AS stockAlerts,
                "StockDistribution" AS stockDistribution
            FROM "InventoryDashboards"
            ORDER BY "StatDate" DESC
            LIMIT 1
            """)
    BoardRow selectLatestInventoryBoard();

    @Select("""
            SELECT
                "Id"::text AS id,
                "StatDate" AS statDate,
                "CreatedAt" AS createdAt,
                "CreatedBy" AS createdBy,
                "UpdatedAt" AS updatedAt,
                "UpdatedBy" AS updatedBy,
                "IsDeleted" AS deleted,
                "TotalProductionOrders" AS totalProductionOrders,
                "PlannedQuantity" AS plannedQuantity,
                "CompletedQuantity" AS completedQuantity,
                "CompletionRate" AS completionRate,
                "TotalWorkOrders" AS totalWorkOrders,
                "QualifiedQuantity" AS qualifiedQuantity,
                "DefectiveQuantity" AS defectiveQuantity,
                "QualityRate" AS qualityRate,
                "EquipmentUtilization" AS equipmentUtilization,
                "ProductionTrend" AS productionTrend,
                "WorkOrderStatus" AS workOrderStatus
            FROM "ProductionDashboards"
            WHERE "StatDate" = CAST(#{statDate,jdbcType=TIMESTAMP} AS timestamp)
            LIMIT 1
            """)
    BoardRow selectProductionOn(@Param("statDate") LocalDateTime statDate);

    @Select("""
            SELECT
                "Id"::text AS id,
                "StatDate" AS statDate,
                "CreatedAt" AS createdAt,
                "CreatedBy" AS createdBy,
                "UpdatedAt" AS updatedAt,
                "UpdatedBy" AS updatedBy,
                "IsDeleted" AS deleted,
                "TotalProductionOrders" AS totalProductionOrders,
                "PlannedQuantity" AS plannedQuantity,
                "CompletedQuantity" AS completedQuantity,
                "CompletionRate" AS completionRate,
                "TotalWorkOrders" AS totalWorkOrders,
                "QualifiedQuantity" AS qualifiedQuantity,
                "DefectiveQuantity" AS defectiveQuantity,
                "QualityRate" AS qualityRate,
                "EquipmentUtilization" AS equipmentUtilization,
                "ProductionTrend" AS productionTrend,
                "WorkOrderStatus" AS workOrderStatus
            FROM "ProductionDashboards"
            ORDER BY "StatDate" DESC
            LIMIT 1
            """)
    BoardRow selectLatestProductionBoard();

    @Select("""
            SELECT
                "Id"::text AS id,
                "StatDate" AS statDate,
                "CreatedAt" AS createdAt,
                "CreatedBy" AS createdBy,
                "UpdatedAt" AS updatedAt,
                "UpdatedBy" AS updatedBy,
                "IsDeleted" AS deleted,
                "TotalRevenue" AS totalRevenue,
                "TotalExpense" AS totalExpense,
                "NetProfit" AS netProfit,
                "ProfitMargin" AS profitMargin,
                "TotalReceivable" AS totalReceivable,
                "ReceivedAmount" AS receivedAmount,
                "TotalPayable" AS totalPayable,
                "PaidAmount" AS paidAmount,
                "CashFlow" AS cashFlow,
                "RevenueExpenseTrend" AS revenueExpenseTrend,
                "ExpenseCategories" AS expenseCategories
            FROM "FinanceDashboards"
            WHERE "StatDate" = CAST(#{statDate,jdbcType=TIMESTAMP} AS timestamp)
            LIMIT 1
            """)
    BoardRow selectFinanceOn(@Param("statDate") LocalDateTime statDate);

    @Select("""
            SELECT
                "Id"::text AS id,
                "StatDate" AS statDate,
                "CreatedAt" AS createdAt,
                "CreatedBy" AS createdBy,
                "UpdatedAt" AS updatedAt,
                "UpdatedBy" AS updatedBy,
                "IsDeleted" AS deleted,
                "TotalRevenue" AS totalRevenue,
                "TotalExpense" AS totalExpense,
                "NetProfit" AS netProfit,
                "ProfitMargin" AS profitMargin,
                "TotalReceivable" AS totalReceivable,
                "ReceivedAmount" AS receivedAmount,
                "TotalPayable" AS totalPayable,
                "PaidAmount" AS paidAmount,
                "CashFlow" AS cashFlow,
                "RevenueExpenseTrend" AS revenueExpenseTrend,
                "ExpenseCategories" AS expenseCategories
            FROM "FinanceDashboards"
            ORDER BY "StatDate" DESC
            LIMIT 1
            """)
    BoardRow selectLatestFinanceBoard();

    @Select("""
            SELECT
                COUNT(*)::int AS totalOrders,
                COALESCE(SUM("NetAmount"), 0) AS totalOrderAmount,
                COUNT(*) FILTER (WHERE "Status" IN (4, 5))::int AS shippedOrders,
                COUNT(*) FILTER (WHERE "Status" = 6)::int AS completedOrders,
                COUNT(DISTINCT "CustomerId")::int AS totalCustomers
            FROM "SalesOrders"
            WHERE "IsDeleted" = FALSE
            """ + RANGE)
    DashboardFacts.SalesMonth salesInMonth(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT COALESCE(SUM("NetAmount"), 0)
            FROM "SalesOrders"
            WHERE "IsDeleted" = FALSE
            """ + RANGE)
    BigDecimal salesNet(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT i."ProductId"::text AS productId, SUM(i."Quantity")::int AS quantity
            FROM "SalesOrderItems" i
            JOIN "SalesOrders" o ON o."Id" = i."SalesOrderId"
            WHERE o."IsDeleted" = FALSE
              AND o."OrderDate" >= CAST(#{start,jdbcType=TIMESTAMP} AS timestamp)
              AND o."OrderDate" < CAST(#{end,jdbcType=TIMESTAMP} AS timestamp)
            GROUP BY i."ProductId"
            ORDER BY SUM(i."Quantity") DESC, i."ProductId"
            LIMIT 10
            """)
    List<DashboardFacts.ProductQty> salesTopProducts(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT COUNT(*)::int
            FROM "Customers"
            WHERE "IsDeleted" = FALSE
              AND "CreatedAt" >= CAST(#{start,jdbcType=TIMESTAMP} AS timestamp)
              AND "CreatedAt" < CAST(#{end,jdbcType=TIMESTAMP} AS timestamp)
            """)
    int countNewCustomers(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT
                COUNT(*)::int AS balanceCount,
                COUNT(DISTINCT b."ProductId")::int AS totalProducts,
                COALESCE(SUM(b."QuantityOnHand"), 0) AS totalQuantity,
                COALESCE(SUM(b."QuantityOnHand" * COALESCE(p."CostPrice", 0)), 0) AS totalValue,
                COUNT(*) FILTER (WHERE b."QuantityOnHand" < COALESCE(p."SafetyStockLevel", 0))::int AS lowStockProducts,
                COUNT(*) FILTER (WHERE b."QuantityOnHand" <= 0)::int AS outOfStockProducts
            FROM "InventoryBalances" b
            LEFT JOIN "Products" p ON p."Id" = b."ProductId" AND p."IsDeleted" = FALSE
            """)
    DashboardFacts.BalanceStats inventoryBalance();

    @Select("""
            SELECT
                COUNT(*)::int AS totalProducts,
                COALESCE(SUM("StandardPrice"), 0) AS totalValue,
                COUNT(*) FILTER (WHERE "SafetyStockLevel" > 50)::int AS lowStockProducts
            FROM "Products"
            WHERE "IsDeleted" = FALSE
            """)
    DashboardFacts.ProductFallback productFallback();

    @Select("""
            SELECT COALESCE(SUM(ABS("Quantity")), 0)
            FROM "InventoryTransactions"
            WHERE "Quantity" < 0
              AND "TransactionDate" >= CAST(#{start,jdbcType=TIMESTAMP} AS timestamp)
              AND "TransactionDate" < CAST(#{end,jdbcType=TIMESTAMP} AS timestamp)
            """)
    BigDecimal outboundQuantity(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT COUNT(*)::int
            FROM "Products" p
            WHERE p."IsDeleted" = FALSE
              AND NOT EXISTS (
                  SELECT 1 FROM "InventoryTransactions" t
                  WHERE t."ProductId" = p."Id"
                    AND t."TransactionDate" >= CAST(#{since,jdbcType=TIMESTAMP} AS timestamp)
              )
            """)
    int countSlowProducts(@Param("since") LocalDateTime since);

    @Select("""
            SELECT
                b."ProductId"::text AS productId,
                p."ProductName" AS productName,
                b."QuantityOnHand" AS quantity,
                COALESCE(p."SafetyStockLevel", 0) AS safetyStock
            FROM "InventoryBalances" b
            LEFT JOIN "Products" p ON p."Id" = b."ProductId" AND p."IsDeleted" = FALSE
            WHERE b."QuantityOnHand" < COALESCE(p."SafetyStockLevel", 0)
            ORDER BY b."Id"
            LIMIT 20
            """)
    List<DashboardFacts.StockAlert> lowStockAlerts();

    @Select("""
            SELECT
                COUNT(*)::int AS totalProductionOrders,
                COALESCE(SUM("PlannedQuantity"), 0) AS plannedQuantity,
                COALESCE(SUM("CompletedQuantity"), 0) AS completedQuantity
            FROM "ProductionOrders"
            WHERE "IsDeleted" = FALSE
              AND "StartDate" >= CAST(#{start,jdbcType=TIMESTAMP} AS timestamp)
              AND "StartDate" < CAST(#{end,jdbcType=TIMESTAMP} AS timestamp)
            """)
    DashboardFacts.ProductionMonth productionInMonth(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT
                COUNT(*)::int AS totalWorkOrders,
                COALESCE(SUM(w."QualifiedQuantity"), 0) AS qualifiedQuantity,
                COALESCE(SUM(w."DefectiveQuantity"), 0) AS defectiveQuantity,
                COUNT(*) FILTER (WHERE w."Status" IN (1, 2))::int AS runningOrDone
            FROM "WorkOrders" w
            JOIN "ProductionOrders" po ON po."Id" = w."ProductionOrderId"
            WHERE w."IsDeleted" = FALSE
              AND po."IsDeleted" = FALSE
              AND po."StartDate" >= CAST(#{start,jdbcType=TIMESTAMP} AS timestamp)
              AND po."StartDate" < CAST(#{end,jdbcType=TIMESTAMP} AS timestamp)
            """)
    DashboardFacts.WorkMonth workInMonth(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT w."Status" AS status, COUNT(*)::int AS count
            FROM "WorkOrders" w
            JOIN "ProductionOrders" po ON po."Id" = w."ProductionOrderId"
            WHERE w."IsDeleted" = FALSE
              AND po."IsDeleted" = FALSE
              AND po."StartDate" >= CAST(#{start,jdbcType=TIMESTAMP} AS timestamp)
              AND po."StartDate" < CAST(#{end,jdbcType=TIMESTAMP} AS timestamp)
            GROUP BY w."Status"
            ORDER BY w."Status"
            """)
    List<DashboardFacts.StatusCount> workStatuses(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT COALESCE(SUM("NetAmount"), 0)
            FROM "SalesOrders"
            WHERE "IsDeleted" = FALSE
              AND "Status" <> 7
            """ + RANGE)
    BigDecimal salesRevenue(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT COALESCE(SUM("Amount"), 0)
            FROM "Expenses"
            WHERE "IsDeleted" = FALSE
              AND "Status" <> 3
              AND "ExpenseDate" >= CAST(#{start,jdbcType=TIMESTAMP} AS timestamp)
              AND "ExpenseDate" < CAST(#{end,jdbcType=TIMESTAMP} AS timestamp)
            """)
    BigDecimal expenseTotal(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Select("""
            SELECT
                COALESCE((SELECT SUM("ReceivableAmount") FROM "AccountsReceivable" WHERE "IsDeleted" = FALSE), 0) AS totalReceivable,
                COALESCE((SELECT SUM("ReceivedAmount") FROM "AccountsReceivable" WHERE "IsDeleted" = FALSE), 0) AS receivedAmount,
                COALESCE((SELECT SUM("PayableAmount") FROM "AccountsPayable" WHERE "IsDeleted" = FALSE), 0) AS totalPayable,
                COALESCE((SELECT SUM("PaidAmount") FROM "AccountsPayable" WHERE "IsDeleted" = FALSE), 0) AS paidAmount
            """)
    DashboardFacts.LedgerTotals ledgerTotals();

    @Select("""
            SELECT "Category" AS category, COALESCE(SUM("Amount"), 0) AS amount
            FROM "Expenses"
            WHERE "IsDeleted" = FALSE
              AND "ExpenseDate" >= CAST(#{start,jdbcType=TIMESTAMP} AS timestamp)
              AND "ExpenseDate" < CAST(#{end,jdbcType=TIMESTAMP} AS timestamp)
            GROUP BY "Category"
            ORDER BY "Category"
            """)
    List<DashboardFacts.CategoryAmount> expenseCategories(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Insert("""
            INSERT INTO "SalesDashboards" (
                "Id", "CompletedOrders", "CreatedAt", "CreatedBy", "GrowthRate", "IsDeleted",
                "NewCustomers", "SalesTrend", "ShippedOrders", "StatDate", "TopProducts",
                "TotalCustomers", "TotalOrderAmount", "TotalOrders", "UpdatedAt", "UpdatedBy"
            ) VALUES (
                CAST(#{id} AS uuid), #{completedOrders}, #{createdAt,jdbcType=TIMESTAMP}, #{createdBy,jdbcType=VARCHAR},
                #{growthRate}, #{deleted}, #{newCustomers}, #{salesTrend}, #{shippedOrders},
                #{statDate,jdbcType=TIMESTAMP}, #{topProducts}, #{totalCustomers}, #{totalOrderAmount},
                #{totalOrders}, #{updatedAt,jdbcType=TIMESTAMP}, #{updatedBy,jdbcType=VARCHAR}
            )
            """)
    int insertSalesBoard(BoardRow row);

    @Update("""
            UPDATE "SalesDashboards"
            SET "CompletedOrders" = #{completedOrders},
                "GrowthRate" = #{growthRate},
                "NewCustomers" = #{newCustomers},
                "ShippedOrders" = #{shippedOrders},
                "TopProducts" = #{topProducts},
                "TotalCustomers" = #{totalCustomers},
                "TotalOrderAmount" = #{totalOrderAmount},
                "TotalOrders" = #{totalOrders},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid)
            """)
    int updateSalesBoard(BoardRow row);

    @Insert("""
            INSERT INTO "InventoryDashboards" (
                "Id", "CreatedAt", "CreatedBy", "IsDeleted", "LowStockProducts", "OutOfStockProducts",
                "SlowMovingProducts", "StatDate", "StockAlerts", "StockDistribution", "TotalProducts",
                "TotalQuantity", "TotalValue", "TurnoverRate", "UpdatedAt", "UpdatedBy"
            ) VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, #{createdBy,jdbcType=VARCHAR}, #{deleted},
                #{lowStockProducts}, #{outOfStockProducts}, #{slowMovingProducts}, #{statDate,jdbcType=TIMESTAMP},
                #{stockAlerts}, #{stockDistribution}, #{totalProducts}, #{totalQuantity}, #{totalValue},
                #{turnoverRate}, #{updatedAt,jdbcType=TIMESTAMP}, #{updatedBy,jdbcType=VARCHAR}
            )
            """)
    int insertInventoryBoard(BoardRow row);

    @Update("""
            UPDATE "InventoryDashboards"
            SET "LowStockProducts" = #{lowStockProducts},
                "OutOfStockProducts" = #{outOfStockProducts},
                "SlowMovingProducts" = #{slowMovingProducts},
                "StockAlerts" = #{stockAlerts},
                "TotalProducts" = #{totalProducts},
                "TotalQuantity" = #{totalQuantity},
                "TotalValue" = #{totalValue},
                "TurnoverRate" = #{turnoverRate},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid)
            """)
    int updateInventoryBoard(BoardRow row);

    @Insert("""
            INSERT INTO "ProductionDashboards" (
                "Id", "CompletedQuantity", "CompletionRate", "CreatedAt", "CreatedBy", "DefectiveQuantity",
                "EquipmentUtilization", "IsDeleted", "PlannedQuantity", "ProductionTrend", "QualifiedQuantity",
                "QualityRate", "StatDate", "TotalProductionOrders", "TotalWorkOrders", "UpdatedAt", "UpdatedBy",
                "WorkOrderStatus"
            ) VALUES (
                CAST(#{id} AS uuid), #{completedQuantity}, #{completionRate}, #{createdAt,jdbcType=TIMESTAMP},
                #{createdBy,jdbcType=VARCHAR}, #{defectiveQuantity}, #{equipmentUtilization}, #{deleted},
                #{plannedQuantity}, #{productionTrend}, #{qualifiedQuantity}, #{qualityRate},
                #{statDate,jdbcType=TIMESTAMP}, #{totalProductionOrders}, #{totalWorkOrders},
                #{updatedAt,jdbcType=TIMESTAMP}, #{updatedBy,jdbcType=VARCHAR}, #{workOrderStatus}
            )
            """)
    int insertProductionBoard(BoardRow row);

    @Update("""
            UPDATE "ProductionDashboards"
            SET "CompletedQuantity" = #{completedQuantity},
                "CompletionRate" = #{completionRate},
                "DefectiveQuantity" = #{defectiveQuantity},
                "EquipmentUtilization" = #{equipmentUtilization},
                "PlannedQuantity" = #{plannedQuantity},
                "QualifiedQuantity" = #{qualifiedQuantity},
                "QualityRate" = #{qualityRate},
                "TotalProductionOrders" = #{totalProductionOrders},
                "TotalWorkOrders" = #{totalWorkOrders},
                "WorkOrderStatus" = #{workOrderStatus},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid)
            """)
    int updateProductionBoard(BoardRow row);

    @Insert("""
            INSERT INTO "FinanceDashboards" (
                "Id", "CashFlow", "CreatedAt", "CreatedBy", "ExpenseCategories", "IsDeleted", "NetProfit",
                "PaidAmount", "ProfitMargin", "ReceivedAmount", "RevenueExpenseTrend", "StatDate",
                "TotalExpense", "TotalPayable", "TotalReceivable", "TotalRevenue", "UpdatedAt", "UpdatedBy"
            ) VALUES (
                CAST(#{id} AS uuid), #{cashFlow}, #{createdAt,jdbcType=TIMESTAMP}, #{createdBy,jdbcType=VARCHAR},
                #{expenseCategories}, #{deleted}, #{netProfit}, #{paidAmount}, #{profitMargin}, #{receivedAmount},
                #{revenueExpenseTrend}, #{statDate,jdbcType=TIMESTAMP}, #{totalExpense}, #{totalPayable},
                #{totalReceivable}, #{totalRevenue}, #{updatedAt,jdbcType=TIMESTAMP}, #{updatedBy,jdbcType=VARCHAR}
            )
            """)
    int insertFinanceBoard(BoardRow row);

    @Update("""
            UPDATE "FinanceDashboards"
            SET "CashFlow" = #{cashFlow},
                "ExpenseCategories" = #{expenseCategories},
                "NetProfit" = #{netProfit},
                "PaidAmount" = #{paidAmount},
                "ProfitMargin" = #{profitMargin},
                "ReceivedAmount" = #{receivedAmount},
                "TotalExpense" = #{totalExpense},
                "TotalPayable" = #{totalPayable},
                "TotalReceivable" = #{totalReceivable},
                "TotalRevenue" = #{totalRevenue},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid)
            """)
    int updateFinanceBoard(BoardRow row);
}
