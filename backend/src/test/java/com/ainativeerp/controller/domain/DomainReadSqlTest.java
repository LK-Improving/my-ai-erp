package com.ainativeerp.controller.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;

import com.ainativeerp.mapper.domain.DomainReadMapper;
import com.ainativeerp.security.DomainReadSecurityConfiguration;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class DomainReadSqlTest {

    @Test
    void listsAreReadOnlyAndOmitSensitiveColumns() throws Exception {
        for (Method method : DomainReadMapper.class.getMethods()) {
            Select select = method.getAnnotation(Select.class);
            if (select == null) {
                continue;
            }
            String sql = String.join("\n", select.value()).toLowerCase();
            assertThat(sql).contains("\"isdeleted\" = false");
            assertThat(sql).doesNotContain("idcard");
            assertThat(sql).doesNotContain("basesalary");
            assertThat(sql).doesNotContain("insert ");
            assertThat(sql).doesNotContain("update ");
            assertThat(sql).doesNotContain("delete ");
        }
        assertThat(DomainReadMapper.class.getMethod("selectEmployees", long.class, int.class)
                .getAnnotation(Select.class).value()[0]).contains("'departmentName'");
        assertThat(DomainReadMapper.class.getMethod("selectInventoryTransactions", long.class, int.class)
                .getAnnotation(Select.class).value()[0]).contains("'productName'").contains("'warehouseName'");
    }

    @Test
    void onlyExactGetsAreDomainReads() {
        assertThat(DomainReadPaths.isRead("GET", "/api/Employee")).isTrue();
        assertThat(DomainReadPaths.isRead("GET", "/api/PurchaseOrder")).isTrue();
        assertThat(DomainReadPaths.isRead("POST", "/api/PurchaseOrder")).isFalse();
        assertThat(DomainReadPaths.isRead("GET", "/api/PurchaseOrder/00000000-0000-0000-0000-000000000000/submit")).isFalse();
        assertThat(DomainReadPaths.isRead("GET", "/api/Employee/1")).isFalse();
    }

    @Test
    void configurationUsesThePostgresPilotProfile() {
        assertThat(DomainReadController.class.getAnnotation(Profile.class).value())
                .containsExactly("postgres & sales-pilot & master-data-pilot");
        assertThat(DomainReadSecurityConfiguration.class.getAnnotation(Profile.class).value())
                .containsExactly("postgres & sales-pilot & master-data-pilot");
    }
}
