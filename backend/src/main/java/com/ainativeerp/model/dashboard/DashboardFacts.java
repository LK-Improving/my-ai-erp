package com.ainativeerp.model.dashboard;

import java.math.BigDecimal;

/** 刷新看板时从业务表汇总出来的数字。 */
public final class DashboardFacts {

    private DashboardFacts() {
    }

    public static class SalesMonth {
        private int totalOrders;
        private BigDecimal totalOrderAmount;
        private int shippedOrders;
        private int completedOrders;
        private int totalCustomers;

        public int getTotalOrders() {
            return totalOrders;
        }

        public void setTotalOrders(int totalOrders) {
            this.totalOrders = totalOrders;
        }

        public BigDecimal getTotalOrderAmount() {
            return totalOrderAmount;
        }

        public void setTotalOrderAmount(BigDecimal totalOrderAmount) {
            this.totalOrderAmount = totalOrderAmount;
        }

        public int getShippedOrders() {
            return shippedOrders;
        }

        public void setShippedOrders(int shippedOrders) {
            this.shippedOrders = shippedOrders;
        }

        public int getCompletedOrders() {
            return completedOrders;
        }

        public void setCompletedOrders(int completedOrders) {
            this.completedOrders = completedOrders;
        }

        public int getTotalCustomers() {
            return totalCustomers;
        }

        public void setTotalCustomers(int totalCustomers) {
            this.totalCustomers = totalCustomers;
        }
    }

    public static class ProductQty {
        private String productId;
        private int quantity;

        public String getProductId() {
            return productId;
        }

        public void setProductId(String productId) {
            this.productId = productId;
        }

        public int getQuantity() {
            return quantity;
        }

        public void setQuantity(int quantity) {
            this.quantity = quantity;
        }
    }

    public static class BalanceStats {
        private int balanceCount;
        private int totalProducts;
        private BigDecimal totalQuantity;
        private BigDecimal totalValue;
        private int lowStockProducts;
        private int outOfStockProducts;

        public int getBalanceCount() {
            return balanceCount;
        }

        public void setBalanceCount(int balanceCount) {
            this.balanceCount = balanceCount;
        }

        public int getTotalProducts() {
            return totalProducts;
        }

        public void setTotalProducts(int totalProducts) {
            this.totalProducts = totalProducts;
        }

        public BigDecimal getTotalQuantity() {
            return totalQuantity;
        }

        public void setTotalQuantity(BigDecimal totalQuantity) {
            this.totalQuantity = totalQuantity;
        }

        public BigDecimal getTotalValue() {
            return totalValue;
        }

        public void setTotalValue(BigDecimal totalValue) {
            this.totalValue = totalValue;
        }

        public int getLowStockProducts() {
            return lowStockProducts;
        }

        public void setLowStockProducts(int lowStockProducts) {
            this.lowStockProducts = lowStockProducts;
        }

        public int getOutOfStockProducts() {
            return outOfStockProducts;
        }

        public void setOutOfStockProducts(int outOfStockProducts) {
            this.outOfStockProducts = outOfStockProducts;
        }
    }

    public static class ProductFallback {
        private int totalProducts;
        private BigDecimal totalValue;
        private int lowStockProducts;

        public int getTotalProducts() {
            return totalProducts;
        }

        public void setTotalProducts(int totalProducts) {
            this.totalProducts = totalProducts;
        }

        public BigDecimal getTotalValue() {
            return totalValue;
        }

        public void setTotalValue(BigDecimal totalValue) {
            this.totalValue = totalValue;
        }

        public int getLowStockProducts() {
            return lowStockProducts;
        }

        public void setLowStockProducts(int lowStockProducts) {
            this.lowStockProducts = lowStockProducts;
        }
    }

    public static class StockAlert {
        private String productId;
        private String productName;
        private int quantity;
        private int safetyStock;

        public String getProductId() {
            return productId;
        }

