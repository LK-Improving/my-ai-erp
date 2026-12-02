package com.ainativeerp.service.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;

import com.ainativeerp.mapper.chat.ToolQueryMapper;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

/**
 * 聊天只读工具的 SQL 只需核对结构：都在 erp schema、只读、排除已删除行、空参数用 jdbcType/Cast。
 * 不连库，不验证真实数据。
 */
class ToolQuerySqlTest {

    @Test
    void mapperStaysInPilotProfile() {
        assertThat(ToolQueryMapper.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot");
    }

    @Test
    void everyQueryUsesErpSchemaAndSoftDeleteFilter() {
        for (Method method : ToolQueryMapper.class.getDeclaredMethods()) {
            String sql = sql(method);
            if (sql.isBlank()) {
                continue;
            }
            assertThat(sql).as(method.getName()).contains("erp.\"").doesNotContain("public.");
            assertThat(sql).as(method.getName()).doesNotContainIgnoringCase("insert ").doesNotContainIgnoringCase("update ");
            if (!"inventory".equals(method.getName())) {
                assertThat(sql).as(method.getName()).contains("\"IsDeleted\" = FALSE");
            }
        }
    }

    @Test
    void inventoryJoinsProductsAndSupportsLowStockAndWarehouse() {
        String sql = sql(method("inventory"));

        assertThat(sql).contains("erp.\"InventoryBalances\"");
        assertThat(sql).contains("JOIN erp.\"Products\"");
        assertThat(sql).contains("LEFT JOIN erp.\"Warehouses\"");
        assertThat(sql).contains("\"IsDeleted\" = FALSE");
        assertThat(sql).contains("lowStockOnly");
        assertThat(sql).contains("CAST(#{productId,jdbcType=VARCHAR} AS uuid)");
        assertThat(sql).contains("CAST(#{warehouseId,jdbcType=VARCHAR} AS uuid)");
    }

    @Test
    void orderStatusIsBoundAsIntegerAfterJavaParsing() {
        for (String name : new String[] {"salesOrders", "purchaseOrders"}) {
            String sql = sql(method(name));
            assertThat(sql).contains("#{status,jdbcType=INTEGER}");
            assertThat(sql).doesNotContain("CAST(#{status");
            assertThat(sql)
                    .contains("CAST(#{startDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL")
                    .contains("CAST(#{endDate,jdbcType=TIMESTAMP} AS timestamp) IS NULL")
                    .doesNotContain("(#{startDate,jdbcType=TIMESTAMP} IS NULL")
                    .doesNotContain("(#{endDate,jdbcType=TIMESTAMP} IS NULL");
        }
        assertThat(sql(method("salesOrders"))).contains("customerName");
        assertThat(sql(method("purchaseOrders"))).contains("supplierName");
    }

    @Test
    void tenantScopedQueriesFilterByJwtTenantUuid() {
        assertThat(sql(method("salesOrders")))
                .contains("o.\"TenantId\" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)")
                .contains("i.\"TenantId\" = o.\"TenantId\"")
                .contains("c.\"TenantId\" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)");
        for (String name : new String[] {"inventory", "customers", "customerById"}) {
            String sql = sql(method(name));
            assertThat(sql).as(name)
                    .contains("\"TenantId\" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)")
                    .contains("CAST('00000000-0000-0000-0000-000000000000' AS uuid)");
        }
        assertThat(sql(method("inventory")))
                .contains("p.\"TenantId\" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)")
                .contains("w.\"IsDeleted\" = FALSE");
        assertThat(sql(method("salesOrders"))).contains("c.\"IsDeleted\" = FALSE");
        assertThat(sql(method("purchaseOrders"))).contains("s.\"IsDeleted\" = FALSE");
    }

    private static Method method(String name) {
        for (Method method : ToolQueryMapper.class.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        throw new IllegalArgumentException(name);
    }

    private static String sql(Method method) {
        Select select = method.getAnnotation(Select.class);
        return select == null ? "" : String.join("\n", select.value());
    }
}
