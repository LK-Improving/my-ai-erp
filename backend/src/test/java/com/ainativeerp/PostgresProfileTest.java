package com.ainativeerp;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

class PostgresProfileTest {

    @Test
    void postgresProfileRejectsBlankOrUnresolvedDataSourceSettings() {
        assertThatThrownBy(() -> start(new String[] {"postgres"}, Map.of(
                "server.port", "0",
                "spring.datasource.url", "jdbc:postgresql://127.0.0.1:1/erp?connectTimeout=1",
                "spring.datasource.username", "skeleton",
                "spring.datasource.password", "")))
                .hasStackTraceContaining("spring.datasource.password");

        assertThatThrownBy(() -> start(new String[] {"postgres"}, Map.of(
                "server.port", "0",
                "spring.datasource.url", "jdbc:postgresql://127.0.0.1:1/erp?connectTimeout=1",
                "spring.datasource.username", "skeleton",
                "spring.datasource.password", "${ERP_POSTGRES_PASSWORD_MISSING}")))
                .hasStackTraceContaining("spring.datasource.password");
    }

    @Test
    void postgresProfileCannotCombineWithSqlServer() {
        assertThatThrownBy(() -> start(new String[] {"postgres", "sqlserver"}, Map.of(
                "server.port", "0",
                "spring.datasource.url", "jdbc:postgresql://127.0.0.1:1/erp?connectTimeout=1",
                "spring.datasource.username", "skeleton",
                "spring.datasource.password", "skeleton")))
                .hasStackTraceContaining("cannot be combined with sqlserver");
    }

    private static ConfigurableApplicationContext start(String[] profiles, Map<String, Object> overrides) {
        Map<String, Object> properties = new HashMap<>(overrides);
        SpringApplication application = new SpringApplication(ErpApplication.class);
        application.setAdditionalProfiles(profiles);
        application.addInitializers(context -> context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("postgres-test-overrides", properties)));
        return application.run();
    }
}
