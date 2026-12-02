package com.ainativeerp.service.sales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.ainativeerp.exception.SalesSnapshotFailures;
import com.ainativeerp.mapper.sales.SalesSnapshotMapper;
import com.ainativeerp.model.sales.entity.SalesSnapshot;
import com.ainativeerp.model.sales.vo.SalesSnapshotVO;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;

@ExtendWith(MockitoExtension.class)
class SalesSnapshotServiceTest {

    private static final String ALLOWED = "pilot.user@tenant-a, other.user@tenant-b";

    @Mock
    private SalesSnapshotReader reader;

    private SalesSnapshotService service;

    @BeforeEach
    void setUp() {
        service = new SalesSnapshotService(SalesPilotAllowList.parse(ALLOWED), reader);
    }

    @Test
    void approvedIdentityReadsAfterExactMatch() {
        SalesSnapshot row = sample();
        when(reader.read()).thenReturn(row);

        assertThat(service.readLatest("pilot.user", "tenant-a")).isSameAs(row);
        assertThat(service.readLatest("other.user", "tenant-b")).isSameAs(row);
    }

    @Test
    void unapprovedOrIncompleteIdentityDoesNotRead() {
        assertThatThrownBy(() -> service.readLatest("pilot.user", "tenant-b"))
                .isInstanceOf(SalesSnapshotFailures.AccessDenied.class);
        assertThatThrownBy(() -> service.readLatest("Pilot.User", "tenant-a"))
                .isInstanceOf(SalesSnapshotFailures.AccessDenied.class);
        assertThatThrownBy(() -> service.readLatest(null, "tenant-a"))
                .isInstanceOf(SalesSnapshotFailures.AccessDenied.class);
        assertThatThrownBy(() -> service.readLatest("pilot.user", " "))
                .isInstanceOf(SalesSnapshotFailures.AccessDenied.class);
        assertThatThrownBy(() -> service.readLatest("Admin", "tenant-a"))
                .isInstanceOf(SalesSnapshotFailures.AccessDenied.class);

        verify(reader, never()).read();
    }

