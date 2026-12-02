package com.ainativeerp.service.production;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;

import com.ainativeerp.exception.ProductionFailures;
import com.ainativeerp.mapper.production.ProductionMapper;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProductionServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String ID = "11111111-1111-1111-1111-111111111111";

    private ProductionMapper mapper;
    private ProductionService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        mapper = mock(ProductionMapper.class);
        json = new ObjectMapper();
        service = new ProductionService(mapper, SalesPilotAllowList.parse(USER + "@" + TENANT), json);
    }

    @Test
    void documentNumbersMatchDotNetRange() {
        LocalDateTime when = LocalDateTime.of(2026, 7, 9, 8, 0);
        assertThat(ProductionService.documentNo("BOM", when, 1000)).isEqualTo("BOM202607091000");
        assertThat(ProductionService.documentNo("MO", when, 9998)).isEqualTo("MO202607099998");
        assertThat(ProductionService.documentNo("WO", when, 1000)).isEqualTo("WO202607091000");
        assertThat(ProductionService.documentNo("MI", when, 1000)).isEqualTo("MI202607091000");
        assertThatThrownBy(() -> ProductionService.documentNo("MO", when, 9999))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void productionOrderFollowsDraftReleaseAndInProgressComplete() {
        when(mapper.productionOrderStatus(ID)).thenReturn(1);
        assertThatThrownBy(() -> service.releaseProductionOrder(USER, TENANT, ID))
                .isInstanceOf(ProductionFailures.Conflict.class)
                .hasMessage("只有草稿状态的生产订单才能下达");
        verify(mapper, never()).releaseProductionOrder(any(), any());

        when(mapper.productionOrderStatus(ID)).thenReturn(0);
        assertThatThrownBy(() -> service.completeProductionOrder(USER, TENANT, ID))
                .isInstanceOf(ProductionFailures.Conflict.class)
                .hasMessage("只有生产中的订单才能完成");
        verify(mapper, never()).completeProductionOrder(any(), any());

        when(mapper.productionOrderStatus(ID)).thenReturn(3);
        assertThatThrownBy(() -> service.cancelProductionOrder(USER, TENANT, ID))
                .isInstanceOf(ProductionFailures.Conflict.class)
                .hasMessage("已完成或已关闭的订单不能取消");
        when(mapper.productionOrderStatus(ID)).thenReturn(4);
        assertThatThrownBy(() -> service.cancelProductionOrder(USER, TENANT, ID))
                .isInstanceOf(ProductionFailures.Conflict.class)
                .hasMessage("已完成或已关闭的订单不能取消");
        verify(mapper, never()).cancelProductionOrder(any(), anyInt(), any());
    }

    @Test
    void workOrderReportRequiresInProgressAndCompletedCannotCancel() {
        when(mapper.workOrderStatus(ID)).thenReturn(0);
        ObjectNode report = json.createObjectNode().put("reportQuantity", "2");
        assertThatThrownBy(() -> service.reportWorkOrder(USER, TENANT, ID, report))
                .isInstanceOf(ProductionFailures.Conflict.class)
                .hasMessage("只有执行中的工单才能报工");
        verify(mapper, never()).applyWorkReport(any(), any(), any(), any(), any());
        verify(mapper, never()).insertWorkReport(any(), any(), any(), any(), any(), any(), any(), any(), any());

        when(mapper.workOrderStatus(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.cancelWorkOrder(USER, TENANT, ID))
                .isInstanceOf(ProductionFailures.Conflict.class)
                .hasMessage("已完成的工单不能取消");
        verify(mapper, never()).cancelWorkOrder(any(), anyInt(), any());

        when(mapper.workOrderStatus(ID)).thenReturn(0);
        assertThatThrownBy(() -> service.completeWorkOrder(USER, TENANT, ID))
                .isInstanceOf(ProductionFailures.Conflict.class)
                .hasMessage("只有执行中的工单才能完成");
        when(mapper.workOrderStatus(ID)).thenReturn(1);
        assertThatThrownBy(() -> service.startWorkOrder(USER, TENANT, ID))
                .isInstanceOf(ProductionFailures.Conflict.class)
                .hasMessage("只有待执行的工单才能开始");
    }

    @Test
    void materialIssueCompletesOnlyFromDraft() {
        when(mapper.materialIssueStatus(ID)).thenReturn(1);
        assertThatThrownBy(() -> service.completeMaterialIssue(USER, TENANT, ID))
                .isInstanceOf(ProductionFailures.Conflict.class)
                .hasMessage("只有草稿状态的领料单才能完成");
        verify(mapper, never()).completeMaterialIssue(any(), any());

        when(mapper.materialIssueStatus(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.cancelMaterialIssue(USER, TENANT, ID))
                .isInstanceOf(ProductionFailures.Conflict.class)
                .hasMessage("已完成的领料单不能取消");
        verify(mapper, never()).cancelMaterialIssue(any(), anyInt(), any());
    }

    @Test
    void bomNameIsRequiredAndEmptyItemsDoNotReplaceRows() {
        ObjectNode missingName = json.createObjectNode().put("parentProductId", ID);
        assertThatThrownBy(() -> service.createBom(USER, TENANT, missingName))
                .isInstanceOf(ProductionFailures.BadRequest.class)
                .hasMessage("BOM名称不能为空");
        verify(mapper, never()).insertBom(any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any());

        when(mapper.updateBom(any(), any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(1);
        when(mapper.findBom(ID)).thenReturn("{\"id\":\"" + ID + "\"}");
        when(mapper.findBomItems(ID)).thenReturn("[]");
        ObjectNode update = json.createObjectNode();
        update.put("isActive", true);
        update.set("items", json.createArrayNode());
        assertThat(service.updateBom(USER, TENANT, ID, update).data().get("items")).isEmpty();
        verify(mapper, never()).retireBomItems(any(), any());
    }
}
