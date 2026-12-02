package com.ainativeerp.service.sales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.ainativeerp.exception.SalesOrderFailures;
import com.ainativeerp.mapper.sales.SalesOrderMapper;
import com.ainativeerp.model.sales.entity.SalesOrderRow;
import com.ainativeerp.model.sales.vo.SalesOrderVO;
import com.ainativeerp.security.SalesPilotAllowList;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.SelectProvider;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SalesOrderServiceTest {

    private static final String TENANT_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String TENANT_B = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final UUID TENANT_A_ID = UUID.fromString(TENANT_A);
    private static final UUID TENANT_B_ID = UUID.fromString(TENANT_B);
    private static final String ORDER = "cccccccc-cccc-cccc-cccc-cccccccccccc";

    @Mock
    private SalesOrderReader reader;

    private SalesOrderService service;

    @BeforeEach
    void setUp() {
        service = new SalesOrderService(
                SalesPilotAllowList.parse("pilot.user@" + TENANT_A + ",pilot.user@tenant-a"),
                reader,
                org.mockito.Mockito.mock(com.ainativeerp.mapper.sales.SalesOrderMapper.class));
    }

    @Test
    void approvedTenantReadsAfterExactMatchAndKeepsDecimalScale() {
        SalesOrderRow line = orderLine(TENANT_A_ID, UUID.fromString(ORDER), 2);
        line.setProductId(UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd"));
        line.setQuantity(2);
        line.setUnitPrice(new BigDecimal("10.50"));
        line.setDiscount(new BigDecimal("1.00"));
        line.setLineTotal(new BigDecimal("20.00"));
        when(reader.list(TENANT_A, LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2026, 11, 18, 23, 59, 59)))
                .thenReturn(List.of(line));

        List<SalesOrderVO> orders = service.list(
                "pilot.user", TENANT_A, "2026-11-01", "2026-11-18T23:59:59");

        assertThat(orders).hasSize(1);
        assertThat(orders.get(0).status()).isEqualTo("Approved");
        assertThat(orders.get(0).totalAmount()).isEqualTo(new BigDecimal("12500.50"));
        assertThat(orders.get(0).items()).singleElement().satisfies(item -> {
            assertThat(item.productName()).isNull();
            assertThat(item.unitPrice()).isEqualTo(new BigDecimal("10.50"));
            assertThat(item.lineTotal()).isEqualTo(new BigDecimal("20.00"));
        });
    }

    @Test
    void dateBoundsKeepClockTimeAllowInvertedRangeAndRejectIllegalValues() {
        when(reader.list(TENANT_A, LocalDateTime.of(2026, 11, 18, 8, 0, 0), null)).thenReturn(List.of());
        assertThat(service.list("pilot.user", TENANT_A, "2026-11-18T08:00:00+08:00", " ")).isEmpty();

        when(reader.list(TENANT_A, LocalDateTime.of(2026, 11, 18, 0, 0, 0), LocalDateTime.of(2026, 11, 18, 0, 0, 0)))
                .thenReturn(List.of());
        assertThat(service.list("pilot.user", TENANT_A, "2026-11-18T00:00:00Z", "2026-11-18T00:00:00")).isEmpty();

        when(reader.list(TENANT_A, LocalDateTime.of(2026, 11, 18, 0, 0, 0), LocalDateTime.of(2026, 11, 1, 0, 0)))
                .thenReturn(List.of());
        assertThat(service.list("pilot.user", TENANT_A, "2026-11-18T00:00:00", "2026-11-01T00:00:00")).isEmpty();

        assertThatThrownBy(() -> service.list("pilot.user", TENANT_A, "2026/11/18", null))
                .isInstanceOf(SalesOrderFailures.BadDate.class);
        verify(reader, never()).list(TENANT_A, null, null);
    }

    @Test
    void unapprovedOrNonGuidTenantDoesNotQuery() {
        assertThatThrownBy(() -> service.list("other.user", TENANT_A, null, null))
                .isInstanceOf(SalesOrderFailures.AccessDenied.class);
        assertThatThrownBy(() -> service.fulfillment("pilot.user", TENANT_B, ORDER))
                .isInstanceOf(SalesOrderFailures.AccessDenied.class);
        assertThatThrownBy(() -> service.list("pilot.user", "tenant-a", null, null))
                .isInstanceOf(SalesOrderFailures.AccessDenied.class);
        assertThatThrownBy(() -> service.list("Pilot.User", TENANT_A, null, null))
                .isInstanceOf(SalesOrderFailures.AccessDenied.class);
        assertThatThrownBy(() -> service.list(null, TENANT_A, null, null))
                .isInstanceOf(SalesOrderFailures.AccessDenied.class);

        verifyNoInteractions(reader);
    }

    @Test
    void crossTenantOrMissingOrderFailsWithoutAnotherQueryOrOrderNumber() {
        SalesOrderRow foreign = header(TENANT_B_ID, 4);
        foreign.setOrderNumber("P2-SO-OTHER");
        when(reader.fulfillment(TENANT_A, ORDER)).thenReturn(foreign);
        assertThatThrownBy(() -> service.fulfillment("pilot.user", TENANT_A, ORDER))
                .isInstanceOf(SalesOrderFailures.Unavailable.class)
                .hasMessage("订单不存在: " + ORDER)
                .hasMessageNotContaining("P2-SO-OTHER");

        when(reader.fulfillment(TENANT_A, ORDER)).thenReturn(null);
        assertThatThrownBy(() -> service.fulfillment("pilot.user", TENANT_A, ORDER))
                .isInstanceOf(SalesOrderFailures.Unavailable.class)
                .hasMessage("订单不存在: " + ORDER)
                .hasMessageNotContaining("P2-SO-OTHER");

        assertThatThrownBy(() -> service.fulfillment("pilot.user", TENANT_A, "not-a-uuid"))
                .isInstanceOf(SalesOrderFailures.NotFound.class);

        verify(reader, org.mockito.Mockito.times(2)).fulfillment(TENANT_A, ORDER);
        verify(reader, never()).fulfillment(TENANT_B, ORDER);
        verifyNoMoreInteractions(reader);
    }

    @Test
    void linesFromAnotherTenantAreDroppedWithoutAnotherRead() {
        SalesOrderRow foreign = orderLine(TENANT_B_ID, UUID.fromString("11111111-1111-1111-1111-111111111111"), 0);
        SalesOrderRow own = orderLine(TENANT_A_ID, UUID.fromString(ORDER), 0);
        SalesOrderRow ownWithoutItem = orderLine(TENANT_A_ID, UUID.fromString("22222222-2222-2222-2222-222222222222"), 8);
        own.setProductId(UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd"));
        own.setQuantity(1);
        own.setUnitPrice(new BigDecimal("3.00"));
        own.setDiscount(new BigDecimal("0.00"));
        own.setLineTotal(new BigDecimal("3.00"));
        when(reader.list(TENANT_A, null, null)).thenReturn(List.of(foreign, own, ownWithoutItem));

        List<SalesOrderVO> orders = service.list("pilot.user", TENANT_A, null, null);

        assertThat(orders).extracting(SalesOrderVO::id).containsExactly(own.getId(), ownWithoutItem.getId());
        assertThat(orders.get(0).items()).hasSize(1);
        assertThat(orders.get(1).items()).isEmpty();
        assertThat(orders.get(1).status()).isEqualTo("Rejected");
        verify(reader).list(TENANT_A, null, null);
        verifyNoMoreInteractions(reader);
    }

    @Test
    void fulfillmentStepsFollowBusinessStageAndKeepCompletionOnDeliveredOrCompleted() {
        assertThat(stage(0).steps()).extracting(SalesOrderVO.Step::stepName).containsExactly("订单创建");
        assertThat(stage(0).isCompleted()).isFalse();
        assertThat(stage(0).fulfillmentStage()).isEqualTo("Draft");

        assertThat(stage(1).steps()).extracting(SalesOrderVO.Step::stepName).containsExactly("订单创建");
        assertThat(stage(1).fulfillmentStage()).isEqualTo("PendingApproval");
        assertThat(stage(1).isCompleted()).isFalse();

        SalesOrderVO.Fulfillment approved = stage(2);
        assertThat(approved.steps()).extracting(SalesOrderVO.Step::stepName).containsExactly("订单创建", "订单确认");
        assertThat(approved.steps().get(1).completedAt()).isEqualTo(LocalDateTime.of(2026, 11, 18, 10, 0, 0));
        assertThat(approved.steps().get(0).remark()).isEmpty();
        assertThat(approved.isCompleted()).isFalse();

        assertThat(stage(3).steps()).extracting(SalesOrderVO.Step::stepName)
                .containsExactly("订单创建", "订单确认", "生产中");
        assertThat(stage(3).steps().get(2).remark()).isEqualTo("已创建生产订单");
        assertThat(stage(3).steps().get(2).completedAt()).isNull();
        assertThat(stage(3).isCompleted()).isFalse();

        SalesOrderVO.Fulfillment shipped = stage(4);
        assertThat(shipped.fulfillmentStage()).isEqualTo("Shipped");
        assertThat(shipped.isCompleted()).isFalse();
        assertThat(shipped.steps()).extracting(SalesOrderVO.Step::stepName)
                .containsExactly("订单创建", "订单确认", "生产中", "已发货");
        assertThat(shipped.steps().get(3).remark()).isEqualTo("物流单号待更新");

        SalesOrderVO.Fulfillment delivered = stage(5);
        assertThat(delivered.isCompleted()).isTrue();
        assertThat(delivered.fulfillmentStage()).isEqualTo("Delivered");
        assertThat(delivered.steps()).extracting(SalesOrderVO.Step::stepName)
                .containsExactly("订单创建", "订单确认", "生产中", "已发货");

        SalesOrderVO.Fulfillment completed = stage(6);
        assertThat(completed.fulfillmentStage()).isEqualTo("Completed");
        assertThat(completed.isCompleted()).isTrue();
        assertThat(completed.steps()).extracting(SalesOrderVO.Step::stepName)
                .containsExactly("订单创建", "订单确认", "生产中");

        SalesOrderVO.Fulfillment cancelled = stage(7);
        assertThat(cancelled.fulfillmentStage()).isEqualTo("Cancelled");
        assertThat(cancelled.isCompleted()).isFalse();
        assertThat(cancelled.steps()).extracting(SalesOrderVO.Step::stepName).containsExactly("订单创建");

        SalesOrderVO.Fulfillment rejected = stage(8);
        assertThat(rejected.fulfillmentStage()).isEqualTo("Rejected");
        assertThat(rejected.isCompleted()).isFalse();
        assertThat(rejected.steps()).extracting(SalesOrderVO.Step::stepName).containsExactly("订单创建");
    }

    @Test
    void queriesNameTenantAndSoftDeleteAndDoNotWrite() throws Exception {
        assertReadOnly(SalesOrderMapper.class.getMethod(
                "selectLines", String.class, LocalDateTime.class, LocalDateTime.class));
        assertReadOnly(SalesOrderMapper.class.getMethod("selectFulfillment", String.class, String.class));
    }

    private static void assertReadOnly(Method method) {
        Select select = method.getAnnotation(Select.class);
        assertThat(select).isNotNull();
        String sql = String.join("\n", select.value()).toLowerCase(Locale.ROOT);
        assertThat(sql).contains("tenantid");
        assertThat(sql).contains("\"isdeleted\" = false");
        assertThat(sql).doesNotContain("\"products\"");
        if (method.getName().equals("selectLines")) {
            assertThat(sql).contains("\"productnameatorder\" as productname");
        } else {
            assertThat(sql).doesNotContain("productname");
        }
        assertThat(sql).doesNotContain("insert ");
        assertThat(sql).doesNotContain("update ");
        assertThat(sql).doesNotContain("delete ");
        assertThat(sql).doesNotContain("merge ");
        assertThat(method.getAnnotation(SelectProvider.class)).isNull();
        assertThat(method.getAnnotation(Insert.class)).isNull();
        assertThat(method.getAnnotation(Update.class)).isNull();
        assertThat(method.getAnnotation(Delete.class)).isNull();
    }

    private static SalesOrderVO.Fulfillment stage(int status) {
        SalesOrderVO.Fulfillment fulfillment = SalesOrderVO.Fulfillment.from(header(TENANT_A_ID, status), TENANT_A_ID);
        assertThat(fulfillment).isNotNull();
        return fulfillment;
    }

    private static SalesOrderRow header(UUID tenantId, int status) {
        SalesOrderRow row = new SalesOrderRow();
        row.setId(UUID.fromString(ORDER));
        row.setTenantId(tenantId);
        row.setOrderNumber("SO-1");
        row.setStatus(status);
        row.setCreatedAt(LocalDateTime.of(2026, 11, 18, 9, 30, 0));
        row.setUpdatedAt(LocalDateTime.of(2026, 11, 18, 10, 0, 0));
        return row;
    }

    private static SalesOrderRow orderLine(UUID tenantId, UUID orderId, int status) {
        SalesOrderRow row = new SalesOrderRow();
        row.setId(orderId);
        row.setTenantId(tenantId);
        row.setOrderNumber("SO-" + orderId.toString().substring(0, 4));
        row.setCustomerId(UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee"));
        row.setCustomerName("北辰工坊");
        row.setOrderDate(LocalDateTime.of(2026, 11, 18, 9, 30, 0));
        row.setStatus(status);
        row.setTotalAmount(new BigDecimal("12500.50"));
        row.setDiscountAmount(new BigDecimal("0.00"));
        row.setTaxAmount(new BigDecimal("1.25"));
        row.setNetAmount(new BigDecimal("12501.75"));
        row.setGrossMargin(new BigDecimal("100.00"));
        return row;
    }
}
