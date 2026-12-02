package com.ainativeerp.controller.production;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import com.ainativeerp.mapper.production.ProductionMapper;
import com.ainativeerp.security.ProductionSecurityConfiguration;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class ProductionSqlTest {

    private static final String ID = "11111111-1111-1111-1111-111111111111";

    @Test
    void commandsStayOffTheExistingListGets() {
        assertThat(ProductionPaths.matches("GET", "/api/Bom")).isFalse();
        assertThat(ProductionPaths.matches("GET", "/api/ProductionOrder")).isFalse();
        assertThat(ProductionPaths.matches("POST", "/api/Bom")).isTrue();
        assertThat(ProductionPaths.matches("PUT", "/api/Bom/" + ID)).isTrue();
        assertThat(ProductionPaths.matches("GET", "/api/Bom/" + ID)).isTrue();
        assertThat(ProductionPaths.matches("POST", "/api/ProductionOrder")).isTrue();
        assertThat(ProductionPaths.matches("GET", "/api/ProductionOrder/" + ID)).isTrue();
        assertThat(ProductionPaths.matches("POST", "/api/ProductionOrder/" + ID + "/release")).isTrue();
        assertThat(ProductionPaths.matches("POST", "/api/ProductionOrder/" + ID + "/complete")).isTrue();
        assertThat(ProductionPaths.matches("POST", "/api/ProductionOrder/" + ID + "/cancel")).isTrue();
        assertThat(ProductionPaths.matches("GET", "/api/WorkOrder")).isTrue();
        assertThat(ProductionPaths.matches("POST", "/api/WorkOrder/" + ID + "/report")).isTrue();
        assertThat(ProductionPaths.matches("GET", "/api/WorkOrder/" + ID + "/start")).isFalse();
        assertThat(ProductionPaths.matches("GET", "/api/MaterialIssue")).isTrue();
        assertThat(ProductionPaths.matches("POST", "/api/MaterialIssue/" + ID + "/complete")).isTrue();
        assertThat(ProductionPaths.matches("POST", "/api/PurchaseOrder")).isFalse();
        assertThat(ProductionController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
        assertThat(ProductionSecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
    }

    @Test
    void sqlStaysInsideTheErpSchema() throws Exception {
        for (Method method : ProductionMapper.class.getDeclaredMethods()) {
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
        assertThat(sql(ProductionMapper.class.getDeclaredMethod(
                "insertBom",
                String.class,
                String.class,
                String.class,
                java.time.LocalDateTime.class,
                java.time.LocalDateTime.class,
                java.time.LocalDateTime.class,
                boolean.class,
                String.class,
                String.class,
                String.class))).contains("\"BillOfMaterials\"");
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
