package com.ainativeerp.service.dashboard;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.ainativeerp.exception.DashboardFailures;
import com.ainativeerp.mapper.dashboard.DashboardMapper;
import com.ainativeerp.model.dashboard.BoardRow;
import com.ainativeerp.model.dashboard.DashboardBoards;
import com.ainativeerp.model.dashboard.DashboardFacts;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot & master-data-pilot")
class DashboardConfiguration {

    @Bean
    DashboardService dashboardService(DashboardMapper boards, SalesPilotAllowList allowList) {
        return new DashboardService(boards, allowList, Clock.systemUTC());
    }
}

public class DashboardService {

    private static final DateTimeFormatter SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final DashboardMapper boards;
    private final SalesPilotAllowList allowList;
    private final Clock clock;

    public DashboardService(DashboardMapper boards, SalesPilotAllowList allowList, Clock clock) {
        this.boards = boards;
        this.allowList = allowList;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> overview(String username, String tenantId) {
        authorize(username, tenantId);
        DashboardBoards.Sales sales = boards.selectLatestSales();
        DashboardBoards.Inventory inventory = boards.selectLatestInventory();
        DashboardBoards.Production production = boards.selectLatestProduction();
        DashboardBoards.Finance finance = boards.selectLatestFinance();
        if (sales == null || inventory == null || production == null || finance == null) {
            throw new DashboardFailures.NotFound();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("Date", sales.getStatDate() == null ? null : SECONDS.format(sales.getStatDate()));
        body.put("Sales", salesOf(sales));
        body.put("Inventory", inventoryOf(inventory));
        body.put("Production", productionOf(production));
        body.put("Finance", financeOf(finance));
        return body;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> salesLatest(String username, String tenantId) {
        authorize(username, tenantId);
        return salesView(required(boards.selectLatestSalesBoard(), "暂无销售看板数据"));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> salesByDate(String username, String tenantId, LocalDateTime day) {
        authorize(username, tenantId);
        return salesView(required(boards.selectSalesOn(day), missing("销售", day)));
    }

    @Transactional
    public Map<String, Object> refreshSales(String username, String tenantId, LocalDateTime day) {
        authorize(username, tenantId);
        LocalDateTime start = day.withDayOfMonth(1);
        LocalDateTime end = start.plusMonths(1);
        LocalDateTime prevStart = start.minusMonths(1);
        DashboardFacts.SalesMonth month = boards.salesInMonth(start, end);
        BigDecimal total = scale(month == null ? null : month.getTotalOrderAmount());
        BigDecimal previous = scale(boards.salesNet(prevStart, start));
        BigDecimal growth = previous.signum() > 0
                ? total.subtract(previous).divide(previous, 8, RoundingMode.HALF_UP).multiply(HUNDRED)
                : BigDecimal.ZERO;
        BoardRow row = boards.selectSalesOn(day);
        boolean created = row == null;
        if (created) {
            row = newBoard(day);
            row.setSalesTrend("[]");
        }
        row.setTotalOrders(month == null ? 0 : month.getTotalOrders());
        row.setTotalOrderAmount(scale(total));
        row.setShippedOrders(month == null ? 0 : month.getShippedOrders());
        row.setCompletedOrders(month == null ? 0 : month.getCompletedOrders());
        row.setTotalCustomers(month == null ? 0 : month.getTotalCustomers());
        row.setNewCustomers(boards.countNewCustomers(start, end));
        row.setTopProducts(pascalList(topProducts(boards.salesTopProducts(start, end))));
        row.setGrowthRate(scale(growth));
        row.setUpdatedAt(utcNow());
        if (created) {
            boards.insertSalesBoard(row);
        } else {
            boards.updateSalesBoard(row);
        }
        return salesView(row);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> inventoryLatest(String username, String tenantId) {
        authorize(username, tenantId);
        return inventoryView(required(boards.selectLatestInventoryBoard(), "暂无库存看板数据"));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> inventoryByDate(String username, String tenantId, LocalDateTime day) {
        authorize(username, tenantId);
        return inventoryView(required(boards.selectInventoryOn(day), missing("库存", day)));
    }

    @Transactional
    public Map<String, Object> refreshInventory(String username, String tenantId, LocalDateTime day) {
        authorize(username, tenantId);
        LocalDateTime start = day.withDayOfMonth(1);
        LocalDateTime end = start.plusMonths(1);
        DashboardFacts.BalanceStats balances = boards.inventoryBalance();
        int totalProducts;
        BigDecimal totalQuantity;
        BigDecimal totalValue;
        int lowStock;
        int outOfStock;
        if (balances != null && balances.getBalanceCount() > 0) {
            totalProducts = balances.getTotalProducts();
            totalQuantity = zero(balances.getTotalQuantity());
            totalValue = zero(balances.getTotalValue());
            lowStock = balances.getLowStockProducts();
            outOfStock = balances.getOutOfStockProducts();
        } else {
            DashboardFacts.ProductFallback products = boards.productFallback();
            totalProducts = products == null ? 0 : products.getTotalProducts();
            totalQuantity = BigDecimal.valueOf(totalProducts);
            totalValue = products == null ? BigDecimal.ZERO : zero(products.getTotalValue());
            lowStock = products == null ? 0 : products.getLowStockProducts();
            outOfStock = 0;
        }
        BigDecimal outbound = zero(boards.outboundQuantity(start, end));
        BigDecimal turnover = totalQuantity.signum() > 0
                ? outbound.divide(totalQuantity, 8, RoundingMode.HALF_UP).multiply(HUNDRED)
                        .setScale(2, RoundingMode.HALF_EVEN)
                : BigDecimal.ZERO;
        BoardRow row = boards.selectInventoryOn(day);
        boolean created = row == null;
        if (created) {
            row = newBoard(day);
            row.setStockDistribution("[]");
        }
        row.setTotalProducts(totalProducts);
        row.setTotalQuantity(scale(totalQuantity));
        row.setTotalValue(scale(totalValue));
        row.setLowStockProducts(lowStock);
        row.setOutOfStockProducts(outOfStock);
        row.setSlowMovingProducts(boards.countSlowProducts(start.minusMonths(3)));
        row.setTurnoverRate(scale(turnover));
        row.setStockAlerts(pascalList(stockAlerts(boards.lowStockAlerts())));
        row.setUpdatedAt(utcNow());
        if (created) {
            boards.insertInventoryBoard(row);
        } else {
            boards.updateInventoryBoard(row);
        }
        return inventoryView(row);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> productionLatest(String username, String tenantId) {
        authorize(username, tenantId);
        return productionView(required(boards.selectLatestProductionBoard(), "暂无生产看板数据"));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> productionByDate(String username, String tenantId, LocalDateTime day) {
        authorize(username, tenantId);
        return productionView(required(boards.selectProductionOn(day), missing("生产", day)));
    }

    @Transactional
    public Map<String, Object> refreshProduction(String username, String tenantId, LocalDateTime day) {
        authorize(username, tenantId);
        LocalDateTime start = day.withDayOfMonth(1);
        LocalDateTime end = start.plusMonths(1);
        DashboardFacts.ProductionMonth orders = boards.productionInMonth(start, end);
        DashboardFacts.WorkMonth work = boards.workInMonth(start, end);
        BigDecimal planned = orders == null ? BigDecimal.ZERO : zero(orders.getPlannedQuantity());
        BigDecimal completed = orders == null ? BigDecimal.ZERO : zero(orders.getCompletedQuantity());
        BigDecimal qualified = work == null ? BigDecimal.ZERO : zero(work.getQualifiedQuantity());
        BigDecimal defective = work == null ? BigDecimal.ZERO : zero(work.getDefectiveQuantity());
        int workOrders = work == null ? 0 : work.getTotalWorkOrders();
        BigDecimal inspected = qualified.add(defective);
        BoardRow row = boards.selectProductionOn(day);
        boolean created = row == null;
        if (created) {
            row = newBoard(day);
            row.setProductionTrend("[]");
        }
        row.setTotalProductionOrders(orders == null ? 0 : orders.getTotalProductionOrders());
        row.setPlannedQuantity(scale(planned));
        row.setCompletedQuantity(scale(completed));
        row.setCompletionRate(percent(completed, planned));
        row.setTotalWorkOrders(workOrders);
        row.setQualifiedQuantity(scale(qualified));
        row.setDefectiveQuantity(scale(defective));
        row.setQualityRate(percent(qualified, inspected));
        row.setEquipmentUtilization(workOrders > 0
                ? percent(BigDecimal.valueOf(work.getRunningOrDone()), BigDecimal.valueOf(workOrders))
                : scale(BigDecimal.ZERO));
        row.setWorkOrderStatus(pascalList(workStatuses(boards.workStatuses(start, end))));
        row.setUpdatedAt(utcNow());
        if (created) {
            boards.insertProductionBoard(row);
        } else {
            boards.updateProductionBoard(row);
        }
        return productionView(row);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> financeLatest(String username, String tenantId) {
        authorize(username, tenantId);
        return financeView(required(boards.selectLatestFinanceBoard(), "暂无财务看板数据"));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> financeByDate(String username, String tenantId, LocalDateTime day) {
        authorize(username, tenantId);
        return financeView(required(boards.selectFinanceOn(day), missing("财务", day)));
    }

    @Transactional
    public Map<String, Object> refreshFinance(String username, String tenantId, LocalDateTime day) {
        authorize(username, tenantId);
        LocalDateTime start = day.withDayOfMonth(1);
        LocalDateTime end = start.plusMonths(1);
        BigDecimal revenue = scale(boards.salesRevenue(start, end));
        BigDecimal expense = scale(boards.expenseTotal(start, end));
        BigDecimal profit = revenue.subtract(expense);
        DashboardFacts.LedgerTotals ledger = boards.ledgerTotals();
        BigDecimal receivable = ledger == null ? BigDecimal.ZERO : zero(ledger.getTotalReceivable());
        BigDecimal received = ledger == null ? BigDecimal.ZERO : zero(ledger.getReceivedAmount());
        BigDecimal payable = ledger == null ? BigDecimal.ZERO : zero(ledger.getTotalPayable());
        BigDecimal paid = ledger == null ? BigDecimal.ZERO : zero(ledger.getPaidAmount());
        BoardRow row = boards.selectFinanceOn(day);
        boolean created = row == null;
        if (created) {
            row = newBoard(day);
            row.setRevenueExpenseTrend("[]");
        }
        row.setTotalRevenue(revenue);
        row.setTotalExpense(expense);
        row.setNetProfit(scale(profit));
        row.setProfitMargin(percent(profit, revenue));
        row.setTotalReceivable(scale(receivable));
        row.setReceivedAmount(scale(received));
        row.setTotalPayable(scale(payable));
        row.setPaidAmount(scale(paid));
        row.setCashFlow(scale(received.subtract(paid)));
        row.setExpenseCategories(pascalList(expenseCategories(boards.expenseCategories(start, end))));
        row.setUpdatedAt(utcNow());
        if (created) {
            boards.insertFinanceBoard(row);
        } else {
            boards.updateFinanceBoard(row);
        }
        return financeView(row);
    }

    @Transactional
    public Map<String, Object> refreshAll(String username, String tenantId, LocalDateTime day) {
        Map<String, Object> sales = refreshSales(username, tenantId, day);
        Map<String, Object> inventory = refreshInventory(username, tenantId, day);
        Map<String, Object> production = refreshProduction(username, tenantId, day);
        Map<String, Object> finance = refreshFinance(username, tenantId, day);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", "所有看板数据已刷新");
        body.put("date", SECONDS.format(day));
        body.put("sales", sales.get("totalOrders"));
        body.put("inventory", inventory.get("totalProducts"));
        body.put("production", production.get("totalProductionOrders"));
        body.put("finance", finance.get("totalRevenue"));
        return body;
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new DashboardFailures.AccessDenied();
        }
    }

    private BoardRow newBoard(LocalDateTime day) {
        BoardRow row = new BoardRow();
        row.setId(UUID.randomUUID().toString());
        row.setStatDate(day);
        row.setCreatedAt(utcNow());
        row.setDeleted(false);
        return row;
    }

    private LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private static BoardRow required(BoardRow row, String message) {
        if (row == null) {
            throw new DashboardFailures.Missing(message);
        }
        return row;
    }

    private static String missing(String board, LocalDateTime day) {
        return "找不到" + day.toLocalDate() + "的" + board + "看板数据";
    }

    private static BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal scale(BigDecimal value) {
        return zero(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal percent(BigDecimal numerator, BigDecimal denominator) {
        if (denominator == null || denominator.signum() <= 0) {
            return scale(BigDecimal.ZERO);
        }
        return scale(numerator.divide(denominator, 8, RoundingMode.HALF_UP).multiply(HUNDRED));
    }

    private static List<Map<String, Object>> topProducts(List<DashboardFacts.ProductQty> rows) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream().map(row -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("ProductId", row.getProductId());
            item.put("Quantity", row.getQuantity());
            return item;
        }).toList();
    }

    private static List<Map<String, Object>> stockAlerts(List<DashboardFacts.StockAlert> rows) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream().map(row -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("ProductId", row.getProductId());
            item.put("ProductName", row.getProductName());
            item.put("Quantity", row.getQuantity());
            item.put("SafetyStock", row.getSafetyStock());
            return item;
        }).toList();
    }

    private static List<Map<String, Object>> workStatuses(List<DashboardFacts.StatusCount> rows) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream().map(row -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("Status", workStatusName(row.getStatus()));
            item.put("Count", row.getCount());
            return item;
        }).toList();
    }

    private static List<Map<String, Object>> expenseCategories(List<DashboardFacts.CategoryAmount> rows) {
        if (rows == null) {
            return List.of();
        }
        return rows.stream().map(row -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("Category", expenseCategoryName(row.getCategory()));
            item.put("Amount", scale(row.getAmount()));
            return item;
        }).toList();
    }

    private static String workStatusName(int status) {
        return switch (status) {
            case 0 -> "Pending";
            case 1 -> "InProgress";
            case 2 -> "Completed";
            case 3 -> "Closed";
            case 4 -> "Cancelled";
            default -> Integer.toString(status);
        };
    }

    private static String expenseCategoryName(int category) {
        return switch (category) {
            case 0 -> "Travel";
            case 1 -> "Office";
            case 2 -> "Marketing";
            case 3 -> "Logistics";
            case 4 -> "Utilities";
            case 5 -> "Other";
            default -> Integer.toString(category);
        };
    }

    private static String pascalList(List<Map<String, Object>> rows) {
        try {
            return JSON.writeValueAsString(rows);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("看板明细无法序列化", ex);
        }
    }

    private static Map<String, Object> salesView(BoardRow row) {
        Map<String, Object> body = audit(row);
        body.put("statDate", stamp(row.getStatDate()));
        body.put("totalOrders", row.getTotalOrders());
        body.put("totalOrderAmount", row.getTotalOrderAmount());
        body.put("shippedOrders", row.getShippedOrders());
        body.put("completedOrders", row.getCompletedOrders());
        body.put("totalCustomers", row.getTotalCustomers());
        body.put("newCustomers", row.getNewCustomers());
        body.put("topProducts", row.getTopProducts());
        body.put("salesTrend", row.getSalesTrend());
        body.put("growthRate", row.getGrowthRate());
        return body;
    }

    private static Map<String, Object> inventoryView(BoardRow row) {
        Map<String, Object> body = audit(row);
        body.put("statDate", stamp(row.getStatDate()));
        body.put("totalProducts", row.getTotalProducts());
        body.put("totalQuantity", row.getTotalQuantity());
        body.put("totalValue", row.getTotalValue());
        body.put("lowStockProducts", row.getLowStockProducts());
        body.put("outOfStockProducts", row.getOutOfStockProducts());
        body.put("slowMovingProducts", row.getSlowMovingProducts());
        body.put("turnoverRate", row.getTurnoverRate());
        body.put("stockAlerts", row.getStockAlerts());
        body.put("stockDistribution", row.getStockDistribution());
        return body;
    }

    private static Map<String, Object> productionView(BoardRow row) {
        Map<String, Object> body = audit(row);
        body.put("statDate", stamp(row.getStatDate()));
        body.put("totalProductionOrders", row.getTotalProductionOrders());
        body.put("plannedQuantity", row.getPlannedQuantity());
        body.put("completedQuantity", row.getCompletedQuantity());
        body.put("completionRate", row.getCompletionRate());
        body.put("totalWorkOrders", row.getTotalWorkOrders());
        body.put("qualifiedQuantity", row.getQualifiedQuantity());
        body.put("defectiveQuantity", row.getDefectiveQuantity());
        body.put("qualityRate", row.getQualityRate());
        body.put("equipmentUtilization", row.getEquipmentUtilization());
        body.put("productionTrend", row.getProductionTrend());
        body.put("workOrderStatus", row.getWorkOrderStatus());
        return body;
    }

    private static Map<String, Object> financeView(BoardRow row) {
        Map<String, Object> body = audit(row);
        body.put("statDate", stamp(row.getStatDate()));
        body.put("totalRevenue", row.getTotalRevenue());
        body.put("totalExpense", row.getTotalExpense());
        body.put("netProfit", row.getNetProfit());
        body.put("profitMargin", row.getProfitMargin());
        body.put("totalReceivable", row.getTotalReceivable());
        body.put("receivedAmount", row.getReceivedAmount());
        body.put("totalPayable", row.getTotalPayable());
        body.put("paidAmount", row.getPaidAmount());
        body.put("cashFlow", row.getCashFlow());
        body.put("revenueExpenseTrend", row.getRevenueExpenseTrend());
        body.put("expenseCategories", row.getExpenseCategories());
        return body;
    }

    private static Map<String, Object> audit(BoardRow row) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", row.getId());
        body.put("createdAt", stamp(row.getCreatedAt()));
        body.put("createdBy", row.getCreatedBy());
        body.put("updatedAt", stamp(row.getUpdatedAt()));
        body.put("updatedBy", row.getUpdatedBy());
        body.put("isDeleted", row.isDeleted());
        return body;
    }

    private static String stamp(LocalDateTime value) {
        if (value == null) {
            return null;
        }
        return value.getNano() == 0 ? SECONDS.format(value) : DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(value);
    }

    private static Map<String, Object> salesOf(DashboardBoards.Sales row) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("TotalOrders", row.getTotalOrders());
        group.put("TotalAmount", moneyText(row.getTotalOrderAmount()));
        group.put("GrowthRate", moneyText(row.getGrowthRate()));
        group.put("TotalCustomers", row.getTotalCustomers());
        group.put("NewCustomers", row.getNewCustomers());
        return group;
    }

    private static Map<String, Object> inventoryOf(DashboardBoards.Inventory row) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("TotalProducts", row.getTotalProducts());
        group.put("TotalValue", moneyText(row.getTotalValue()));
        group.put("TurnoverRate", moneyText(row.getTurnoverRate()));
        group.put("LowStockProducts", row.getLowStockProducts());
        group.put("OutOfStockProducts", row.getOutOfStockProducts());
        return group;
    }

    private static Map<String, Object> productionOf(DashboardBoards.Production row) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("TotalProductionOrders", row.getTotalProductionOrders());
        group.put("CompletionRate", moneyText(row.getCompletionRate()));
        group.put("QualityRate", moneyText(row.getQualityRate()));
        group.put("EquipmentUtilization", moneyText(row.getEquipmentUtilization()));
        return group;
    }

    private static Map<String, Object> financeOf(DashboardBoards.Finance row) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("TotalRevenue", moneyText(row.getTotalRevenue()));
        group.put("NetProfit", moneyText(row.getNetProfit()));
        group.put("ProfitMargin", moneyText(row.getProfitMargin()));
        group.put("CashFlow", moneyText(row.getCashFlow()));
        group.put("TotalReceivable", moneyText(row.getTotalReceivable()));
        group.put("TotalPayable", moneyText(row.getTotalPayable()));
        return group;
    }

    public static String money(BigDecimal value) {
        return moneyText(value);
    }

    private static String moneyText(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }
}
