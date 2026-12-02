package com.ainativeerp.service.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;

import com.ainativeerp.exception.InventoryFailures;
import com.ainativeerp.mapper.inventory.InventoryMapper;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InventoryServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String ID = "11111111-1111-1111-1111-111111111111";
    private static final String OTHER = "22222222-2222-2222-2222-222222222222";

    private InventoryMapper mapper;
    private InventoryService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        mapper = mock(InventoryMapper.class);
        json = new ObjectMapper();
        service = new InventoryService(mapper, SalesPilotAllowList.parse(USER + "@" + TENANT), json);
    }

    @Test
    void documentNumbersMatchDotNetRange() {
        LocalDateTime when = LocalDateTime.of(2026, 7, 9, 8, 1, 2);
        assertThat(InventoryService.warehouseCode(when, 100)).isEqualTo("WH20260709100");
        assertThat(InventoryService.warehouseCode(when, 998)).isEqualTo("WH20260709998");
        assertThat(InventoryService.transactionNo(when, 1000)).isEqualTo("TXN202607090801021000");
        assertThat(InventoryService.documentNo("MV", when, 1000)).isEqualTo("MV202607091000");
        assertThat(InventoryService.documentNo("CNT", when, 9998)).isEqualTo("CNT202607099998");
        assertThatThrownBy(() -> InventoryService.warehouseCode(when, 999))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void movementAndCountRejectTheWrongStatus() {
        ObjectNode sameWarehouse = json.createObjectNode()
                .put("fromWarehouseId", ID)
                .put("toWarehouseId", ID);
        sameWarehouse.putArray("items").addObject().put("productId", ID).put("quantity", "1");
        assertThatThrownBy(() -> service.createMovement(USER, TENANT, sameWarehouse))
                .isInstanceOf(InventoryFailures.BadRequest.class)
                .hasMessage("源仓库和目标仓库不能相同");

        when(mapper.movementStatus(ID)).thenReturn(1);
        assertThatThrownBy(() -> service.shipMovement(USER, TENANT, ID))
                .isInstanceOf(InventoryFailures.Conflict.class)
                .hasMessage("只有草稿状态的调拨单才能发货");
        when(mapper.movementStatus(ID)).thenReturn(0);
        assertThatThrownBy(() -> service.completeMovement(USER, TENANT, ID))
                .isInstanceOf(InventoryFailures.Conflict.class)
                .hasMessage("只有运输中的调拨单才能完成");
        when(mapper.movementStatus(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.cancelMovement(USER, TENANT, ID))
                .isInstanceOf(InventoryFailures.Conflict.class)
                .hasMessage("已完成的调拨单不能取消");
        verify(mapper, never()).cancelMovement(any(), anyInt(), any());

        when(mapper.countStatus(ID)).thenReturn(1);
        assertThatThrownBy(() -> service.startCount(USER, TENANT, ID))
                .isInstanceOf(InventoryFailures.Conflict.class)
                .hasMessage("只有草稿状态的盘点单才能开始");
        when(mapper.countStatus(ID)).thenReturn(2);
        when(mapper.findCount(ID)).thenReturn("{\"id\":\"" + ID + "\",\"warehouseId\":null}");
        assertThatThrownBy(() -> service.approveCount(USER, TENANT, ID))
                .isInstanceOf(InventoryFailures.Conflict.class)
                .hasMessage("盘点单未指定仓库，无法调整库存");
        verify(mapper, never()).insertBalance(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void completingAMovementWithoutStockDoesNotWriteATransaction() {
        when(mapper.movementStatus(ID)).thenReturn(1);
        when(mapper.findMovement(ID)).thenReturn(
                "{\"id\":\"" + ID + "\",\"movementNo\":\"MV1\",\"fromWarehouseId\":\"" + ID
                        + "\",\"toWarehouseId\":\"" + OTHER + "\",\"operator\":\"System\"}");
        when(mapper.findMovementItems(ID)).thenReturn(
                "[{\"productId\":\"" + ID + "\",\"quantity\":2}]");
        when(mapper.findBalance(ID, ID)).thenReturn(null);
        assertThatThrownBy(() -> service.completeMovement(USER, TENANT, ID))
                .isInstanceOf(InventoryFailures.Conflict.class)
                .hasMessageContaining("无库存余额");
        verify(mapper, never()).insertTransaction(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), any(), any());
        verify(mapper, never()).insertBalance(any(), any(), any(), any(), anyInt(), any());
        verify(mapper, never()).completeMovement(any(), any());
    }

    @Test
    void omittedWarehouseFlagsResetLikeDotNetDefaults() {
        when(mapper.updateWarehouse(any(), any(), any(), any(), any(), anyInt(), anyBoolean(), any())).thenReturn(1);
        when(mapper.findWarehouse(ID)).thenReturn("{\"id\":\"" + ID + "\"}");
        ObjectNode body = json.createObjectNode().put("warehouseName", "仓");
        assertThat(service.updateWarehouse(USER, TENANT, ID, body).data().get("id").asText()).isEqualTo(ID);
        verify(mapper).updateWarehouse(eq(ID), eq("仓"), isNull(), isNull(), isNull(), eq(0), eq(false), any());
    }
}
