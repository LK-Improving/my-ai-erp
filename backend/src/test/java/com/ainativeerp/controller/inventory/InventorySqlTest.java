package com.ainativeerp.controller.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import com.ainativeerp.mapper.inventory.InventoryMapper;
import com.ainativeerp.security.InventorySecurityConfiguration;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class InventorySqlTest {

    private static final String ID = "11111111-1111-1111-1111-111111111111";

    @Test
    void commandsStayOffTheExistingListGets() {
        assertThat(InventoryPaths.matches("GET", "/api/Warehouse")).isFalse();
        assertThat(InventoryPaths.matches("GET", "/api/Warehouse/" + ID)).isFalse();
        assertThat(InventoryPaths.matches("GET", "/api/InventoryTransaction")).isFalse();
        assertThat(InventoryPaths.matches("POST", "/api/Warehouse")).isTrue();
        assertThat(InventoryPaths.matches("PUT", "/api/Warehouse/" + ID)).isTrue();
        assertThat(InventoryPaths.matches("DELETE", "/api/Warehouse/" + ID)).isTrue();
        assertThat(InventoryPaths.matches("POST", "/api/InventoryTransaction")).isTrue();
        assertThat(InventoryPaths.matches("GET", "/api/InventoryTransaction/" + ID)).isTrue();
        assertThat(InventoryPaths.matches("GET", "/api/InventoryMovement")).isTrue();
        assertThat(InventoryPaths.matches("POST", "/api/InventoryMovement/" + ID + "/ship")).isTrue();
        assertThat(InventoryPaths.matches("GET", "/api/InventoryMovement/" + ID + "/complete")).isFalse();
        assertThat(InventoryPaths.matches("GET", "/api/InventoryCount")).isTrue();
        assertThat(InventoryPaths.matches("POST", "/api/InventoryCount/" + ID + "/approve")).isTrue();
        assertThat(InventoryPaths.matches("POST", "/api/SalesOrder")).isFalse();
        assertThat(InventoryController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
        assertThat(InventorySecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
    }

    @Test
    void balanceInsertKeepsTheNilTenantUsedByExistingRows() throws Exception {
        for (Method method : InventoryMapper.class.getDeclaredMethods()) {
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
        String insert = sql(InventoryMapper.class.getDeclaredMethod(
                "insertBalance",
                String.class,
                java.time.LocalDateTime.class,
                java.time.LocalDateTime.class,
                String.class,
                int.class,
                String.class));
        assertThat(insert).contains("00000000-0000-0000-0000-000000000000");
        assertThat(insert).doesNotContain("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        String addOnHand = sql(InventoryMapper.class.getDeclaredMethod(
                "addOnHand",
                String.class,
                int.class,
                int.class,
                java.time.LocalDateTime.class));
        assertThat(addOnHand).contains("\"QuantityOnHand\" + #{delta} >= \"QuantityReserved\"");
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