        public void setProductId(String productId) {
            this.productId = productId;
        }

        public String getProductName() {
            return productName;
        }

        public void setProductName(String productName) {
            this.productName = productName;
        }

        public int getQuantity() {
            return quantity;
        }

        public void setQuantity(int quantity) {
            this.quantity = quantity;
        }

        public int getSafetyStock() {
            return safetyStock;
        }

        public void setSafetyStock(int safetyStock) {
            this.safetyStock = safetyStock;
        }
    }

    public static class ProductionMonth {
        private int totalProductionOrders;
        private BigDecimal plannedQuantity;
        private BigDecimal completedQuantity;

        public int getTotalProductionOrders() {
            return totalProductionOrders;
        }

        public void setTotalProductionOrders(int totalProductionOrders) {
            this.totalProductionOrders = totalProductionOrders;
        }

        public BigDecimal getPlannedQuantity() {
            return plannedQuantity;
        }

        public void setPlannedQuantity(BigDecimal plannedQuantity) {
            this.plannedQuantity = plannedQuantity;
        }

        public BigDecimal getCompletedQuantity() {
            return completedQuantity;
        }

        public void setCompletedQuantity(BigDecimal completedQuantity) {
            this.completedQuantity = completedQuantity;
        }
    }

    public static class WorkMonth {
        private int totalWorkOrders;
        private BigDecimal qualifiedQuantity;
        private BigDecimal defectiveQuantity;
        private int runningOrDone;

        public int getTotalWorkOrders() {
            return totalWorkOrders;
        }

        public void setTotalWorkOrders(int totalWorkOrders) {
            this.totalWorkOrders = totalWorkOrders;
        }

        public BigDecimal getQualifiedQuantity() {
            return qualifiedQuantity;
        }

        public void setQualifiedQuantity(BigDecimal qualifiedQuantity) {
            this.qualifiedQuantity = qualifiedQuantity;
        }

        public BigDecimal getDefectiveQuantity() {
            return defectiveQuantity;
        }

        public void setDefectiveQuantity(BigDecimal defectiveQuantity) {
            this.defectiveQuantity = defectiveQuantity;
        }

        public int getRunningOrDone() {
            return runningOrDone;
        }

        public void setRunningOrDone(int runningOrDone) {
            this.runningOrDone = runningOrDone;
        }
    }

    public static class StatusCount {
        private int status;
        private int count;

        public int getStatus() {
            return status;
        }

        public void setStatus(int status) {
            this.status = status;
        }

        public int getCount() {
            return count;
        }

        public void setCount(int count) {
            this.count = count;
        }
    }

    public static class CategoryAmount {
        private int category;
        private BigDecimal amount;

        public int getCategory() {
            return category;
        }

        public void setCategory(int category) {
            this.category = category;
        }

        public BigDecimal getAmount() {
            return amount;
        }

        public void setAmount(BigDecimal amount) {
            this.amount = amount;
        }
    }

    public static class LedgerTotals {
        private BigDecimal totalReceivable;
        private BigDecimal receivedAmount;
        private BigDecimal totalPayable;
        private BigDecimal paidAmount;

        public BigDecimal getTotalReceivable() {
            return totalReceivable;
        }

        public void setTotalReceivable(BigDecimal totalReceivable) {
            this.totalReceivable = totalReceivable;
        }

        public BigDecimal getReceivedAmount() {
            return receivedAmount;
        }

        public void setReceivedAmount(BigDecimal receivedAmount) {
            this.receivedAmount = receivedAmount;
        }

        public BigDecimal getTotalPayable() {
            return totalPayable;
        }

        public void setTotalPayable(BigDecimal totalPayable) {
            this.totalPayable = totalPayable;
        }

        public BigDecimal getPaidAmount() {
            return paidAmount;
        }

        public void setPaidAmount(BigDecimal paidAmount) {
            this.paidAmount = paidAmount;
        }
    }
}