    @Test
    void allowListRejectsBlankWildcardAndMalformedEntries() {
        assertThatThrownBy(() -> SalesPilotAllowList.parse(" "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("one or more");
        assertThatThrownBy(() -> SalesPilotAllowList.parse("*@tenant-a"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("wildcard");
        assertThatThrownBy(() -> SalesPilotAllowList.parse("pilot.user@tenant-a,only-user"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("username@TenantId");
    }

    @Test
    void subjectUsesOnlyNamespacedName() {
        Jwt namespaced = jwt(PilotSubject.NAMESPACED_NAME, "pilot.user", "tenant-a");
        assertThat(PilotSubject.from(namespaced)).isEqualTo(new PilotSubject("pilot.user", "tenant-a"));

        Jwt mapped = jwt("unique_name", "pilot.user", "tenant-a");
        assertThat(PilotSubject.from(mapped).username()).isNull();
        assertThat(PilotSubject.from(mapped).tenantId()).isEqualTo("tenant-a");

        Jwt roleOnly = Jwt.withTokenValue("synthetic")
                .header("alg", "HS256")
                .claim("name", "pilot.user")
                .claim("role", "Admin")
                .claim("TenantId", "tenant-a")
                .build();
        assertThat(PilotSubject.from(roleOnly).username()).isNull();

        Jwt longNameWins = Jwt.withTokenValue("synthetic")
                .header("alg", "HS256")
                .claim(PilotSubject.NAMESPACED_NAME, "pilot.user")
                .claim("unique_name", "other.user")
                .claim("TenantId", "tenant-a")
                .build();
        assertThat(PilotSubject.from(longNameWins)).isEqualTo(new PilotSubject("pilot.user", "tenant-a"));
    }

    @Test
    void readerReturnsRowAndTranslatesEmptyResult() {
        SalesSnapshotMapper mapper = mock(SalesSnapshotMapper.class);
        SalesSnapshot row = sample();
        when(mapper.selectLatest()).thenReturn(row, (SalesSnapshot) null);
        SalesSnapshotReader direct = new SalesSnapshotReader(mapper);

        assertThat(direct.read()).isSameAs(row);
        assertThatThrownBy(direct::read).isInstanceOf(SalesSnapshotFailures.NotFound.class);
    }

    @Test
    void latestSqlIsOneExplicitRead() throws Exception {
        String sql = String.join(" ", SalesSnapshotMapper.class.getMethod("selectLatest").getAnnotation(Select.class).value())
                .replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);
        assertThat(sql).startsWith("select ");
        assertThat(sql).contains("from \"salesdashboards\" order by \"statdate\" desc limit 1");
        assertThat(sql).doesNotContain(" top ");
        assertThat(sql).doesNotContain(" insert ", " update ", " delete ", " merge ", " drop ", " alter ", " create ");
        for (String column : List.of(
                "id", "statdate", "totalorders", "totalorderamount", "shippedorders", "completedorders",
                "totalcustomers", "newcustomers", "topproducts", "salestrend", "growthrate",
                "createdat", "createdby", "updatedat", "updatedby", "isdeleted")) {
            assertThat(sql).contains(column);
        }
    }

    @Test
    void responseKeepsSecondsNullsAndDecimalScale() throws Exception {
        SalesSnapshot row = sample();
        row.setStatDate(LocalDateTime.of(2026, 6, 3, 0, 0, 1, 250_000_000));
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new com.fasterxml.jackson.databind.module.SimpleModule()
                .addSerializer(SalesSnapshotVO.class, new SalesSnapshotVO.Serializer()));
        String raw = mapper.writeValueAsString(SalesSnapshotVO.from(row));
        JsonNode json = mapper.readTree(raw);
        assertThat(raw).contains("\"growthRate\":\"-2.50\"").contains("\"totalOrderAmount\":\"12500.25\"");

        assertThat(json.size()).isEqualTo(16);
        assertThat(json.get("statDate").asText()).isEqualTo("2026-06-03T00:00:01.25");
        assertThat(json.get("createdAt").asText()).isEqualTo("2026-06-03T06:00:00");
        assertThat(json.get("updatedAt").isNull()).isTrue();
        assertThat(json.get("createdBy").isNull()).isTrue();
        assertThat(json.get("updatedBy").isNull()).isTrue();
        assertThat(json.get("isDeleted").isBoolean()).isTrue();
        assertThat(json.get("isDeleted").asBoolean()).isFalse();
        assertThat(json.get("totalOrders").isIntegralNumber()).isTrue();
        assertThat(json.get("totalOrders").asInt()).isEqualTo(42);
        assertThat(json.get("topProducts").isTextual()).isTrue();
        assertThat(json.get("topProducts").asText()).isEqualTo("[]");
        assertThat(json.get("salesTrend").isTextual()).isTrue();
        assertThat(json.get("salesTrend").asText()).isEqualTo("[{\"month\":\"2026-06\"}]");
        assertThat(json.get("totalOrderAmount").isTextual()).isTrue();
        assertThat(json.get("totalOrderAmount").asText()).isEqualTo("12500.25");
        assertThat(json.get("growthRate").isTextual()).isTrue();
        assertThat(json.get("growthRate").asText()).isEqualTo("-2.50");
    }

    @Test
    void hugeAmountStaysPlainDecimalString() throws Exception {
        SalesSnapshot row = sample();
        row.setTotalOrderAmount(new BigDecimal("9999999999999999.99"));
        row.setGrowthRate(null);
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new com.fasterxml.jackson.databind.module.SimpleModule()
                .addSerializer(SalesSnapshotVO.class, new SalesSnapshotVO.Serializer()));
        String raw = mapper.writeValueAsString(SalesSnapshotVO.from(row));
        JsonNode json = mapper.readTree(raw);

        assertThat(json.get("totalOrderAmount").isTextual()).isTrue();
        assertThat(json.get("totalOrderAmount").asText()).isEqualTo("9999999999999999.99");
        assertThat(json.get("growthRate").isNull()).isTrue();
        assertThat(json.get("totalOrders").isIntegralNumber()).isTrue();
        assertThat(raw).contains("\"totalOrderAmount\":\"9999999999999999.99\"");
        assertThat(raw).contains("\"growthRate\":null");
        assertThat(raw).doesNotContain("\"totalOrderAmount\":9999999999999999.99");
        assertThat(json.get("totalOrderAmount").asText()).doesNotContain("E").doesNotContain("e");
        assertThat(new BigDecimal(json.get("totalOrderAmount").asText())).isEqualTo(new BigDecimal("9999999999999999.99"));
    }

    private static Jwt jwt(String usernameClaim, String username, String tenantId) {
        return Jwt.withTokenValue("synthetic")
                .header("alg", "HS256")
                .issuedAt(Instant.parse("2026-06-03T00:00:00Z"))
                .expiresAt(Instant.parse("2026-06-04T00:00:00Z"))
                .claim(usernameClaim, username)
                .claim("TenantId", tenantId)
                .claim("role", "Admin")
                .build();
    }

    private static SalesSnapshot sample() {
        SalesSnapshot row = new SalesSnapshot();
        row.setId(UUID.fromString("a2b88ec1-3333-4444-8888-aaaaaaaaaaaa"));
        row.setStatDate(LocalDateTime.of(2026, 6, 3, 0, 0, 0));
        row.setTotalOrders(42);
        row.setTotalOrderAmount(new BigDecimal("12500.25"));
        row.setShippedOrders(20);
        row.setCompletedOrders(10);
        row.setTotalCustomers(25);
        row.setNewCustomers(2);
        row.setTopProducts("[]");
        row.setSalesTrend("[{\"month\":\"2026-06\"}]");
        row.setGrowthRate(new BigDecimal("-2.50"));
        row.setCreatedAt(LocalDateTime.of(2026, 6, 3, 6, 0, 0));
        row.setIsDeleted(false);
        return row;
    }
}
