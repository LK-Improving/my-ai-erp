package com.ainativeerp.service.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import com.ainativeerp.exception.DashboardFailures;
import com.ainativeerp.mapper.dashboard.DashboardMapper;
import com.ainativeerp.model.dashboard.BoardRow;
import com.ainativeerp.model.dashboard.DashboardFacts;
import com.ainativeerp.security.SalesPilotAllowList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DashboardServiceTest {

    private static final LocalDateTime DAY = LocalDateTime.of(2026, 7, 9, 0, 0);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-07-09T01:02:03Z"), ZoneOffset.UTC);

    @Mock
    private DashboardMapper boards;

    @Mock
    private SalesPilotAllowList allowList;

    private DashboardService service;

    @BeforeEach
    void setUp() {
        service = new DashboardService(boards, allowList, CLOCK);
    }

    @Test
    void deniedIdentityDoesNotQuery() {
        when(allowList.permits("ann", "tenant")).thenReturn(false);

        assertThatThrownBy(() -> service.salesLatest("ann", "tenant"))
                .isInstanceOf(DashboardFailures.AccessDenied.class);

        verifyNoInteractions(boards);
    }

    @Test
    void missingSalesBoardUsesTheDotNetMessage() {
        when(allowList.permits("ann", "tenant")).thenReturn(true);
        when(boards.selectSalesOn(DAY)).thenReturn(null);

        assertThatThrownBy(() -> service.salesByDate("ann", "tenant", DAY))
                .isInstanceOf(DashboardFailures.Missing.class)
                .hasMessage("找不到2026-07-09的销售看板数据");
    }

    @Test
    void refreshSalesComputesGrowthAndInsertsANewRow() {
        when(allowList.permits("ann", "tenant")).thenReturn(true);
        DashboardFacts.SalesMonth month = new DashboardFacts.SalesMonth();
        month.setTotalOrders(2);
        month.setTotalOrderAmount(new BigDecimal("100.00"));
        month.setShippedOrders(1);
        month.setCompletedOrders(1);
        month.setTotalCustomers(1);
        when(boards.salesInMonth(any(), any())).thenReturn(month);
        when(boards.salesNet(any(), any())).thenReturn(new BigDecimal("50.00"));
        when(boards.countNewCustomers(any(), any())).thenReturn(3);
        DashboardFacts.ProductQty product = new DashboardFacts.ProductQty();
        product.setProductId("aabbccdd-eeff-0011-2233-445566778899");
        product.setQuantity(4);
        when(boards.salesTopProducts(any(), any())).thenReturn(List.of(product));
        when(boards.selectSalesOn(DAY)).thenReturn(null);

        var body = service.refreshSales("ann", "tenant", DAY);

        ArgumentCaptor<BoardRow> saved = ArgumentCaptor.forClass(BoardRow.class);
        verify(boards).insertSalesBoard(saved.capture());
        verify(boards, never()).updateSalesBoard(any());
        BoardRow row = saved.getValue();
        assertThat(row.getGrowthRate()).isEqualByComparingTo("100.00");
        assertThat(row.getTotalOrderAmount()).isEqualByComparingTo("100.00");
        assertThat(row.getNewCustomers()).isEqualTo(3);
        assertThat(row.getSalesTrend()).isEqualTo("[]");
        assertThat(row.getTopProducts()).isEqualTo(
                "[{\"ProductId\":\"aabbccdd-eeff-0011-2233-445566778899\",\"Quantity\":4}]");
        assertThat(row.getCreatedAt()).isEqualTo(LocalDateTime.of(2026, 7, 9, 1, 2, 3));
        assertThat(body.get("growthRate")).isEqualTo(row.getGrowthRate());
        assertThat(body.get("totalOrders")).isEqualTo(2);
    }

    @Test
    void zeroPreviousMonthKeepsGrowthAtZero() {
        when(allowList.permits("ann", "tenant")).thenReturn(true);
        when(boards.salesInMonth(any(), any())).thenReturn(new DashboardFacts.SalesMonth());
        when(boards.salesNet(any(), any())).thenReturn(BigDecimal.ZERO);
        when(boards.selectSalesOn(DAY)).thenReturn(null);

        service.refreshSales("ann", "tenant", DAY);

        ArgumentCaptor<BoardRow> saved = ArgumentCaptor.forClass(BoardRow.class);
        verify(boards).insertSalesBoard(saved.capture());
        assertThat(saved.getValue().getGrowthRate()).isEqualByComparingTo("0.00");
    }

    @Test
    void inventoryWithoutBalancesUsesTheProductFallback() {
        when(allowList.permits("ann", "tenant")).thenReturn(true);
        DashboardFacts.BalanceStats empty = new DashboardFacts.BalanceStats();
        when(boards.inventoryBalance()).thenReturn(empty);
        DashboardFacts.ProductFallback products = new DashboardFacts.ProductFallback();
        products.setTotalProducts(4);
        products.setTotalValue(new BigDecimal("10.00"));
        products.setLowStockProducts(1);
        when(boards.productFallback()).thenReturn(products);
        when(boards.outboundQuantity(any(), any())).thenReturn(BigDecimal.TEN);
        when(boards.countSlowProducts(any())).thenReturn(2);
        when(boards.selectInventoryOn(DAY)).thenReturn(null);

        var body = service.refreshInventory("ann", "tenant", DAY);

        ArgumentCaptor<BoardRow> saved = ArgumentCaptor.forClass(BoardRow.class);
        verify(boards).insertInventoryBoard(saved.capture());
        BoardRow row = saved.getValue();
        assertThat(row.getTotalProducts()).isEqualTo(4);
        assertThat(row.getTotalQuantity()).isEqualByComparingTo("0.00");
        assertThat(row.getTotalValue()).isEqualByComparingTo("0.00");
        assertThat(row.getLowStockProducts()).isEqualTo(0);
        assertThat(row.getOutOfStockProducts()).isEqualTo(0);
        assertThat(row.getTurnoverRate()).isEqualByComparingTo("0.00");
        assertThat(row.getSlowMovingProducts()).isEqualTo(2);
        assertThat(row.getStockDistribution()).isEqualTo("[]");
        assertThat(row.getStockAlerts()).isEqualTo("[]");
        assertThat(body.get("totalProducts")).isEqualTo(4);
        assertThat(body.get("totalQuantity")).isEqualTo(new BigDecimal("0.00"));
        assertThat(body.get("totalValue")).isEqualTo(new BigDecimal("0.00"));
        assertThat(body.get("lowStockProducts")).isEqualTo(0);
        assertThat(body.get("outOfStockProducts")).isEqualTo(0);
    }

    @Test
    void inventoryWithoutBalanceOrProductsUpdatesExistingBoardWithZeros() {
        when(allowList.permits("ann", "tenant")).thenReturn(true);
        BoardRow existing = new BoardRow();
        existing.setTotalProducts(5);
        existing.setTotalQuantity(new BigDecimal("50"));
        existing.setTotalValue(new BigDecimal("100"));
        existing.setLowStockProducts(2);
        existing.setOutOfStockProducts(1);
        when(boards.selectInventoryOn(DAY)).thenReturn(existing);

        var body = service.refreshInventory("ann", "tenant", DAY);

        verify(boards).updateInventoryBoard(existing);
        verify(boards, never()).insertInventoryBoard(any());
        assertThat(existing.getTotalProducts()).isZero();
        assertThat(existing.getTotalQuantity()).isEqualByComparingTo("0.00");
        assertThat(existing.getTotalValue()).isEqualByComparingTo("0.00");
        assertThat(existing.getLowStockProducts()).isZero();
        assertThat(existing.getOutOfStockProducts()).isZero();
        assertThat(body.get("stockAlerts")).isEqualTo("[]");
    }

    @Test
    void inventoryTurnoverUsesBankersRounding() {
        when(allowList.permits("ann", "tenant")).thenReturn(true);
        DashboardFacts.BalanceStats balances = new DashboardFacts.BalanceStats();
        balances.setBalanceCount(2);
        balances.setTotalProducts(2);
        balances.setTotalQuantity(new BigDecimal("8"));
        balances.setTotalValue(new BigDecimal("16"));
        balances.setLowStockProducts(1);
        balances.setOutOfStockProducts(0);
        when(boards.inventoryBalance()).thenReturn(balances);
        when(boards.outboundQuantity(any(), any())).thenReturn(BigDecimal.ONE);
        when(boards.countSlowProducts(any())).thenReturn(0);
        when(boards.selectInventoryOn(DAY)).thenReturn(null);

        service.refreshInventory("ann", "tenant", DAY);

        ArgumentCaptor<BoardRow> saved = ArgumentCaptor.forClass(BoardRow.class);
        verify(boards).insertInventoryBoard(saved.capture());
        BoardRow row = saved.getValue();
        assertThat(row.getTotalProducts()).isEqualTo(2);
        assertThat(row.getTotalQuantity()).isEqualByComparingTo("8.00");
        assertThat(row.getTotalValue()).isEqualByComparingTo("16.00");
        assertThat(row.getLowStockProducts()).isEqualTo(1);
        assertThat(row.getOutOfStockProducts()).isEqualTo(0);
        assertThat(row.getTurnoverRate()).isEqualByComparingTo("12.50");
        verify(boards, never()).productFallback();
    }

    @Test
    void existingSalesRowIsUpdatedAndKeepsTheTrend() {
        when(allowList.permits("ann", "tenant")).thenReturn(true);
        when(boards.salesInMonth(any(), any())).thenReturn(new DashboardFacts.SalesMonth());
        when(boards.salesNet(any(), any())).thenReturn(BigDecimal.ZERO);
        BoardRow existing = new BoardRow();
        existing.setId("11111111-1111-1111-1111-111111111111");
        existing.setSalesTrend("[1]");
        existing.setStatDate(DAY);
        when(boards.selectSalesOn(DAY)).thenReturn(existing);

        service.refreshSales("ann", "tenant", DAY);

        verify(boards).updateSalesBoard(existing);
        verify(boards, never()).insertSalesBoard(any());
        assertThat(existing.getSalesTrend()).isEqualTo("[1]");
    }

    @Test
    void refreshAllReturnsTheFourHeadlineNumbers() {
        when(allowList.permits("ann", "tenant")).thenReturn(true);
        DashboardFacts.SalesMonth month = new DashboardFacts.SalesMonth();
        month.setTotalOrders(7);
        month.setTotalOrderAmount(new BigDecimal("1.00"));
        when(boards.salesInMonth(any(), any())).thenReturn(month);
        when(boards.salesNet(any(), any())).thenReturn(BigDecimal.ZERO);
        DashboardFacts.BalanceStats balances = new DashboardFacts.BalanceStats();
        balances.setBalanceCount(1);
        balances.setTotalProducts(5);
        balances.setTotalQuantity(BigDecimal.ONE);
        balances.setTotalValue(BigDecimal.ONE);
        when(boards.inventoryBalance()).thenReturn(balances);
        when(boards.outboundQuantity(any(), any())).thenReturn(BigDecimal.ZERO);
        DashboardFacts.ProductionMonth production = new DashboardFacts.ProductionMonth();
        production.setTotalProductionOrders(3);
        production.setPlannedQuantity(BigDecimal.ONE);
        production.setCompletedQuantity(BigDecimal.ONE);
        when(boards.productionInMonth(any(), any())).thenReturn(production);
        when(boards.workInMonth(any(), any())).thenReturn(new DashboardFacts.WorkMonth());
        when(boards.salesRevenue(any(), any())).thenReturn(new BigDecimal("9.50"));
        when(boards.expenseTotal(any(), any())).thenReturn(BigDecimal.ZERO);
        when(boards.ledgerTotals()).thenReturn(new DashboardFacts.LedgerTotals());

        var body = service.refreshAll("ann", "tenant", DAY);

        assertThat(body.get("message")).isEqualTo("所有看板数据已刷新");
        assertThat(body.get("date")).isEqualTo("2026-07-09T00:00:00");
        assertThat(body.get("sales")).isEqualTo(7);
        assertThat(body.get("inventory")).isEqualTo(5);
        assertThat(body.get("production")).isEqualTo(3);
        assertThat(body.get("finance")).isEqualTo(new BigDecimal("9.50"));
    }
}
