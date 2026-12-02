package com.ainativeerp.controller.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import com.ainativeerp.mapper.purchase.PurchaseMapper;
import com.ainativeerp.security.PurchaseSecurityConfiguration;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class PurchaseSqlTest {

    private static final String ID = "11111111-1111-1111-1111-111111111111";

    @Test
    void commandsStayOffTheExistingListGets() {
        assertThat(PurchasePaths.matches("GET", "/api/Supplier")).isFalse();
        assertThat(PurchasePaths.matches("GET", "/api/Supplier/" + ID)).isFalse();
        assertThat(PurchasePaths.matches("GET", "/api/PurchaseOrder")).isFalse();
        assertThat(PurchasePaths.matches("PUT", "/api/Supplier/" + ID)).isTrue();
        assertThat(PurchasePaths.matches("DELETE", "/api/Supplier/" + ID)).isTrue();
        assertThat(PurchasePaths.matches("POST", "/api/PurchaseOrder")).isTrue();
        assertThat(PurchasePaths.matches("PUT", "/api/PurchaseOrder/" + ID)).isTrue();
        assertThat(PurchasePaths.matches("GET", "/api/PurchaseOrder/" + ID)).isTrue();
        assertThat(PurchasePaths.matches("POST", "/api/PurchaseOrder/" + ID + "/submit")).isTrue();
        assertThat(PurchasePaths.matches("POST", "/api/PurchaseOrder/" + ID + "/approve")).isTrue();
        assertThat(PurchasePaths.matches("POST", "/api/PurchaseOrder/" + ID + "/cancel")).isTrue();
        assertThat(PurchasePaths.matches("GET", "/api/PurchaseOrder/orderno/PO202607091000")).isTrue();
        assertThat(PurchasePaths.matches("GET", "/api/PurchaseReceipt")).isTrue();
        assertThat(PurchasePaths.matches("POST", "/api/PurchaseReceipt/" + ID + "/complete")).isTrue();
        assertThat(PurchasePaths.matches("POST", "/api/Supplier")).isTrue();
        assertThat(PurchasePaths.matches("POST", "/api/Supplier/" + ID)).isFalse();
        assertThat(PurchasePaths.matches("POST", "/api/Warehouse")).isFalse();
        assertThat(PurchaseController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
        assertThat(PurchaseSecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
    }

    @Test
    void sqlStaysInsideTheErpSchema() throws Exception {
        for (Method method : PurchaseMapper.class.getDeclaredMethods()) {
            String sql = sql(method).toLowerCase();
            if (sql.isBlank()) {
                continue;
            }
            assertThat(sql).doesNotContain("public.");
            assertThat(sql).doesNotContain("drop ");
            assertThat(sql).doesNotContain("idcard");
            if (method.getAnnotation(Select.class) != null || method.getAnnotation(Update.class) != null) {
                assertThat(sql).contains("isdeleted");
            }
        }
        assertThat(sql(PurchaseMapper.class.getDeclaredMethod("deleteSupplier", String.class, java.time.LocalDateTime.class)))
                .contains("\"IsDeleted\" = TRUE");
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
