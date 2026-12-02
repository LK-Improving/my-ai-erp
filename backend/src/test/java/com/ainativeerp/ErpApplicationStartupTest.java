package com.ainativeerp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;

import javax.sql.DataSource;

import com.ainativeerp.controller.sales.SalesOrderController;
import com.ainativeerp.controller.sales.SalesSnapshotController;

import com.zaxxer.hikari.HikariDataSource;

import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.userdetails.UserDetailsService;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "spring.profiles.active=")
class ErpApplicationStartupTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void startsWithoutDatabaseAndDeniesHttp() {
        assertThat(context.getEnvironment().getActiveProfiles()).doesNotContain("sqlserver");
        assertThat(context.getBeanNamesForType(DataSource.class)).isEmpty();
        assertThat(context.getBeanNamesForType(Flyway.class)).isEmpty();
        assertThat(context.getBeanNamesForType(SqlSessionFactory.class)).isEmpty();
        assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
        assertThat(context.getBeanNamesForType(SalesSnapshotController.class)).isEmpty();
        assertThat(context.getBeanNamesForType(SalesOrderController.class)).isEmpty();

        assertDenied("/");
        assertDenied("/login");
        assertDenied("/api/SalesDashboard/latest");
        assertDenied("/api/SalesOrder");
        assertDenied("/api/SalesOrder/aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa/fulfillment");

        ResponseEntity<String> post = restTemplate.postForEntity("/", "", String.class);
        assertThat(post.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post.getHeaders().getLocation()).isNull();
    }

    @Test
    void sqlServerProfileRejectsBlankOrUnresolvedDataSourceSettings() {
        assertThatThrownBy(() -> startSqlServer(Map.of(
                "server.port", "0",
                "spring.datasource.url", "jdbc:sqlserver://127.0.0.1:1;databaseName=skeleton;loginTimeout=1",
                "spring.datasource.username", "skeleton",
                "spring.datasource.password", "")))
                .hasStackTraceContaining("spring.datasource.password");

        assertThatThrownBy(() -> startSqlServer(Map.of(
                "server.port", "0",
                "spring.datasource.url", " ",
                "spring.datasource.username", "skeleton",
                "spring.datasource.password", "skeleton")))
                .hasStackTraceContaining("spring.datasource.url");

        assertThatThrownBy(() -> startSqlServer(Map.of(
                "server.port", "0",
                "spring.datasource.url", "jdbc:sqlserver://127.0.0.1:1;databaseName=skeleton;loginTimeout=1",
                "spring.datasource.username", "skeleton",
                "spring.datasource.password", "${ERP_SQLSERVER_PASSWORD_MISSING}")))
                .hasStackTraceContaining("spring.datasource.password");
    }

    @Test
    void sqlServerProfileStartsWithoutConnectingWhenSettingsAreComplete() throws Exception {
        try (ConfigurableApplicationContext started = startSqlServer(Map.of(
                "server.port", "0",
                "spring.datasource.url", "jdbc:sqlserver://127.0.0.1:1;databaseName=skeleton;loginTimeout=1;connectRetryCount=0",
                "spring.datasource.username", "skeleton",
                "spring.datasource.password", "skeleton"))) {
            HikariDataSource dataSource = started.getBean(HikariDataSource.class);
            assertThat(started.getBeanNamesForType(Flyway.class)).isEmpty();
            assertThat(dataSource.getMinimumIdle()).isZero();
            assertThat(dataSource.getInitializationFailTimeout()).isEqualTo(-1L);
            if (dataSource.getHikariPoolMXBean() != null) {
                assertThat(dataSource.getHikariPoolMXBean().getTotalConnections()).isZero();
            }
            int port = Integer.parseInt(started.getEnvironment().getProperty("local.server.port"));
            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/SalesDashboard/latest")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(403);
            if (dataSource.getHikariPoolMXBean() != null) {
                assertThat(dataSource.getHikariPoolMXBean().getTotalConnections()).isZero();
            }
        }
    }

    @Test
    void salesPilotRejectsShortSecretAndWildcardIdentities() {
        assertThatThrownBy(() -> startPilot(Map.of(
                "erp.sales-pilot.jwt-secret", "1234567890123456789012345678901")))
                .hasStackTraceContaining("32");

        assertThatThrownBy(() -> startPilot(Map.of(
                "erp.sales-pilot.allowed-identities", "*@tenant-a")))
                .hasStackTraceContaining("wildcard");

        assertThatThrownBy(() -> startPilot(Map.of(
                "erp.sales-pilot.allowed-identities", " ")))
                .hasStackTraceContaining("allowed-identities");
    }

    private static ConfigurableApplicationContext startPilot(Map<String, Object> overrides) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("server.port", "0");
        properties.put("spring.datasource.url", "jdbc:postgresql://127.0.0.1:1/erp?connectTimeout=1");
        properties.put("spring.datasource.username", "skeleton");
        properties.put("spring.datasource.password", "skeleton");
        properties.put("spring.flyway.enabled", "false");
        properties.put("spring.datasource.hikari.initialization-fail-timeout", "-1");
        properties.put("erp.sales-pilot.jwt-secret", "synthetic-pilot-jwt-secret-32bytes!");
        properties.put("erp.sales-pilot.jwt-issuer", "test-issuer");
        properties.put("erp.sales-pilot.jwt-audience", "test-audience");
        properties.put("erp.sales-pilot.allowed-identities", "pilot.user@tenant-a");
        properties.putAll(overrides);
        SpringApplication application = new SpringApplication(ErpApplication.class);
        application.setAdditionalProfiles("postgres", "sales-pilot");
        application.addInitializers(context -> context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("sales-pilot-test-overrides", properties)));
        return application.run();
    }

    private static ConfigurableApplicationContext startSqlServer(Map<String, Object> overrides) {
        SpringApplication application = new SpringApplication(ErpApplication.class);
        application.setAdditionalProfiles("sqlserver");
        application.addInitializers(context -> context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("sqlserver-test-overrides", overrides)));
        return application.run();
    }

    private void assertDenied(String path) {
        ResponseEntity<String> response = restTemplate.getForEntity(path, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders().getLocation()).isNull();
    }
}
