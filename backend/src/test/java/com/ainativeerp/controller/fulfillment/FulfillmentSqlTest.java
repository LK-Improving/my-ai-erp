package com.ainativeerp.controller.fulfillment;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import com.ainativeerp.mapper.fulfillment.FulfillmentMapper;
import com.ainativeerp.security.FulfillmentSecurityConfiguration;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class FulfillmentSqlTest {

    private static final String ID = "11111111-1111-1111-1111-111111111111";

    @Test
    void confirmAndOrderStatusDoNotStealTheSalesRead() {
        assertThat(FulfillmentPaths.matches("POST", "/api/OrderFulfillment/" + ID + "/confirm")).isTrue();
        assertThat(FulfillmentPaths.matches("GET", "/api/OrderFulfillment/" + ID + "/status")).isTrue();
        assertThat(FulfillmentPaths.matches("POST", "/api/SalesOrder/" + ID + "/confirm-fulfillment")).isTrue();
        assertThat(FulfillmentPaths.matches("GET", "/api/SalesOrder/" + ID + "/fulfillment")).isFalse();
        assertThat(FulfillmentPaths.matches("POST", "/api/SalesOrder")).isFalse();
        assertThat(FulfillmentPaths.matches("POST", "/api/SalesOrder/" + ID + "/approve")).isFalse();
        assertThat(FulfillmentPaths.matches("GET", "/api/OrderFulfillment/" + ID + "/confirm")).isFalse();
        assertThat(FulfillmentController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
        assertThat(FulfillmentSecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
    }

    @Test
    void productionInsertAndTenantScopedBalanceLookupPreserveExistingShape() throws Exception {
        String insert = sql(FulfillmentMapper.class.getDeclaredMethod(
                "insertProduction", String.class, java.time.LocalDateTime.class, String.class,
                java.math.BigDecimal.class, String.class, java.time.LocalDateTime.class));
        assertThat(insert).contains("\"SalesOrderId\"");
        assertThat(insert).contains("NULL");
        assertThat(insert).contains("'system'");
        assertThat(insert).contains("\"WorkCenter\"");
        assertThat(insert).contains("\"Remark\"");
        assertThat(insert).doesNotContain("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        String balance = sql(FulfillmentMapper.class.getDeclaredMethod("findBalance", String.class, String.class))
                .toLowerCase().replaceAll("\\s+", " ");
        assertThat(balance).contains("where \"productid\" = cast(#{productid} as uuid)",
                "and \"isdeleted\" = false",
                "and (\"tenantid\" = cast(#{tenantid} as uuid) "
                        + "or \"tenantid\" = cast('00000000-0000-0000-0000-000000000000' as uuid))",
                "order by \"id\"", "limit 1");
        String order = sql(FulfillmentMapper.class.getDeclaredMethod("findOrder", String.class, String.class)).toLowerCase();
        assertThat(order).contains("isdeleted", "\"tenantid\" = cast(#{tenantid} as uuid)");
        String approve = sql(FulfillmentMapper.class.getDeclaredMethod(
                "approveOrder", String.class, String.class, java.time.LocalDateTime.class)).toLowerCase();
        assertThat(approve).contains("\"tenantid\" = cast(#{tenantid} as uuid)");
        for (Method method : FulfillmentMapper.class.getDeclaredMethods()) {
            String sql = sql(method).toLowerCase();
            assertThat(sql).doesNotContain("public.");
            assertThat(sql).doesNotContain("drop ");
        }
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
