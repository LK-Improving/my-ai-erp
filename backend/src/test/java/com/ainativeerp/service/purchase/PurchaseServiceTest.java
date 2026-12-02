package com.ainativeerp.service.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import com.ainativeerp.exception.PurchaseFailures;
import com.ainativeerp.mapper.purchase.PurchaseMapper;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PurchaseServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String ID = "11111111-1111-1111-1111-111111111111";

    private PurchaseMapper mapper;
    private PurchaseService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        mapper = mock(PurchaseMapper.class);
        json = new ObjectMapper();
        service = new PurchaseService(mapper, SalesPilotAllowList.parse(USER + "@" + TENANT), json);
    }

    @Test
    void documentNumbersMatchDotNetRange() {
        LocalDateTime when = LocalDateTime.of(2026, 7, 9, 8, 0);
        assertThat(PurchaseService.documentNo("PO", when, 1000)).isEqualTo("PO202607091000");
        assertThat(PurchaseService.documentNo("RC", when, 9998)).isEqualTo("RC202607099998");
        assertThatThrownBy(() -> PurchaseService.documentNo("PO", when, 999))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void purchaseOrderRejectsTheWrongStatus() {
        ObjectNode empty = json.createObjectNode();
        assertThatThrownBy(() -> service.createPurchaseOrder(USER, TENANT, empty))
                .isInstanceOf(PurchaseFailures.BadRequest.class)
                .hasMessage("采购订单至少要有一条明细");
        verify(mapper, never()).insertPurchaseOrder(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());

        when(mapper.purchaseOrderStatus(ID)).thenReturn(1);
        assertThatThrownBy(() -> service.updatePurchaseOrder(USER, TENANT, ID, empty))
                .isInstanceOf(PurchaseFailures.Conflict.class)
                .hasMessage("只有草稿状态的采购订单才能修改");
        assertThatThrownBy(() -> service.submitPurchaseOrder(USER, TENANT, ID))
                .isInstanceOf(PurchaseFailures.Conflict.class)
                .hasMessage("只有草稿状态的采购订单才能提交");
        when(mapper.purchaseOrderStatus(ID)).thenReturn(0);
        assertThatThrownBy(() -> service.approvePurchaseOrder(USER, TENANT, ID))
                .isInstanceOf(PurchaseFailures.Conflict.class)
                .hasMessage("只有待审批的采购订单才能审批");
        when(mapper.purchaseOrderStatus(ID)).thenReturn(4);
        assertThatThrownBy(() -> service.cancelPurchaseOrder(USER, TENANT, ID))
                .isInstanceOf(PurchaseFailures.Conflict.class)
                .hasMessage("已全部收货或已关闭的订单不能取消");
        when(mapper.purchaseOrderStatus(ID)).thenReturn(5);
        assertThatThrownBy(() -> service.cancelPurchaseOrder(USER, TENANT, ID))
                .isInstanceOf(PurchaseFailures.Conflict.class)
                .hasMessage("已全部收货或已关闭的订单不能取消");
        verify(mapper, never()).cancelPurchaseOrder(any(), anyInt(), any());
        verify(mapper, never()).updatePurchaseOrder(any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void receiptRequiresAnApprovedOrderAndPendingReceipt() {
        ObjectNode receipt = json.createObjectNode().put("purchaseOrderId", ID);
        receipt.putArray("items").addObject().put("purchaseOrderItemId", ID).put("productId", ID);
        when(mapper.purchaseOrderStatus(ID)).thenReturn(0);
        assertThatThrownBy(() -> service.createPurchaseReceipt(USER, TENANT, receipt))
                .isInstanceOf(PurchaseFailures.Conflict.class)
                .hasMessage("只有已审批或部分收货的采购订单才能收货");
        verify(mapper, never()).insertPurchaseReceipt(any(), any(), any(), any(), any(), any(), any(), any());

        when(mapper.purchaseReceiptStatus(ID)).thenReturn(1);
        assertThatThrownBy(() -> service.completePurchaseReceipt(USER, TENANT, ID))
                .isInstanceOf(PurchaseFailures.Conflict.class)
                .hasMessage("只有待收货或部分收货的收货单才能完成");
        verify(mapper, never()).completePurchaseReceipt(any(), any());
        verify(mapper, never()).refreshPurchaseOrderReceiptStatus(any(), any());
    }

    @Test
    void omittedSupplierNumbersResetLikeDotNetDefaults() {
        when(mapper.updateSupplier(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), anyInt(), anyInt(), any()))
                .thenReturn(1);
        when(mapper.findSupplier(ID)).thenReturn("{\"id\":\"" + ID + "\"}");
        ObjectNode body = json.createObjectNode().put("supplierName", "新名");
        assertThat(service.updateSupplier(USER, TENANT, ID, body).data().get("id").asText()).isEqualTo(ID);
        verify(mapper).updateSupplier(
                eq(ID),
                eq("新名"),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq(new BigDecimal("0.00")),
                eq(0),
                eq(0),
                eq(0),
                any());
    }

    @Test
    void supplierCodeMatchesTheDotNetRange() {
        LocalDateTime when = LocalDateTime.of(2026, 7, 9, 8, 0);
        assertThat(PurchaseService.supplierCode(when, 1000)).isEqualTo("SUP202607091000");
        assertThat(PurchaseService.supplierCode(when, 9998)).isEqualTo("SUP202607099998");
    }

    @Test
    void missingSupplierNameDoesNotInsert() {
        assertThatThrownBy(() -> service.createSupplier(USER, TENANT, json.createObjectNode()))
                .isInstanceOf(PurchaseFailures.BadRequest.class)
                .hasMessage("供应商名称不能为空");
        assertThatThrownBy(() -> service.createSupplier("other", TENANT, json.createObjectNode().put("supplierName", "甲")))
                .isInstanceOf(PurchaseFailures.AccessDenied.class);
        verify(mapper, never()).insertSupplier(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), anyInt(),
                anyInt());
    }

    @Test
    void supplierCreateKeepsAnEmptyCodeAndStoresBlankStrings() {
        when(mapper.findSupplier(any())).thenReturn("{\"id\":\"" + ID + "\",\"supplierName\":\"甲\"}");
        ObjectNode body = json.createObjectNode().put("supplierName", "甲").put("supplierCode", "");
        assertThat(service.createSupplier(USER, TENANT, body).message()).isNull();
        verify(mapper).insertSupplier(
                any(),
                any(),
                eq(""),
                eq("甲"),
                eq(""),
                eq(""),
                eq(""),
                eq(""),
                eq(""),
                eq(""),
                eq(""),
                eq(new BigDecimal("0.00")),
                eq(0),
                eq(0),
                eq(0));
    }

    @Test
    void omittedSupplierCodeIsGeneratedForTheLocalDay() {
        when(mapper.findSupplier(any())).thenReturn("{\"id\":\"" + ID + "\"}");
        service.createSupplier(USER, TENANT, json.createObjectNode().put("supplierName", "甲"));
        String today = DateTimeFormatter.BASIC_ISO_DATE.format(LocalDate.now());
        verify(mapper).insertSupplier(
                any(),
                any(),
                org.mockito.ArgumentMatchers.matches("SUP" + today + "\\d{4}"),
                eq("甲"),
                eq(""),
                eq(""),
                eq(""),
                eq(""),
                eq(""),
                eq(""),
                eq(""),
                eq(new BigDecimal("0.00")),
                eq(0),
                eq(0),
                eq(0));
    }
}
