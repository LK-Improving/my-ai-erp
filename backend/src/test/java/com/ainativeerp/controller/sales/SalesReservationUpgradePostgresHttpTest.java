package com.ainativeerp.controller.sales;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.ainativeerp.security.PilotSubject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Opt-in only: seeds a fresh isolated PostgreSQL container at Flyway V1-V7 with historical orders and stock,
 * then boots the real Spring Boot app so Flyway upgrades in-place to V8 and verifies HTTP behavior.
 */
@EnabledIfEnvironmentVariable(named = "ERP_UPGRADE_TEST_PORT", matches = "[0-9]{4,5}")
@ContextConfiguration(initializers = SalesReservationUpgradePostgresHttpTest.RejectExternalDatabaseConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.profiles.active=postgres,sales-pilot,master-data-pilot",
        "server.address=127.0.0.1",
        "spring.datasource.username=isolated_test",
        "spring.datasource.password=synthetic-local-only",
        "erp.sales-pilot.jwt-secret=synthetic-pilot-jwt-secret-32bytes!",
        "erp.sales-pilot.jwt-issuer=test-issuer",
        "erp.sales-pilot.jwt-audience=test-audience",
        "erp.sales-pilot.allowed-identities=upgrade-test@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
})
class SalesReservationUpgradePostgresHttpTest {

    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String USER = "isolated_test";
    private static final String PASSWORD = "synthetic-local-only";

    private static final String LEGACY_CUSTOMER = "11111111-1111-1111-1111-111111111101";
    private static final String LEGACY_PRODUCT = "22222222-2222-2222-2222-222222222201";
    private static final String LEGACY_BALANCE = "33333333-3333-3333-3333-333333333301";
    private static final String LEGACY_DRAFT_ORDER = "44444444-4444-4444-4444-444444444400";
    private static final String LEGACY_PENDING_ORDER = "44444444-4444-4444-4444-444444444401";
    private static final String LEGACY_APPROVED_ORDER = "44444444-4444-4444-4444-444444444402";
    private static final String LEGACY_CANCELLED_ORDER = "44444444-4444-4444-4444-444444444407";

    private static volatile String verifiedTarget;

    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;

