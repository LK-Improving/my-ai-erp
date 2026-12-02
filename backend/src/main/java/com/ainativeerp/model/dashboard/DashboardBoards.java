package com.ainativeerp.model.dashboard;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 四块看板各自的最新一行。只取工作台总览要用的列。 */
public final class DashboardBoards {

    private DashboardBoards() {
    }

    public static class Sales {
        private LocalDateTime statDate;
        private int totalOrders;
        private BigDecimal totalOrderAmount;
        private BigDecimal growthRate;
        private int totalCustomers;
        private int newCustomers;

        public LocalDateTime getStatDate() {
            return statDate;
        }

        public void setStatDate(LocalDateTime statDate) {
            this.statDate = statDate;
        }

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

        public BigDecimal getGrowthRate() {
            return growthRate;
        }

        public void setGrowthRate(BigDecimal growthRate) {
            this.growthRate = growthRate;
        }

        public int getTotalCustomers() {
            return totalCustomers;
        }

        public void setTotalCustomers(int totalCustomers) {
            this.totalCustomers = totalCustomers;
        }

        public int getNewCustomers() {
            return newCustomers;
        }

        public void setNewCustomers(int newCustomers) {
            this.newCustomers = newCustomers;
        }
    }

    public static class Inventory {
        private int totalProducts;
        private BigDecimal totalValue;
        private BigDecimal turnoverRate;
        private int lowStockProducts;
        private int outOfStockProducts;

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

        public BigDecimal getTurnoverRate() {
            return turnoverRate;
        }

        public void setTurnoverRate(BigDecimal turnoverRate) {
            this.turnoverRate = turnoverRate;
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

    public static class Production {
        private int totalProductionOrders;
        private BigDecimal completionRate;
        private BigDecimal qualityRate;
        private BigDecimal equipmentUtilization;

        public int getTotalProductionOrders() {
            return totalProductionOrders;
        }

        public void setTotalProductionOrders(int totalProductionOrders) {
            this.totalProductionOrders = totalProductionOrders;
        }

        public BigDecimal getCompletionRate() {
            return completionRate;
        }

        public void setCompletionRate(BigDecimal completionRate) {
            this.completionRate = completionRate;
        }

        public BigDecimal getQualityRate() {
            return qualityRate;
        }

        public void setQualityRate(BigDecimal qualityRate) {
            this.qualityRate = qualityRate;
        }

        public BigDecimal getEquipmentUtilization() {
            return equipmentUtilization;
        }

        public void setEquipmentUtilization(BigDecimal equipmentUtilization) {
            this.equipmentUtilization = equipmentUtilization;
        }
    }

    public static class Finance {
        private BigDecimal totalRevenue;
        private BigDecimal netProfit;
        private BigDecimal profitMargin;
        private BigDecimal cashFlow;
        private BigDecimal totalReceivable;
        private BigDecimal totalPayable;

        public BigDecimal getTotalRevenue() {
            return totalRevenue;
        }

        public void setTotalRevenue(BigDecimal totalRevenue) {
            this.totalRevenue = totalRevenue;
        }

        public BigDecimal getNetProfit() {
            return netProfit;
        }

        public void setNetProfit(BigDecimal netProfit) {
            this.netProfit = netProfit;
        }

        public BigDecimal getProfitMargin() {
            return profitMargin;
        }

        public void setProfitMargin(BigDecimal profitMargin) {
            this.profitMargin = profitMargin;
        }

        public BigDecimal getCashFlow() {
            return cashFlow;
        }

        public void setCashFlow(BigDecimal cashFlow) {
            this.cashFlow = cashFlow;
        }

        public BigDecimal getTotalReceivable() {
            return totalReceivable;
        }

        public void setTotalReceivable(BigDecimal totalReceivable) {
            this.totalReceivable = totalReceivable;
        }

        public BigDecimal getTotalPayable() {
            return totalPayable;
        }

        public void setTotalPayable(BigDecimal totalPayable) {
            this.totalPayable = totalPayable;
        }
    }
}
