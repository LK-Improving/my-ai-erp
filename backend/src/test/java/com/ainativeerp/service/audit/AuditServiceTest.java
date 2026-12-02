package com.ainativeerp.service.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;

import com.ainativeerp.exception.AuditFailures;
import com.ainativeerp.mapper.audit.AuditMapper;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AuditServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String ID = "11111111-1111-1111-1111-111111111111";

    private AuditMapper mapper;
    private AuditService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        mapper = mock(AuditMapper.class);
        json = new ObjectMapper();
        service = new AuditService(mapper, SalesPilotAllowList.parse(USER + "@" + TENANT), json);
    }

    @Test
    void queryUsesTheBodyFiltersAndDoesNotImplyTheCallerTenant() {
        when(mapper.count(eq(TENANT), eq("user-1"), eq("Create"), isNull(), any(), any())).thenReturn(2L);
        when(mapper.query(eq(TENANT), eq("user-1"), eq("Create"), isNull(), any(), any(), eq(20L), eq(10)))
                .thenReturn("[{\"action\":\"Create\",\"isDeleted\":false}]");
        ObjectNode body = json.createObjectNode();
        body.put("tenantId", TENANT);
        body.put("userId", "user-1");
        body.put("action", "Create");
        body.put("pageIndex", 2);
        body.put("pageSize", 10);
        body.put("startDate", "2026-07-01");

        var page = service.query(USER, TENANT, body);

        assertThat(page.get("success").asBoolean()).isTrue();
        assertThat(page.get("data").get("totalCount").asLong()).isEqualTo(2);
        assertThat(page.get("data").get("pageIndex").asInt()).isEqualTo(2);
        assertThat(page.get("data").get("items")).hasSize(1);
        verify(mapper).query(eq(TENANT), eq("user-1"), eq("Create"), isNull(),
                eq(LocalDateTime.of(2026, 7, 1, 0, 0)), isNull(), eq(20L), eq(10));
    }

    @Test
    void anUnparseableTenantFilterIsIgnored() {
        when(mapper.count(isNull(), isNull(), isNull(), isNull(), isNull(), isNull())).thenReturn(0L);
        when(mapper.query(isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0L), eq(20)))
                .thenReturn("[]");
        ObjectNode body = json.createObjectNode().put("tenantId", "not-a-uuid");

        service.query(USER, TENANT, body);

        verify(mapper).count(isNull(), isNull(), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    void statisticsGroupsThePageByActionInFirstSeenOrder() {
        when(mapper.count(isNull(), isNull(), isNull(), isNull(), isNull(), isNull())).thenReturn(3L);
        when(mapper.query(isNull(), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0L), eq(10000)))
                .thenReturn("[{\"action\":\"Update\"},{\"action\":\"Create\"},{\"action\":\"Update\"}]");

        var page = service.statistics(USER, TENANT, null, null);

        assertThat(page.get("data").get("totalCount").asLong()).isEqualTo(3);
        assertThat(page.get("data").get("statistics").get(0).get("action").asText()).isEqualTo("Update");
        assertThat(page.get("data").get("statistics").get(0).get("count").asInt()).isEqualTo(2);
        assertThat(page.get("data").get("statistics").get(1).get("action").asText()).isEqualTo("Create");
    }

    @Test
    void missingLogReturnsNullAndAStrangerIsDenied() {
        when(mapper.findById(ID)).thenReturn(null);
        assertThat(service.find(USER, TENANT, ID)).isNull();
        assertThatThrownBy(() -> service.query("other", TENANT, json.createObjectNode()))
                .isInstanceOf(AuditFailures.AccessDenied.class);
        verify(mapper, org.mockito.Mockito.never()).count(any(), any(), any(), any(), any(), any());
    }

    @Test
    void negativePageIsRejected() {
        ObjectNode body = json.createObjectNode().put("pageIndex", -1);
        assertThatThrownBy(() -> service.query(USER, TENANT, body))
                .isInstanceOf(AuditFailures.BadRequest.class)
                .hasMessage("分页不能小于 0");
        verify(mapper, org.mockito.Mockito.never()).query(
                any(), any(), any(), any(), any(), any(), anyLong(), anyInt());
    }
}