    @BeforeEach
    void boundHttpWaits() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(20_000);
        http.getRestTemplate().setRequestFactory(factory);
    }

    @DynamicPropertySource
    static void seedV7AndConfigureIsolatedDatabase(DynamicPropertyRegistry properties) throws Exception {
        String port = System.getenv("ERP_UPGRADE_TEST_PORT");
        String id = System.getenv("ERP_UPGRADE_TEST_CONTAINER");
        String nonce = System.getenv("ERP_UPGRADE_TEST_NONCE");
        if (port == null || !port.matches("[0-9]{4,5}") || Integer.parseInt(port) > 65535
                || id == null || !id.matches("[0-9a-f]{64}") || nonce == null) {
            throw new IllegalStateException("Explicit isolated port, full container id and UUID nonce are required");
        }
        UUID.fromString(nonce);
        String identity = docker("inspect", "--format", "{{.State.Running}} {{json .Config.Labels}}", id);
        String mapping = docker("port", id, "5432/tcp");
        if (!identity.startsWith("true ") || !nonce.equals(JSON.readTree(identity.substring(5)).path("erp-test-nonce").asText())
                || !("127.0.0.1:" + port).equals(mapping)) {
            throw new IllegalStateException("Container label or loopback port mismatch");
        }
        String url = "jdbc:postgresql://127.0.0.1:" + port + "/isolated_upgrade";
        try (var connection = DriverManager.getConnection(url + "?connectTimeout=5&socketTimeout=10", USER, PASSWORD);
             var statement = connection.prepareStatement("SELECT nonce FROM public.test_identity WHERE nonce = ?")) {
            statement.setString(1, nonce);
            try (var rows = statement.executeQuery()) {
                if (!rows.next() || !nonce.equals(rows.getString(1)) || rows.next()) {
                    throw new IllegalStateException("Database identity mismatch");
                }
            }
        }

        String target = url + "?currentSchema=erp&ApplicationName=upgrade-http-test"
                + "&connectTimeout=5&socketTimeout=20&options=-c%20lock_timeout%3D10000%20-c%20statement_timeout%3D15000";

        // Step 1: Migrate only through V7 before Spring Boot starts.
        var migrated = Flyway.configure()
                .dataSource(target, USER, PASSWORD)
                .schemas("erp")
                .locations("classpath:db/migration")
                .target("7")
                .load()
                .migrate();
        if (migrated.migrationsExecuted != 7 || !"7".equals(migrated.targetSchemaVersion)) {
            throw new IllegalStateException("Expected Flyway V1-V7 baseline, got count="
                    + migrated.migrationsExecuted + " version=" + migrated.targetSchemaVersion);
        }

        // Step 2: Verify V8 objects do not exist yet, then insert realistic V7 historical rows.
        try (Connection conn = DriverManager.getConnection(target, USER, PASSWORD)) {
            conn.setAutoCommit(false);
            try (var st = conn.createStatement()) {
                try (var rs = st.executeQuery("""
                        SELECT count(*) FROM information_schema.columns
                        WHERE table_schema = 'erp' AND table_name = 'SalesOrders' AND column_name = 'ReservationState'
                        """)) {
                    rs.next();
                    if (rs.getInt(1) != 0) {
                        throw new IllegalStateException("ReservationState column already exists before V8");
                    }
                }
                st.executeUpdate("""
                        INSERT INTO erp."Customers" ("Id","CreatedAt","CreditLimit","CurrentBalance","CustomerCode","CustomerName","IsDeleted","Level","Status","TenantId")
                        VALUES ('%s'::uuid,now(),0,0,'CUST-V7','LegacyCustomer',false,0,0,'%s'::uuid)
                        """.formatted(LEGACY_CUSTOMER, TENANT));
                st.executeUpdate("""
                        INSERT INTO erp."Products" ("Id","CostPrice","CreatedAt","IsActive","IsDeleted","LeadTimeDays","MinPrice","ProductCode","ProductName","SafetyStockLevel","StandardPrice","TenantId","Weight")
                        VALUES ('%s'::uuid,5,now(),true,false,0,0,'PROD-V7','LegacyProduct',0,10,'%s'::uuid,0)
                        """.formatted(LEGACY_PRODUCT, TENANT));
                st.executeUpdate("""
                        INSERT INTO erp."InventoryBalances" ("Id","CreatedAt","IsDeleted","LastUpdated","ProductId","QuantityOnHand","QuantityReserved","TenantId")
                        VALUES ('%s'::uuid,now(),false,now(),'%s'::uuid,10,4,'%s'::uuid)
                        """.formatted(LEGACY_BALANCE, LEGACY_PRODUCT, TENANT));
                insertLegacyOrder(st, LEGACY_DRAFT_ORDER, "SO-V7-DRAFT", 0);
                insertLegacyOrder(st, LEGACY_PENDING_ORDER, "SO-V7-PENDING", 1);
                insertLegacyOrder(st, LEGACY_APPROVED_ORDER, "SO-V7-APPROVED", 2);
                insertLegacyOrder(st, LEGACY_CANCELLED_ORDER, "SO-V7-CANCELLED", 7);
            }
            conn.commit();
        }

        verifiedTarget = target;
        properties.add("spring.datasource.url", () -> target);
        properties.add("spring.datasource.username", () -> USER);
        properties.add("spring.datasource.password", () -> PASSWORD);
        properties.add("spring.datasource.hikari.jdbc-url", () -> target);
        properties.add("spring.datasource.hikari.username", () -> USER);
        properties.add("spring.datasource.hikari.password", () -> PASSWORD);
        properties.add("spring.datasource.hikari.connection-timeout", () -> "5000");
        properties.add("spring.flyway.url", () -> target);
        properties.add("spring.flyway.user", () -> USER);
        properties.add("spring.flyway.password", () -> PASSWORD);
        properties.add("spring.profiles.active", () -> "postgres,sales-pilot,master-data-pilot");
    }

    private static void insertLegacyOrder(java.sql.Statement st, String orderId, String orderNo, int status) throws Exception {
        st.executeUpdate("""
                INSERT INTO erp."SalesOrders" ("Id","CreatedAt","CustomerId","DiscountAmount","GrossMargin","IsDeleted","NetAmount","OrderDate","OrderNumber","Status","TaxAmount","TenantId","TotalAmount")
                VALUES ('%s'::uuid,now(),'%s'::uuid,0,10,false,22.60,now(),'%s',%d,2.60,'%s'::uuid,20.00)
                """.formatted(orderId, LEGACY_CUSTOMER, orderNo, status, TENANT));
        st.executeUpdate("""
                INSERT INTO erp."SalesOrderItems" ("Id","CostPrice","CreatedAt","Discount","GrossMargin","IsDeleted","LineTotal","ProductId","Quantity","SalesOrderId","TenantId","UnitPrice")
                VALUES ('%s'::uuid,5,now(),0,10,false,20.00,'%s'::uuid,2,'%s'::uuid,'%s'::uuid,10.00)
                """.formatted(UUID.randomUUID(), LEGACY_PRODUCT, orderId, TENANT));
    }

    static class RejectExternalDatabaseConfiguration implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            for (var source : context.getEnvironment().getPropertySources()) {
                String name = source.getName();
                if (name.equals("Dynamic Test Properties") || name.equals("configurationProperties")
                        || name.equals("Inlined Test Properties") || name.equals("Annotations")
                        || name.startsWith("Config resource 'class path resource [application.yml]")) {
                    continue;
                }
                if (source instanceof org.springframework.core.env.PropertySource.StubPropertySource
                        || source instanceof org.springframework.boot.env.RandomValuePropertySource) continue;
                if (!(source instanceof EnumerablePropertySource<?> enumerable)) {
                    throw new IllegalStateException("Cannot inspect property source: " + name);
                }
                for (String key : enumerable.getPropertyNames()) {
                    String normalized = key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
                    if (normalized.startsWith("springdatasource") || normalized.startsWith("springflyway")
                            || normalized.startsWith("erppostgres") || normalized.startsWith("erpsqlserver")
                            || normalized.equals("springapplicationjson")
                            || normalized.startsWith("springconfig") || normalized.startsWith("springprofiles")) {
                        throw new IllegalStateException("External database or configuration override rejected: " + key);
                    }
                }
            }
            var env = context.getEnvironment();
            String target = env.getProperty("spring.datasource.url");
            if (verifiedTarget == null || !verifiedTarget.equals(target)) {
                throw new IllegalStateException("Unverified effective datasource URL");
            }
        }
    }

    private static String docker(String... args) throws Exception {
        var command = new java.util.ArrayList<String>();
        command.add("docker");
        java.util.Collections.addAll(command, args);
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        if (!process.waitFor(10, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Docker identity check timed out");
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        if (process.exitValue() != 0) {
            throw new IllegalStateException("Docker identity check failed: " + output);
        }
        return output;
    }

    @Test
    void inPlaceUpgradeFromV7PreservesHistoricalOrdersAndGuardsReservationActions() throws Exception {
        // 1. Flyway upgraded in-place from V7 to V8 cleanly.
        assertThat(db.queryForObject("SELECT count(*) FROM erp.flyway_schema_history WHERE success = true AND type = 'SQL'", Integer.class))
                .isEqualTo(8);
        assertThat(db.queryForObject("SELECT version FROM erp.flyway_schema_history ORDER BY installed_rank DESC LIMIT 1", String.class))
                .isEqualTo("8");

        // 2. Historical orders retain NULL ReservationState and historical inventory balance is untouched.
        for (String orderId : new String[] {LEGACY_DRAFT_ORDER, LEGACY_PENDING_ORDER, LEGACY_APPROVED_ORDER, LEGACY_CANCELLED_ORDER}) {
            assertThat(reservationState(orderId)).isNull();
        }
        assertThat(onHand()).isEqualTo(10);
        assertThat(reserved()).isEqualTo(4);

        // 3. Cancelling historical Draft / Pending / Approved orders fails closed with 409 and mutates nothing.
        for (String orderId : new String[] {LEGACY_DRAFT_ORDER, LEGACY_PENDING_ORDER, LEGACY_APPROVED_ORDER}) {
            ResponseEntity<String> resp = post("/api/SalesOrder/" + orderId + "/cancel", null);
            assertThat(resp.getStatusCode().value()).as(resp.getBody()).isEqualTo(409);
            assertThat(resp.getBody()).contains("人工核对");
        }
        assertThat(orderStatus(LEGACY_DRAFT_ORDER)).isEqualTo(0);
        assertThat(orderStatus(LEGACY_PENDING_ORDER)).isEqualTo(1);
        assertThat(orderStatus(LEGACY_APPROVED_ORDER)).isEqualTo(2);
        assertThat(reserved()).isEqualTo(4);

        // 4. Confirming historical Draft / Pending orders fails closed with 400 and writes no reservation or production order.
        for (String orderId : new String[] {LEGACY_DRAFT_ORDER, LEGACY_PENDING_ORDER}) {
            ResponseEntity<String> resp = post("/api/OrderFulfillment/" + orderId + "/confirm", null);
            assertThat(resp.getStatusCode().value()).as(resp.getBody()).isEqualTo(400);
            assertThat(resp.getBody()).contains("订单预留状态异常");
        }
        assertThat(orderStatus(LEGACY_DRAFT_ORDER)).isEqualTo(0);
        assertThat(orderStatus(LEGACY_PENDING_ORDER)).isEqualTo(1);
        assertThat(reserved()).isEqualTo(4);
        assertThat(db.queryForObject("SELECT count(*) FROM erp.\"ProductionOrders\" WHERE \"ProductId\"=?::uuid", Integer.class, LEGACY_PRODUCT)).isZero();

        // 5. Historical Approved confirm and Historical Cancelled cancel remain idempotent and keep legacy stock intact.
        ResponseEntity<String> approvedConfirm = post("/api/OrderFulfillment/" + LEGACY_APPROVED_ORDER + "/confirm", null);
        assertThat(approvedConfirm.getStatusCode().value()).as(approvedConfirm.getBody()).isEqualTo(200);
        assertThat(reservationState(LEGACY_APPROVED_ORDER)).isNull();
        assertThat(reserved()).isEqualTo(4);

        ResponseEntity<String> cancelledCancel = post("/api/SalesOrder/" + LEGACY_CANCELLED_ORDER + "/cancel", null);
        assertThat(cancelledCancel.getStatusCode().value()).as(cancelledCancel.getBody()).isEqualTo(200);
        assertThat(reserved()).isEqualTo(4);

        // 6. Historical Draft order can still move through workflow submit without gaining a fake ReservationState.
        ResponseEntity<String> submitResp = post("/api/SalesOrder/" + LEGACY_DRAFT_ORDER + "/submit", null);
        assertThat(submitResp.getStatusCode().value()).as(submitResp.getBody()).isEqualTo(200);
        assertThat(orderStatus(LEGACY_DRAFT_ORDER)).isEqualTo(1);
        assertThat(reservationState(LEGACY_DRAFT_ORDER)).isNull();

        // 7. New orders created after V8 upgrade start with ReservationState='NONE' and reserve/release cleanly on top of legacy reserved stock.
        String createPayload = """
                {
                  "customerId": "%s",
                  "items": [{"productId": "%s", "quantity": 3, "unitPrice": 10.00}]
                }
                """.formatted(LEGACY_CUSTOMER, LEGACY_PRODUCT);
        ResponseEntity<String> created = post("/api/SalesOrder", createPayload);
        assertThat(created.getStatusCode().value()).as(created.getBody()).isEqualTo(200);
        String newOrderId = JSON.readTree(created.getBody()).path("data").path("id").asText();
        assertThat(newOrderId).isNotBlank();
        assertThat(reservationState(newOrderId)).isEqualTo("NONE");

        ResponseEntity<String> confirmNew = post("/api/OrderFulfillment/" + newOrderId + "/confirm", null);
        assertThat(confirmNew.getStatusCode().value()).as(confirmNew.getBody()).isEqualTo(200);
        assertThat(orderStatus(newOrderId)).isEqualTo(2);
        assertThat(reservationState(newOrderId)).isEqualTo("RESERVED");
        assertThat(reserved()).isEqualTo(7);
        assertThat(db.queryForObject("SELECT coalesce(sum(\"Quantity\"),0) FROM erp.\"SalesOrderReservations\" WHERE \"OrderId\"=?::uuid", Integer.class, newOrderId)).isEqualTo(3);

        ResponseEntity<String> cancelNew = post("/api/SalesOrder/" + newOrderId + "/cancel", null);
        assertThat(cancelNew.getStatusCode().value()).as(cancelNew.getBody()).isEqualTo(200);
        assertThat(orderStatus(newOrderId)).isEqualTo(7);
        assertThat(reservationState(newOrderId)).isEqualTo("NONE");
        assertThat(reserved()).isEqualTo(4);
        assertThat(db.queryForObject("SELECT count(*) FROM erp.\"SalesOrderReservations\" WHERE \"OrderId\"=?::uuid", Integer.class, newOrderId)).isZero();
    }

    private int orderStatus(String orderId) {
        return db.queryForObject("SELECT \"Status\" FROM erp.\"SalesOrders\" WHERE \"Id\"=?::uuid", Integer.class, orderId);
    }

    private String reservationState(String orderId) {
        return db.queryForObject("SELECT \"ReservationState\" FROM erp.\"SalesOrders\" WHERE \"Id\"=?::uuid", String.class, orderId);
    }

    private int onHand() {
        return db.queryForObject("SELECT \"QuantityOnHand\" FROM erp.\"InventoryBalances\" WHERE \"Id\"=?::uuid", Integer.class, LEGACY_BALANCE);
    }

    private int reserved() {
        return db.queryForObject("SELECT \"QuantityReserved\" FROM erp.\"InventoryBalances\" WHERE \"Id\"=?::uuid", Integer.class, LEGACY_BALANCE);
    }

    private ResponseEntity<String> post(String path, String jsonBody) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer("test-issuer").audience("test-audience")
                .expirationTime(Date.from(Instant.now().plusSeconds(3600)))
                .claim(PilotSubject.NAMESPACED_NAME, "upgrade-test").claim("TenantId", TENANT)
                .claim("role", "admin").build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(jwt.serialize());
        if (jsonBody != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(jsonBody, headers), String.class);
    }
}
