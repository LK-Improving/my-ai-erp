package com.ainativeerp.model.chat.vo;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DashboardAnalysisRequest(
        @JsonAlias("SalesAmount") BigDecimal salesAmount,
        @JsonAlias("OrderCount") BigDecimal orderCount,
        @JsonAlias("InventoryAlerts") BigDecimal inventoryAlerts,
        @JsonAlias("CustomerCount") BigDecimal customerCount,
        @JsonAlias("RecentOrders") String recentOrders) {

    public int orders() {
        return count(orderCount);
    }

    public int alerts() {
        return count(inventoryAlerts);
    }

    public int customers() {
        return count(customerCount);
    }

    private static int count(BigDecimal value) {
        return value == null ? 0 : value.intValueExact();
    }
}
