package com.ainativeerp.controller.hr;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import com.ainativeerp.mapper.hr.HrMapper;
import com.ainativeerp.security.HrSecurityConfiguration;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class HrSqlTest {

    private static final String ID = "11111111-1111-1111-1111-111111111111";

    @Test
    void commandsStayOffTheExistingListGets() {
        assertThat(HrPaths.matches("GET", "/api/Department")).isFalse();
        assertThat(HrPaths.matches("GET", "/api/Department/" + ID)).isFalse();
        assertThat(HrPaths.matches("GET", "/api/Employee")).isFalse();
        assertThat(HrPaths.matches("GET", "/api/Attendance")).isFalse();
        assertThat(HrPaths.matches("POST", "/api/Department")).isTrue();
        assertThat(HrPaths.matches("PUT", "/api/Department/" + ID)).isTrue();
        assertThat(HrPaths.matches("POST", "/api/Employee")).isTrue();
        assertThat(HrPaths.matches("PUT", "/api/Employee/" + ID)).isTrue();
        assertThat(HrPaths.matches("GET", "/api/Employee/" + ID)).isTrue();
        assertThat(HrPaths.matches("POST", "/api/Employee/" + ID + "/terminate")).isTrue();
        assertThat(HrPaths.matches("POST", "/api/Attendance/checkin")).isTrue();
        assertThat(HrPaths.matches("POST", "/api/Attendance/" + ID + "/checkout")).isTrue();
        assertThat(HrPaths.matches("GET", "/api/Attendance/" + ID)).isTrue();
        assertThat(HrPaths.matches("GET", "/api/Leave")).isTrue();
        assertThat(HrPaths.matches("POST", "/api/Leave/" + ID + "/approve")).isTrue();
        assertThat(HrPaths.matches("GET", "/api/Salary")).isTrue();
        assertThat(HrPaths.matches("POST", "/api/Salary/" + ID + "/pay")).isTrue();
        assertThat(HrPaths.matches("POST", "/api/PurchaseOrder")).isFalse();
        assertThat(HrController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
        assertThat(HrSecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
    }

    @Test
    void readsDoNotReturnIdentityCardOrEmployeeBaseSalary() throws Exception {
        for (Method method : HrMapper.class.getDeclaredMethods()) {
            Select select = method.getAnnotation(Select.class);
            if (select == null) {
                continue;
            }
            String sql = String.join("\n", select.value());
            assertThat(sql.toLowerCase()).doesNotContain("idcard");
            assertThat(sql.toLowerCase()).doesNotContain("public.");
            if (sql.contains("\"Employees\"") && !sql.contains("\"SalaryRecords\"")) {
                assertThat(sql).doesNotContain("BaseSalary");
            }
        }
        String insert = sql(HrMapper.class.getDeclaredMethod(
                "insertEmployee",
                String.class,
                String.class,
                java.math.BigDecimal.class,
                java.time.LocalDateTime.class,
                java.time.LocalDateTime.class,
                String.class,
                String.class,
                String.class,
                int.class,
                java.time.LocalDateTime.class,
                String.class,
                String.class,
                String.class,
                String.class,
                String.class));
        assertThat(insert).contains("\"IdCard\"").contains("\"BaseSalary\"");
        assertThat(sql(HrMapper.class.getMethod("findEmployee", String.class))).doesNotContain("IdCard");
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
