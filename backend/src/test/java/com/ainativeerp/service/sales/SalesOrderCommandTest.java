package com.ainativeerp.service.sales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.exception.SalesOrderFailures;
import com.ainativeerp.mapper.sales.SalesOrderMapper;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SalesOrderCommandTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String CUSTOMER = "22222222-2222-2222-2222-222222222222";
    private static final String PRODUCT = "33333333-3333-3333-3333-333333333333";
    private static final String ORDER = "11111111-1111-1111-1111-111111111111";

    private SalesOrderMapper mapper;
    private SalesOrderService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        mapper = mock(SalesOrderMapper.class);
        json = new ObjectMapper();
        service = new SalesOrderService(SalesPilotAllowList.parse(USER + "@" + TENANT), mock(SalesOrderReader.class), mapper);
    }

    @Test
    void orderNumberAndTaxFollowDotNet() {
        assertThat(SalesOrderService.orderNumber(
                LocalDateTime.of(2026, 7, 9, 8, 0),
                UUID.fromString("aabbccdd-eeff-0011-2233-445566778899")))
                .isEqualTo("SO-20260709-AABBCC");
        assertThat(SalesOrderService.tax(new BigDecimal("0.50"), BigDecimal.ZERO)).isEqualByComparingTo("0.06");
    }

    @Test
    void createRejectsAMissingCustomerAndDoesNotInsert() {
        ObjectNode body = json.createObjectNode();
        body.putArray("items").addObject().put("productId", PRODUCT).put("quantity", 1);
        assertThatThrownBy(() -> service.create(USER, TENANT, body))
                .isInstanceOf(SalesOrderFailures.BadRequest.class)
                .hasMessage("CustomerId is required");
        verify(mapper, never()).insertOrder(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                anyInt(), any(), any(), any());
    }

    @Test
    void createUsesStandardPriceWhenUnitPriceIsMissingAndStampsTheCallerTenant() {
        when(mapper.findCustomerName(CUSTOMER)).thenReturn("华北客户");
        when(mapper.findProducts(List.of(PRODUCT))).thenReturn(
                "[{\"id\":\"" + PRODUCT + "\",\"name\":\"螺栓\",\"code\":\"P1\",\"unit\":\"个\","
                        + "\"standardPrice\":10.00,\"costPrice\":4.00}]");
        ObjectNode body = json.createObjectNode();
        body.put("customerId", CUSTOMER);
        body.put("submitForApproval", true);
        body.putArray("items").addObject().put("productId", PRODUCT).put("quantity", 2).put("discount", "1.00");

        SalesOrderService.CreatedOrder created = service.create(USER, TENANT, body);

        assertThat(created.message()).isEqualTo("销售订单已创建");
        assertThat(created.data().status()).isEqualTo("PendingApproval");
        assertThat(created.data().customerName()).isEqualTo("华北客户");
        assertThat(created.data().totalAmount()).isEqualByComparingTo("20.00");
        assertThat(created.data().taxAmount()).isEqualByComparingTo("2.47");
        assertThat(created.data().items().get(0).productName()).isEqualTo("螺栓");
        verify(mapper).insertOrder(
                any(), any(), eq(USER), eq(CUSTOMER), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), eq(1), any(), eq(TENANT), any());
        verify(mapper).insertItem(
                any(), eq(new BigDecimal("4.00")), any(), eq(USER), eq(new BigDecimal("1.00")), any(), any(), any(),
                eq(PRODUCT), eq(2), any(), eq(TENANT), eq(new BigDecimal("10.00")), eq("螺栓"), eq("P1"), eq("个"));
    }

    @Test
    void missingProductAndBlockedQuantityDoNotInsert() {
        when(mapper.findCustomerName(CUSTOMER)).thenReturn("华北客户");
        when(mapper.findProducts(List.of(PRODUCT))).thenReturn("[]");
        ObjectNode missing = json.createObjectNode();
        missing.put("customerId", CUSTOMER);
        missing.putArray("items").addObject().put("productId", PRODUCT).put("quantity", 1);
        assertThatThrownBy(() -> service.create(USER, TENANT, missing))
                .isInstanceOf(SalesOrderFailures.Conflict.class)
                .hasMessage("Product not found: " + PRODUCT);

        when(mapper.findProducts(List.of(PRODUCT))).thenReturn(
                "[{\"id\":\"" + PRODUCT + "\",\"name\":\"螺栓\",\"standardPrice\":1,\"costPrice\":1}]");
        ObjectNode zero = json.createObjectNode();
        zero.put("customerId", CUSTOMER);
        zero.putArray("items").addObject().put("productId", PRODUCT).put("quantity", 0);
        assertThatThrownBy(() -> service.create(USER, TENANT, zero))
                .isInstanceOf(SalesOrderFailures.BadRequest.class)
                .hasMessage("Item quantity must be greater than zero");
        verify(mapper, never()).insertOrder(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                anyInt(), any(), any(), any());
    }

    @Test
    void workflowUpdatesOnlyTheCallerTenant() {
        when(mapper.findOrderNumber(TENANT, ORDER)).thenReturn("SO-1");
        when(mapper.updateStatus(eq(TENANT), eq(ORDER), eq(1), any())).thenReturn(1);
        var submitted = service.workflow(USER, TENANT, ORDER, "submit");
        assertThat(submitted.get("message").asText()).isEqualTo("销售订单已提交");
        assertThat(submitted.get("data").get("status").asInt()).isEqualTo(1);
        assertThat(submitted.get("data").get("message").asText()).isEqualTo("订单SO-1已submit");

        when(mapper.findOrderNumber(TENANT, ORDER)).thenReturn(null);
        assertThatThrownBy(() -> service.workflow(USER, TENANT, ORDER, "approve"))
                .isInstanceOf(SalesOrderFailures.Unavailable.class)
                .hasMessage("订单不存在: " + ORDER);
        assertThatThrownBy(() -> service.workflow(USER, "not-a-uuid", ORDER, "reject"))
                .isInstanceOf(SalesOrderFailures.AccessDenied.class);
        verify(mapper, never()).updateStatus(eq("not-a-uuid"), any(), anyInt(), any());
    }
}
