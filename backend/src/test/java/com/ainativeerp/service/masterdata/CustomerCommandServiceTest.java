package com.ainativeerp.service.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import com.ainativeerp.controller.masterdata.MasterDataPaths;
import com.ainativeerp.mapper.masterdata.CustomerMapper;
import com.ainativeerp.model.masterdata.vo.CustomerView;
import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CustomerCommandServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";

    private CustomerMapper customers;
    private CustomerCommandService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        customers = mock(CustomerMapper.class);
        json = new ObjectMapper();
        Clock clock = Clock.fixed(Instant.parse("2026-07-09T00:00:00Z"), ZoneOffset.UTC);
        service = new CustomerCommandService(
                customers, SalesPilotAllowList.parse(USER + "@" + TENANT), clock, ZoneId.of("Asia/Shanghai"));
    }

    @Test
    void customerCreateIsExactAndDoesNotOpenTheListGet() {
        assertThat(MasterDataPaths.isCustomerCreate("POST", "/api/Customer")).isTrue();
        assertThat(MasterDataPaths.isCustomerCreate("POST", "/api/Customer/extra")).isFalse();
        assertThat(MasterDataPaths.isCustomerCreate("GET", "/api/Customer")).isFalse();
        assertThat(MasterDataPaths.isRead("POST", "/api/Customer")).isFalse();
        assertThat(MasterDataPaths.isRead("POST", "/api/Product")).isFalse();
    }

    @Test
    void deniedCallerDoesNotInsert() {
        ObjectNode body = json.createObjectNode().put("customerName", "甲");
        assertThatThrownBy(() -> service.create("other", TENANT, body))
                .isInstanceOf(MasterDataFailures.Forbidden.class);
        verify(customers, never()).insertCustomer(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void emptyBodyUsesTheEntityDefaultsAndNilTenant() {
        MasterDataResponse<CustomerView> response = service.create(USER, TENANT, json.createObjectNode());
        assertThat(response.success()).isTrue();
        assertThat(response.message()).isEqualTo("客户已创建");
        assertThat(response.data().customerCode()).isEqualTo("C20260709080000");
        assertThat(response.data().customerName()).isEqualTo("");
        assertThat(response.data().level()).isEqualTo("Standard");
        assertThat(response.data().status()).isEqualTo("Active");
        verify(customers).insertCustomer(
                any(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq(LocalDateTime.of(2026, 7, 9, 0, 0)),
                eq(new BigDecimal("0.00")),
                eq("C20260709080000"),
                eq(""),
                isNull(),
                isNull(),
                eq(CustomerCommandService.NIL_TENANT));
    }
}
