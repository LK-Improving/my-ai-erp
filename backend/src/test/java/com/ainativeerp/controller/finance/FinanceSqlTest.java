package com.ainativeerp.controller.finance;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import com.ainativeerp.mapper.finance.FinanceMapper;
import com.ainativeerp.security.FinanceSecurityConfiguration;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class FinanceSqlTest {

    private static final String ID = "11111111-1111-1111-1111-111111111111";

    @Test
    void commandsStayOffTheExistingListGets() {
        assertThat(FinancePaths.matches("GET", "/api/Invoice")).isFalse();
        assertThat(FinancePaths.matches("GET", "/api/Payment")).isFalse();
        assertThat(FinancePaths.matches("GET", "/api/Expense")).isFalse();
        assertThat(FinancePaths.matches("POST", "/api/Invoice")).isTrue();
        assertThat(FinancePaths.matches("GET", "/api/Invoice/" + ID)).isTrue();
        assertThat(FinancePaths.matches("POST", "/api/Invoice/" + ID + "/issue")).isTrue();
        assertThat(FinancePaths.matches("POST", "/api/Invoice/" + ID + "/cancel")).isTrue();
        assertThat(FinancePaths.matches("POST", "/api/Payment")).isTrue();
        assertThat(FinancePaths.matches("GET", "/api/Payment/" + ID)).isTrue();
        assertThat(FinancePaths.matches("POST", "/api/Expense")).isTrue();
        assertThat(FinancePaths.matches("POST", "/api/Expense/" + ID + "/submit")).isTrue();
        assertThat(FinancePaths.matches("POST", "/api/Expense/" + ID + "/approve")).isTrue();
        assertThat(FinancePaths.matches("POST", "/api/Expense/" + ID + "/reject")).isTrue();
        assertThat(FinancePaths.matches("POST", "/api/Expense/" + ID + "/mark-paid")).isTrue();
        assertThat(FinancePaths.matches("GET", "/api/AccountReceivable")).isTrue();
        assertThat(FinancePaths.matches("POST", "/api/AccountReceivable/" + ID + "/payment")).isTrue();
        assertThat(FinancePaths.matches("GET", "/api/AccountPayable")).isTrue();
        assertThat(FinancePaths.matches("POST", "/api/AccountPayable/" + ID + "/payment")).isTrue();
        assertThat(FinancePaths.matches("PUT", "/api/Invoice/" + ID)).isFalse();
        assertThat(FinancePaths.matches("GET", "/api/Invoice/not-a-uuid")).isFalse();
        assertThat(FinancePaths.matches("POST", "/api/PurchaseOrder")).isFalse();
        assertThat(FinanceController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
        assertThat(FinanceSecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
    }

    @Test
    void writesStayInsideErpFinanceTables() throws Exception {
        for (Method method : FinanceMapper.class.getDeclaredMethods()) {
            String sql = sql(method);
            if (sql.isEmpty()) {
                continue;
            }
            String folded = sql.toLowerCase();
            assertThat(folded).doesNotContain("public.");
            assertThat(folded).doesNotContain("drop ");
            assertThat(folded).contains("\"isdeleted\"");
            assertThat(folded).doesNotContain("idcard");
            assertThat(folded).doesNotContain("basesalary");
        }
        assertThat(sql(FinanceMapper.class.getMethod("insertInvoice", parameterTypes("insertInvoice"))))
                .contains("\"Invoices\"")
                .contains("'Invoice'");
        assertThat(sql(FinanceMapper.class.getMethod("insertPayment", parameterTypes("insertPayment"))))
                .contains("\"Payments\"");
        assertThat(sql(FinanceMapper.class.getMethod("applyInvoicePayment", parameterTypes("applyInvoicePayment"))))
                .contains("\"TotalAmount\" + \"TaxAmount\"");
    }

    @Test
    void paymentUpdatesGuardTheCurrentBalanceAtomically() throws Exception {
        assertPaymentGuard("applyInvoicePayment", "\"PaidAmount\"", "\"TotalAmount\" + \"TaxAmount\"", 3);
        String invoiceUpdate = sql(FinanceMapper.class.getMethod("applyInvoicePayment", parameterTypes("applyInvoicePayment")));
        assertThat(invoiceUpdate.substring(invoiceUpdate.indexOf("WHERE"))).contains("\"Status\" <> 5");
        assertPaymentGuard("applyReceivablePayment", "\"ReceivedAmount\"", "\"ReceivableAmount\"", 2);
        assertPaymentGuard("applyPayablePayment", "\"PaidAmount\"", "\"PayableAmount\"", 2);
    }

    private static void assertPaymentGuard(String name, String paid, String total, int settled) throws Exception {
        String update = sql(FinanceMapper.class.getMethod(name, parameterTypes(name)));
        String where = update.substring(update.indexOf("WHERE"));
        assertThat(where).contains("\"Status\" <> " + settled)
                .contains("#{amount,jdbcType=NUMERIC} > 0")
                .contains(paid + " + #{amount,jdbcType=NUMERIC} <= " + total);
    }

    private static Class<?>[] parameterTypes(String name) throws Exception {
        for (Method method : FinanceMapper.class.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method.getParameterTypes();
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static String sql(Method method) {
        StringBuilder sql = new StringBuilder();
        append(sql, method.getAnnotation(Select.class));
        append(sql, method.getAnnotation(Insert.class));
        append(sql, method.getAnnotation(Update.class));
        append(sql, method.getAnnotation(Delete.class));
        return sql.toString();
    }

    private static void append(StringBuilder sql, Annotation annotation) {
        if (annotation instanceof Select select) {
            sql.append(String.join("\n", select.value()));
        } else if (annotation instanceof Insert insert) {
            sql.append(String.join("\n", insert.value()));
        } else if (annotation instanceof Update update) {
            sql.append(String.join("\n", update.value()));
        } else if (annotation instanceof Delete delete) {
            sql.append(String.join("\n", delete.value()));
        }
    }
}
