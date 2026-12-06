package com.ainativeerp.controller.sales;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;

import com.ainativeerp.mapper.sales.SalesOrderMapper;
import com.ainativeerp.security.SalesOrderCommandSecurityConfiguration;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class SalesOrderCommandSqlTest {

    private static final String ID = "11111111-1111-1111-1111-111111111111";

    @Test
    void commandsDoNotStealReadsOrFulfillmentConfirm() {
        assertThat(SalesOrderCommandPaths.matches("POST", "/api/SalesOrder")).isTrue();
        assertThat(SalesOrderCommandPaths.matches("POST", "/api/SalesOrder/" + ID + "/submit")).isTrue();
        assertThat(SalesOrderCommandPaths.matches("POST", "/api/SalesOrder/" + ID + "/approve")).isTrue();
        assertThat(SalesOrderCommandPaths.matches("POST", "/api/SalesOrder/" + ID + "/reject")).isTrue();
        assertThat(SalesOrderCommandPaths.matches("GET", "/api/SalesOrder")).isFalse();
        assertThat(SalesOrderCommandPaths.matches("GET", "/api/SalesOrder/" + ID + "/fulfillment")).isFalse();
        assertThat(SalesOrderCommandPaths.matches("POST", "/api/SalesOrder/" + ID + "/confirm-fulfillment")).isFalse();
        assertThat(SalesOrderCommandSecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot");
    }

    @Test
    void insertsKeepTheCallerTenantAndCopyTheProductName() throws Exception {
        String order = String.join("\n", SalesOrderMapper.class.getDeclaredMethod(
                "insertOrder", String.class, java.time.LocalDateTime.class, String.class, String.class,
                java.time.LocalDateTime.class, java.math.BigDecimal.class, java.math.BigDecimal.class,
                java.math.BigDecimal.class, String.class, java.time.LocalDateTime.class, String.class, String.class,
                String.class, String.class, int.class, java.math.BigDecimal.class, String.class,
                java.math.BigDecimal.class).getAnnotation(Insert.class).value());
        assertThat(order).contains("\"TenantId\"", "\"ReservationState\"", "'NONE'");
        assertThat(order).doesNotContain("00000000-0000-0000-0000-000000000000");
        Method item = SalesOrderMapper.class.getDeclaredMethod(
                "insertItem", String.class, java.math.BigDecimal.class, java.time.LocalDateTime.class, String.class,
                java.math.BigDecimal.class, java.math.BigDecimal.class, java.math.BigDecimal.class, String.class,
                String.class, int.class, String.class, String.class, java.math.BigDecimal.class, String.class,
                String.class, String.class);
        String items = String.join("\n", item.getAnnotation(Insert.class).value());
        assertThat(items).contains("\"ProductNameAtOrder\"");
        String update = String.join("\n", SalesOrderMapper.class.getDeclaredMethod(
                "updateStatus", String.class, String.class, int.class, java.time.LocalDateTime.class)
                .getAnnotation(Update.class).value());
        assertThat(update).contains("\"UpdatedBy\" = 'system'");
        assertThat(update).contains("\"IsDeleted\" = FALSE", "\"Status\" IN (0, 1)");
        String reservations = String.join("\n", SalesOrderMapper.class.getDeclaredMethod(
                "reservations", String.class, String.class).getAnnotation(org.apache.ibatis.annotations.Select.class).value());
        assertThat(reservations).contains("ORDER BY r.\"balanceId\"::uuid");
        assertThat(SalesOrderCommandPaths.matches("POST", "/api/SalesOrder/" + ID + "/cancel")).isTrue();
        assertThat(com.ainativeerp.security.WritePermissions.required("POST", "/api/SalesOrder/" + ID + "/cancel"))
                .isEqualTo("*");
    }
}
