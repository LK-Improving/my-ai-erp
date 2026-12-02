package com.ainativeerp.service.masterdata;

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

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import com.ainativeerp.controller.masterdata.MasterDataPaths;
import com.ainativeerp.mapper.masterdata.ProductMapper;
import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.model.masterdata.vo.ProductView;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProductCommandServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";

    private ProductMapper products;
    private ProductCommandService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        products = mock(ProductMapper.class);
        json = new ObjectMapper();
        Clock clock = Clock.fixed(Instant.parse("2026-07-09T00:00:00Z"), ZoneOffset.UTC);
        service = new ProductCommandService(
                products, SalesPilotAllowList.parse(USER + "@" + TENANT), clock, ZoneId.of("Asia/Shanghai"));
    }

    @Test
    void productCreateIsExactAndDoesNotStealTheListGet() {
        assertThat(MasterDataPaths.isProductCreate("POST", "/api/Product")).isTrue();
        assertThat(MasterDataPaths.isProductCreate("POST", "/api/Product/extra")).isFalse();
        assertThat(MasterDataPaths.isProductCreate("GET", "/api/Product")).isFalse();
        assertThat(MasterDataPaths.isRead("POST", "/api/Product")).isFalse();
        assertThat(MasterDataPaths.isRead("GET", "/api/Product")).isTrue();
    }

    @Test
    void deniedCallerDoesNotInsert() {
        assertThatThrownBy(() -> service.create("other", TENANT, json.createObjectNode()))
                .isInstanceOf(MasterDataFailures.Forbidden.class);
        verify(products, never()).countByCode(any(), any());
        verify(products, never()).insertProduct(
                any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt(), any(), any(), any(), anyInt(), any(),
                any(), any(), any(), any());
    }

    @Test
    void emptyBodyUsesEntityDefaultsAndNilTenant() {
        MasterDataResponse<ProductView> response = service.create(USER, TENANT, json.createObjectNode());
        assertThat(response.message()).isEqualTo("产品已创建");
        assertThat(response.data().productCode()).isEqualTo("P20260709080000");
        assertThat(response.data().productName()).isEqualTo("");
        assertThat(response.data().unit()).isEqualTo("个");
        assertThat(response.data().isActive()).isTrue();
        assertThat(response.data().standardPrice()).isEqualByComparingTo("0.00");
        verify(products).insertProduct(
                any(),
                isNull(),
                isNull(),
                eq(new BigDecimal("0.00")),
                eq(LocalDateTime.of(2026, 7, 9, 0, 0)),
                isNull(),
                eq(true),
                eq(0),
                eq(new BigDecimal("0.00")),
                eq("P20260709080000"),
                eq(""),
                eq(0),
                isNull(),
                eq(new BigDecimal("0.00")),
                eq(ProductCommandService.NIL_TENANT),
                eq("个"),
                eq(new BigDecimal("0.00")));
    }

    @Test
    void duplicateCodeDoesNotInsert() {
        when(products.countByCode(ProductCommandService.NIL_TENANT, "P-1")).thenReturn(1L);
        ObjectNode body = json.createObjectNode().put("productCode", "P-1").put("productName", "螺栓");
        assertThatThrownBy(() -> service.create(USER, TENANT, body))
                .isInstanceOf(MasterDataFailures.BadRequest.class)
                .hasMessage("产品编码已存在");
        verify(products, never()).insertProduct(
                any(), any(), any(), any(), any(), any(), anyBoolean(), anyInt(), any(), any(), any(), anyInt(), any(),
                any(), any(), any(), any());
    }
}
