package com.ainativeerp.service.fulfillment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.ainativeerp.exception.FulfillmentFailures;
import com.ainativeerp.mapper.fulfillment.FulfillmentMapper;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FulfillmentServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String ID = "11111111-1111-1111-1111-111111111111";
    private static final String PRODUCT = "22222222-2222-2222-2222-222222222222";

    private FulfillmentMapper mapper;
    private FulfillmentService service;

    @BeforeEach
    void setUp() {
        mapper = mock(FulfillmentMapper.class);
        service = new FulfillmentService(mapper, SalesPilotAllowList.parse(USER + "@" + TENANT), new ObjectMapper());
    }

    @Test
    void productionOrderNumberUsesUtcClockFormat() {
        assertThat(FulfillmentService.productionOrderNo(LocalDateTime.of(2026, 7, 9, 8, 1, 2)))
                .isEqualTo("PO-20260709080102");
    }

    @Test
    void aMissingOrBlockedOrderDoesNotWrite() {
        when(mapper.findOrder(ID)).thenReturn(null);
        FulfillmentService.Result missing = service.confirm(USER, TENANT, ID);
        assertThat(missing.success()).isFalse();
        assertThat(missing.errors()).containsExactly("订单不存在: " + ID);
        assertThat(service.orderResponse(missing).get("message").asText()).isEqualTo("订单确认失败");
        assertThat(service.salesResponse(missing).get("success").asBoolean()).isTrue();
        assertThat(service.salesResponse(missing).get("data").get("success").asBoolean()).isFalse();

        when(mapper.findOrder(ID)).thenReturn("{\"id\":\"" + ID + "\",\"orderNumber\":\"SO1\",\"status\":3}");
        FulfillmentService.Result blocked = service.confirm(USER, TENANT, ID);
        assertThat(blocked.errors()).containsExactly("订单状态不允许履约: Processing");
        verify(mapper, never()).approveOrder(eq(ID), any());
        verify(mapper, never()).insertProduction(any(), any(), any(), any(), any(), any());
    }

    @Test
    void shortageCreatesADraftProductionOrderAndStillApproves() {
        when(mapper.findOrder(ID)).thenReturn(
                "{\"id\":\"" + ID + "\",\"orderNumber\":\"SO1\",\"status\":0,\"createdAt\":\"2026-07-01T00:00:00\"}");
        when(mapper.findItems(ID)).thenReturn(
                "[{\"productId\":\"" + PRODUCT + "\",\"productName\":\"螺栓\",\"quantity\":5}]");
        when(mapper.findBalance(PRODUCT)).thenReturn("{\"onHand\":3,\"reserved\":1}");
        when(mapper.findDraftProduction(PRODUCT)).thenReturn(null);
        when(mapper.approveOrder(eq(ID), any())).thenReturn(1);

        FulfillmentService.Result result = service.confirm(USER, TENANT, ID);

        assertThat(result.success()).isTrue();
        assertThat(result.message()).isEqualTo("订单确认成功，已启动履约流程");
        assertThat(result.actions().get(0)).startsWith("✓ 已创建生产订单: PO-");
        assertThat(result.actions().get(0)).contains("产品: 螺栓, 数量: 3");
        verify(mapper).insertProduction(any(), any(), any(), eq(BigDecimal.valueOf(3)), eq(PRODUCT), any());
    }

    @Test
    void enoughStockOnlyApprovesAndAnExistingDraftIsNotDuplicated() {
        when(mapper.findOrder(ID)).thenReturn("{\"id\":\"" + ID + "\",\"orderNumber\":\"SO1\",\"status\":2}");
        when(mapper.findItems(ID)).thenReturn(
                "[{\"productId\":\"" + PRODUCT + "\",\"productName\":\"螺栓\",\"quantity\":2}]");
        when(mapper.findBalance(PRODUCT)).thenReturn("{\"onHand\":2,\"reserved\":0}");
        when(mapper.approveOrder(eq(ID), any())).thenReturn(1);

        FulfillmentService.Result reserved = service.confirm(USER, TENANT, ID);
        assertThat(reserved.actions()).containsExactly("✓ 库存预留成功");
        verify(mapper, never()).insertProduction(any(), any(), any(), any(), any(), any());

        when(mapper.findBalance(PRODUCT)).thenReturn(null);
        when(mapper.findDraftProduction(PRODUCT)).thenReturn("PO-existing");
        FulfillmentService.Result existing = service.confirm(USER, TENANT, ID);
        assertThat(existing.actions()).containsExactly("⚠ 产品 螺栓 已有生产订单: PO-existing");
        verify(mapper, never()).insertProduction(any(), any(), any(), any(), any(), any());
    }

    @Test
    void statusFollowsTheOrderFulfillmentComparisonsIncludingCancelled() {
        when(mapper.findOrder(ID)).thenReturn(
                "{\"id\":\"" + ID + "\",\"orderNumber\":\"SO1\",\"status\":7,"
                        + "\"createdAt\":\"2026-07-01T00:00:00\",\"updatedAt\":\"2026-07-02T00:00:00\"}");
        var status = service.status(USER, TENANT, ID);
        assertThat(status.get("data").get("fulfillmentStage").asText()).isEqualTo("Cancelled");
        assertThat(status.get("data").get("isCompleted").asBoolean()).isFalse();
        assertThat(status.get("data").get("steps")).hasSize(4);
        assertThat(status.get("data").get("steps").get(3).get("stepName").asText()).isEqualTo("已发货");

        when(mapper.findOrder(ID)).thenReturn(null);
        assertThatThrownBy(() -> service.status(USER, TENANT, ID))
                .isInstanceOf(FulfillmentFailures.Missing.class)
                .hasMessage("订单不存在: " + ID);
        assertThatThrownBy(() -> service.confirm(USER, "not-a-uuid", ID))
                .isInstanceOf(FulfillmentFailures.AccessDenied.class);
        verify(mapper, never()).findOrder("not-called");
    }
}
