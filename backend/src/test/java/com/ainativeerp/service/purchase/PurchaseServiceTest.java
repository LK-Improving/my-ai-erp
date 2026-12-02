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
import com.ainativeerp.mapper.inventory.InventoryMapper;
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
    void createCalculatesMultipleLinesAndRoundsTaxPerLine() {
        ObjectNode body = order();
        item(body, "2", "10.00", "0.13");
        item(body, "1", "5.00", "0.06");
        item(body, "1", "0.05", "0.10");
        createAndVerify(body, "25.05", "2.91", "0.00", "27.96");
    }

    @Test
    void discountUsesProportionalSharesAndDeterministicRemainderForMixedRates() {
        ObjectNode body = order().put("discountAmount", "0.01");
        item(body, "1", "0.01", "1");
        item(body, "1", "0.01", "0");
        item(body, "1", "0.01", "0");
        createAndVerify(body, "0.03", "0.00", "0.01", "0.02");
    }

    @Test
    void discountIsAllocatedByAmountBeforeCalculatingTax() {
        ObjectNode body = order().put("discountAmount", "30.00");
        item(body, "1", "100", "0.13");
        item(body, "1", "200", "0.06");
        createAndVerify(body, "300.00", "22.50", "30.00", "292.50");
    }

    @Test
    void noTaxAndZeroValueLinesAreSupported() {
        ObjectNode body = order().put("discountAmount", "1");
        item(body, "1", "10", "0");
        item(body, "0", "100", "0.13");
        createAndVerify(body, "10.00", "0.00", "1.00", "9.00");
    }

    @Test
    void explicitZeroTotalAndTaxOverrideComputedValues() {
        ObjectNode body = order().put("totalAmount", 0).put("taxAmount", 0);
        item(body, "1", "100", "0.13");
        createAndVerify(body, "0.00", "0.00", "0.00", "0.00");
    }

    @Test
    void explicitTotalAndTaxAreIndependentlyPreserved() {
        ObjectNode body = order().put("totalAmount", "120");
        item(body, "1", "100", "0.13");
        createAndVerify(body, "120.00", "13.00", "0.00", "133.00");
    }

    @Test
    void explicitTaxWithoutTotalIsPreserved() {
        ObjectNode body = order().put("taxAmount", "0");
        item(body, "1", "100", "0.13");
        createAndVerify(body, "100.00", "0.00", "0.00", "100.00");
    }

    @Test
    void invalidAmountsAreRejectedBeforeAnyInsert() {
        for (String field : new String[] {"quantity", "unitPrice", "taxRate"}) {
            ObjectNode body = order();
            ObjectNode line = item(body, "1", "10", "0.13");
            line.put(field, "-0.001");
            assertThatThrownBy(() -> service.createPurchaseOrder(USER, TENANT, body))
                    .isInstanceOf(PurchaseFailures.BadRequest.class);
            line.put(field, "invalid");
            assertThatThrownBy(() -> service.createPurchaseOrder(USER, TENANT, body))
                    .isInstanceOf(PurchaseFailures.BadRequest.class);
        }
        for (String field : new String[] {"totalAmount", "taxAmount", "discountAmount"}) {
            ObjectNode body = order().put(field, "-0.001");
            item(body, "1", "10", "0.13");
            assertThatThrownBy(() -> service.createPurchaseOrder(USER, TENANT, body))
                    .isInstanceOf(PurchaseFailures.BadRequest.class);
            body.put(field, "invalid");
            assertThatThrownBy(() -> service.createPurchaseOrder(USER, TENANT, body))
                    .isInstanceOf(PurchaseFailures.BadRequest.class);
        }
        ObjectNode excessive = order().put("discountAmount", "10.01");
        item(excessive, "1", "10", "0.13");
        assertThatThrownBy(() -> service.createPurchaseOrder(USER, TENANT, excessive))
                .isInstanceOf(PurchaseFailures.BadRequest.class);
        excessive.put("discountAmount", "2").put("totalAmount", "1");
        assertThatThrownBy(() -> service.createPurchaseOrder(USER, TENANT, excessive))
                .isInstanceOf(PurchaseFailures.BadRequest.class);
        verify(mapper, never()).insertPurchaseOrder(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    private ObjectNode order() {
        return json.createObjectNode().put("supplierId", ID);
    }

    private ObjectNode item(ObjectNode body, String quantity, String price, String rate) {
        return body.withArray("items").addObject().put("productId", ID)
                .put("quantity", quantity).put("unitPrice", price).put("taxRate", rate);
    }

    private void createAndVerify(ObjectNode body, String total, String tax, String discount, String finalAmount) {
        when(mapper.findPurchaseOrder(any())).thenReturn("{\"id\":\"" + ID + "\"}");
        service.createPurchaseOrder(USER, TENANT, body);
        verify(mapper).insertPurchaseOrder(
                any(), any(), eq("CNY"), eq(new BigDecimal(discount)), isNull(), eq(new BigDecimal(finalAmount)),
                any(), any(), isNull(), eq(""), eq(ID), eq(new BigDecimal(tax)), eq(new BigDecimal(total)));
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
    void completingReceiptPostsQualifiedStockAndReceivedQuantity() {
        InventoryMapper inventory = mock(InventoryMapper.class);
        PurchaseService posting = new PurchaseService(
                mapper, inventory, SalesPilotAllowList.parse(USER + "@" + TENANT), json);
        when(mapper.purchaseReceiptStatus(ID)).thenReturn(0);
        when(mapper.completePurchaseReceipt(eq(ID), any())).thenReturn(1);
        when(mapper.receiptPostingLines(ID)).thenReturn("""
                [{"orderItemId":"%s","productId":"%s","quantity":2,"qualifiedQuantity":2,"warehouseCode":"WH001","receiptNo":"RC1","operator":"buyer"}]
                """.formatted(ID, ID));
        when(mapper.warehouseId("WH001")).thenReturn(ID);
        when(mapper.addReceivedQuantity(eq(ID), any(), any())).thenReturn(1);
        when(inventory.findBalance(ID, ID)).thenReturn(null);
        when(mapper.purchaseReceiptOrderId(ID)).thenReturn(ID);
        when(mapper.findPurchaseReceipt(ID)).thenReturn("{\"id\":\"" + ID + "\"}");
        when(mapper.findPurchaseReceiptItems(ID)).thenReturn("[]");

        posting.completePurchaseReceipt(USER, TENANT, ID);

        verify(mapper).addReceivedQuantity(eq(ID), eq(new BigDecimal("2")), any());
        verify(inventory).insertBalance(any(), any(), any(), eq(ID), eq(2), eq(ID));
        verify(inventory).insertTransaction(
                any(), any(), eq("buyer"), eq(ID), eq(new BigDecimal("2")), eq("RC1"),
                eq("PurchaseReceipt"), eq("采购入库"), any(), any(), eq(0), eq(BigDecimal.ZERO), eq(ID));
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
