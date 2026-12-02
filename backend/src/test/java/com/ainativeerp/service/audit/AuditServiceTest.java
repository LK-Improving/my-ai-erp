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
    void queryUsesCallerTenantAndPreservesOtherFilters() {
        when(mapper.count(eq(TENANT), eq("user-1"), eq("Create"), isNull(), any(), isNull())).thenReturn(2L);
        when(mapper.query(eq(TENANT), eq("user-1"), eq("Create"), isNull(), any(), isNull(), eq(20L), eq(10)))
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
    void bodyTenantCannotOverrideCallerEvenWhenMissingOrInvalid() {
        for (ObjectNode body : new ObjectNode[] {
                json.createObjectNode(),
                json.createObjectNode().putNull("tenantId"),
                json.createObjectNode().put("tenantId", "not-a-uuid"),
                json.createObjectNode().put("tenantId", "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb") }) {
            service.query(USER, TENANT, body);
        }
        verify(mapper, org.mockito.Mockito.times(4)).count(eq(TENANT), isNull(), isNull(), isNull(), isNull(), isNull());
        verify(mapper, org.mockito.Mockito.times(4)).query(eq(TENANT), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0L), eq(20));
    }

    @Test
    void statisticsGroupsThePageByActionInFirstSeenOrder() {
        when(mapper.count(eq(TENANT), isNull(), isNull(), isNull(), isNull(), isNull())).thenReturn(3L);
        when(mapper.query(eq(TENANT), isNull(), isNull(), isNull(), isNull(), isNull(), eq(0L), eq(10000)))
                .thenReturn("[{\"action\":\"Update\"},{\"action\":\"Create\"},{\"action\":\"Update\"}]");

        var page = service.statistics(USER, TENANT, null, null);

        assertThat(page.get("data").get("totalCount").asLong()).isEqualTo(3);
        assertThat(page.get("data").get("statistics").get(0).get("action").asText()).isEqualTo("Update");
        assertThat(page.get("data").get("statistics").get(0).get("count").asInt()).isEqualTo(2);
        assertThat(page.get("data").get("statistics").get(1).get("action").asText()).isEqualTo("Create");
    }

    @Test
    void missingLogReturnsNullAndAStrangerIsDenied() {
        when(mapper.findById(ID, TENANT)).thenReturn(null);
        assertThat(service.find(USER, TENANT, ID)).isNull();
        assertThatThrownBy(() -> service.query("other", TENANT, json.createObjectNode()))
                .isInstanceOf(AuditFailures.AccessDenied.class);
        verify(mapper, org.mockito.Mockito.never()).count(any(), any(), any(), any(), any(), any());
    }

    @Test
    void detailIsScopedToCallerAndInvalidIdIsNotQueried() {
        when(mapper.findById(ID, TENANT)).thenReturn("{\"id\":\"" + ID + "\"}");
        assertThat(service.find(USER, TENANT, ID).path("data").path("id").asText()).isEqualTo(ID);
        assertThat(service.find(USER, TENANT, "not-a-uuid")).isNull();
        verify(mapper).findById(ID, TENANT);
        verify(mapper, org.mockito.Mockito.never()).findById(eq("not-a-uuid"), any());
    }

    @Test
    void missingOrInvalidCallerTenantNeverReachesMapperEvenIfAllowListed() {
        AuditService invalid = new AuditService(mapper, SalesPilotAllowList.parse(USER + "@not-a-uuid"), json);
        assertThatThrownBy(() -> service.query(USER, null, null)).isInstanceOf(AuditFailures.AccessDenied.class);
        assertThatThrownBy(() -> invalid.query(USER, "not-a-uuid", null)).isInstanceOf(AuditFailures.AccessDenied.class);
        assertThatThrownBy(() -> invalid.statistics(USER, "not-a-uuid", null, null)).isInstanceOf(AuditFailures.AccessDenied.class);
        assertThatThrownBy(() -> invalid.find(USER, "not-a-uuid", ID)).isInstanceOf(AuditFailures.AccessDenied.class);
        org.mockito.Mockito.verifyNoInteractions(mapper);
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
