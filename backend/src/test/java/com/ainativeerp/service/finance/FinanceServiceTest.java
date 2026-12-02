package com.ainativeerp.service.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.ainativeerp.exception.FinanceFailures;
import com.ainativeerp.mapper.finance.FinanceMapper;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FinanceServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String ID = "11111111-1111-1111-1111-111111111111";

    private FinanceMapper mapper;
    private FinanceService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        mapper = mock(FinanceMapper.class);
        json = new ObjectMapper();
        service = new FinanceService(
                mapper,
                SalesPilotAllowList.parse(USER + "@" + TENANT),
                json);
    }

    @Test
    void documentNumberMatchesDotNetShape() {
        assertThat(FinanceService.documentNo("INV", LocalDateTime.of(2026, 7, 9, 8, 0), 1000))
                .isEqualTo("INV202607091000");
        assertThat(FinanceService.documentNo("PAY", LocalDateTime.of(2026, 7, 9, 8, 0), 9998))
                .isEqualTo("PAY202607099998");
        assertThat(FinanceService.scale(new BigDecimal("12.5"))).isEqualByComparingTo("12.50");
    }

    @Test
    void deniedIdentityDoesNotTouchFinanceTables() {
        assertThatThrownBy(() -> service.issueInvoice("other", TENANT, ID))
                .isInstanceOf(FinanceFailures.AccessDenied.class);
        verify(mapper, never()).invoiceStatus(any());
    }

    @Test
    void issueRequiresDraftAndCancelRejectsFullyPaid() {
        when(mapper.invoiceStatus(ID)).thenReturn(0, 1, 3);
        when(mapper.updateInvoiceStatus(eq(ID), eq(0), eq(1), any())).thenReturn(1);
        when(mapper.findInvoice(ID)).thenReturn("{\"id\":\"" + ID + "\",\"status\":1}");
        when(mapper.findPayments(ID)).thenReturn("[]");

        assertThat(service.issueInvoice(USER, TENANT, ID).message()).isEqualTo("发票已开具");

        assertThatThrownBy(() -> service.issueInvoice(USER, TENANT, ID))
                .isInstanceOf(FinanceFailures.Conflict.class)
                .hasMessage("只有草稿状态的发票才能开具");

        assertThatThrownBy(() -> service.cancelInvoice(USER, TENANT, ID))
                .isInstanceOf(FinanceFailures.Conflict.class)
                .hasMessage("已全额付款的发票不能取消");
        verify(mapper, never()).updateInvoiceStatus(eq(ID), eq(3), eq(5), any());
    }

    @Test
    void paymentRequiresAnInvoice() {
        when(mapper.invoiceStatus(ID)).thenReturn(null);
        ObjectNode body = json.createObjectNode().put("invoiceId", ID).put("amount", "10.00");

        assertThatThrownBy(() -> service.createPayment(USER, TENANT, body))
                .isInstanceOf(FinanceFailures.NotFound.class)
                .hasMessage("发票不存在：" + ID);
        verify(mapper, never()).insertPayment(any(), any(), any(), any(), anyInt(), any(), any(), any(), any(), anyInt());
    }

    @Test
    void expenseAndReceivableFollowStatusGates() {
        when(mapper.expenseStatus(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.submitExpense(USER, TENANT, ID))
                .isInstanceOf(FinanceFailures.Conflict.class)
                .hasMessage("只有草稿状态的费用单才能提交审批");

        when(mapper.expenseStatus(ID)).thenReturn(2);
        when(mapper.updateExpenseStatus(eq(ID), eq(2), eq(4), any())).thenReturn(1);
        when(mapper.findExpense(ID)).thenReturn("{\"id\":\"" + ID + "\",\"status\":4}");
        when(mapper.findAttachments(ID)).thenReturn("[]");
        assertThat(service.markExpensePaid(USER, TENANT, ID).message()).isEqualTo("已标记付款");

        when(mapper.receivableStatus(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.receive(USER, TENANT, ID, new BigDecimal("1.00")))
                .isInstanceOf(FinanceFailures.Conflict.class)
                .hasMessage("已全额收款的应收账款不能再次收款");
        verify(mapper, never()).applyReceivablePayment(any(), any(), any());

        when(mapper.payableStatus(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.pay(USER, TENANT, ID, new BigDecimal("1.00")))
                .isInstanceOf(FinanceFailures.Conflict.class)
                .hasMessage("已全额付款的应付账款不能再次付款");
        verify(mapper, never()).applyPayablePayment(any(), any(), any());
    }
}
