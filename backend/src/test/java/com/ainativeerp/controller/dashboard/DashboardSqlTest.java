package com.ainativeerp.controller.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.ainativeerp.mapper.dashboard.DashboardMapper;
import com.ainativeerp.security.DashboardSecurityConfiguration;
import com.ainativeerp.service.dashboard.DashboardService;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class DashboardSqlTest {

    @Test
    void overviewReadsFourBoardsWithoutWriting() throws Exception {
        for (String name : List.of(
                "selectLatestSales", "selectLatestInventory", "selectLatestProduction", "selectLatestFinance")) {
            String sql = sql(name).toLowerCase();
            assertThat(sql).contains("\"isdeleted\" = false");
            assertThat(sql).contains("limit 1");
            assertThat(sql).doesNotContain("insert ");
            assertThat(sql).doesNotContain("update ");
        }
        assertThat(sql("selectLatestSales")).contains("\"SalesDashboards\"");
        assertThat(sql("selectLatestInventory")).contains("\"InventoryDashboards\"");
        assertThat(sql("selectLatestProduction")).contains("\"ProductionDashboards\"");
        assertThat(sql("selectLatestFinance")).contains("\"FinanceDashboards\"");
    }

    @Test
    void refreshQueriesFollowTheDotNetFilters() throws Exception {
        assertThat(sql("selectLatestSalesBoard").toLowerCase()).doesNotContain("\"isdeleted\" = false");
        assertThat(sql("salesInMonth")).contains("\"IsDeleted\" = FALSE");
        assertThat(sql("salesInMonth")).contains("\"Status\" IN (4, 5)");
        assertThat(sql("salesTopProducts")).contains("o.\"IsDeleted\" = FALSE");
        assertThat(sql("salesTopProducts").toLowerCase()).doesNotContain("i.\"isdeleted\"");
        assertThat(sql("outboundQuantity").toLowerCase()).doesNotContain("isdeleted");
        assertThat(sql("salesRevenue")).contains("\"Status\" <> 7");
        assertThat(sql("expenseTotal")).contains("\"Status\" <> 3");
        assertThat(sql("expenseCategories").toLowerCase()).doesNotContain("status");
        assertThat(sql("productFallback"))
                .contains("COUNT(*)::int AS totalProducts", "FROM \"Products\"", "\"IsDeleted\" = FALSE")
                .doesNotContain("StandardPrice", "SafetyStockLevel", "totalValue", "lowStockProducts");
        assertThat(sql("insertSalesBoard")).contains("INSERT INTO \"SalesDashboards\"");
        assertThat(sql("updateSalesBoard")).doesNotContain("\"SalesTrend\"");
    }

    @Test
    void refreshBindsSqlComparisonOperatorsWithoutXmlEscaping() {
        var configuration = new org.apache.ibatis.session.Configuration();
        configuration.addMapper(DashboardMapper.class);
        var start = LocalDateTime.of(2026, 7, 1, 0, 0);
        var parameters = Map.of("start", start, "end", start.plusMonths(1));
        for (String name : List.of("salesInMonth", "salesNet", "salesTopProducts", "countNewCustomers",
                "outboundQuantity", "productionInMonth", "workInMonth", "workStatuses",
                "salesRevenue", "expenseTotal", "expenseCategories")) {
            var statement = configuration.getMappedStatement(DashboardMapper.class.getName() + "." + name);
            assertThat(statement.getBoundSql(parameters).getSql())
                    .as(name)
                    .contains(">= CAST(? AS timestamp)", "< CAST(? AS timestamp)")
                    .doesNotContain("&lt;");
        }
        for (String name : List.of("inventoryBalance", "lowStockAlerts")) {
            var statement = configuration.getMappedStatement(DashboardMapper.class.getName() + "." + name);
            assertThat(statement.getBoundSql(Map.of()).getSql())
                    .as(name)
                    .contains("\"QuantityOnHand\" < COALESCE")
                    .doesNotContain("&lt;");
        }
    }

    @Test
    void boardReadsAndRefreshesAreRegisteredBesideTheSalesSnapshot() {
        assertThat(DashboardPaths.isOverview("GET", "/api/Dashboard/overview")).isTrue();
        assertThat(DashboardPaths.isOverview("POST", "/api/Dashboard/refresh-all")).isFalse();
        assertThat(DashboardPaths.matches("GET", "/api/Dashboard/overview")).isTrue();
        assertThat(DashboardPaths.matches("POST", "/api/Dashboard/refresh-all")).isTrue();
        assertThat(DashboardPaths.matches("GET", "/api/SalesDashboard/latest")).isFalse();
        assertThat(DashboardPaths.matches("GET", "/api/SalesDashboard/2026-07-09")).isTrue();
        assertThat(DashboardPaths.matches("POST", "/api/SalesDashboard/refresh")).isTrue();
        assertThat(DashboardPaths.matches("GET", "/api/InventoryDashboard/latest")).isTrue();
        assertThat(DashboardPaths.matches("GET", "/api/ProductionDashboard/2026-07-09T00:00:00")).isTrue();
        assertThat(DashboardPaths.matches("POST", "/api/FinanceDashboard/refresh")).isTrue();
        assertThat(DashboardPaths.matches("POST", "/api/Dashboard/overview")).isFalse();
        assertThat(DashboardDates.day("2026-07-09T15:04:05+08:00"))
                .isEqualTo(java.time.LocalDateTime.of(2026, 7, 9, 0, 0));
        assertThat(DashboardController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
        assertThat(DashboardSecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
    }

    @Test
    void moneyStaysATwoDecimalString() {
        assertThat(DashboardService.money(new BigDecimal("12500.50"))).isEqualTo("12500.50");
        assertThat(DashboardService.money(new BigDecimal("0.00"))).isEqualTo("0.00");
        assertThat(DashboardService.money(null)).isNull();
    }

    private static String sql(String name) throws Exception {
        Method method = DashboardMapper.class.getMethod(name, parameterTypes(name));
        for (Annotation annotation : method.getDeclaredAnnotations()) {
            if (annotation instanceof Select select) {
                return String.join("\n", select.value());
            }
            if (annotation instanceof Insert insert) {
                return String.join("\n", insert.value());
            }
            if (annotation instanceof Update update) {
                return String.join("\n", update.value());
            }
        }
        throw new AssertionError(name);
    }

    private static Class<?>[] parameterTypes(String name) throws Exception {
        for (Method method : DashboardMapper.class.getMethods()) {
            if (method.getName().equals(name)) {
                return method.getParameterTypes();
            }
        }
        throw new AssertionError(name);
    }
}
