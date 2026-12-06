package com.ainativeerp.controller.sales;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.sql.Connection;
import java.util.Locale;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.ainativeerp.security.PilotSubject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Opt-in only: the port, container label and database nonce must all identify the same disposable container. */
@EnabledIfEnvironmentVariable(named = "ERP_RESERVATION_TEST_PORT", matches = "[0-9]{4,5}")
@ContextConfiguration(initializers = SalesReservationPostgresHttpTest.RejectExternalDatabaseConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.profiles.active=postgres,sales-pilot,master-data-pilot",
        "server.address=127.0.0.1",
        "spring.datasource.username=isolated_test",
        "spring.datasource.password=synthetic-local-only",
        "erp.sales-pilot.jwt-secret=synthetic-pilot-jwt-secret-32bytes!",
        "erp.sales-pilot.jwt-issuer=test-issuer",
        "erp.sales-pilot.jwt-audience=test-audience",
        "erp.sales-pilot.allowed-identities=reservation-test@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
})
class SalesReservationPostgresHttpTest {
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String USER = "isolated_test";
    private static final String PASSWORD = "synthetic-local-only";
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
    static void isolatedDatabase(DynamicPropertyRegistry properties) throws Exception {
        String port = System.getenv("ERP_RESERVATION_TEST_PORT");
        String id = System.getenv("ERP_RESERVATION_TEST_CONTAINER");
        String nonce = System.getenv("ERP_RESERVATION_TEST_NONCE");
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
        String url = "jdbc:postgresql://127.0.0.1:" + port + "/isolated_fulfillment";
        try (var connection = DriverManager.getConnection(url + "?connectTimeout=5&socketTimeout=10", USER, PASSWORD);
             var statement = connection.prepareStatement("SELECT nonce FROM public.test_identity WHERE nonce = ?")) {
            statement.setString(1, nonce);
            try (var rows = statement.executeQuery()) {
                if (!rows.next() || !nonce.equals(rows.getString(1)) || rows.next()) {
                    throw new IllegalStateException("Database identity mismatch");
                }
            }
        }
        String target = url + "?currentSchema=erp&ApplicationName=reservation-http-test"
                + "&connectTimeout=5&socketTimeout=20&options=-c%20lock_timeout%3D10000%20-c%20statement_timeout%3D15000";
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

    /** Fail closed before bean creation, including relaxed environment names and SPRING_APPLICATION_JSON. */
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
            // Resolve the dynamic properties before checking every effective connection setting.
            String target = env.getProperty("spring.datasource.url");
            if (verifiedTarget == null || !verifiedTarget.equals(target)) {
                throw new IllegalStateException("Unverified effective datasource URL");
            }
            for (String key : new String[] {"spring.datasource.hikari.jdbc-url", "spring.flyway.url"}) {
                if (!verifiedTarget.equals(env.getProperty(key))) throw new IllegalStateException("Conflicting " + key);
            }
            for (String key : new String[] {"spring.datasource.username", "spring.datasource.hikari.username", "spring.flyway.user"}) {
                if (!USER.equals(env.getProperty(key))) throw new IllegalStateException("Conflicting " + key);
            }
            for (String key : new String[] {"spring.datasource.password", "spring.datasource.hikari.password", "spring.flyway.password"}) {
                if (!PASSWORD.equals(env.getProperty(key))) throw new IllegalStateException("Conflicting " + key);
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
    void confirmationCancellationAndRepeatCancellationCommitExactlyOnce() throws Exception {
        Fixture f = fixture(4, 10);
        assertSuccess(confirm(f.order));
        assertState(f, 2, "RESERVED", 4, 1, 4);
        assertSuccess(cancel(f.order));
        assertState(f, 7, "NONE", 0, 0, 0);
        assertSuccess(cancel(f.order));
        assertState(f, 7, "NONE", 0, 0, 0);
    }

    @Test
    void failureAfterFirstReservationRollsBackAllWrites() throws Exception {
        Fixture f = fixture(2, 10);
        String secondProduct = id();
        String secondBalance = "ffffffff-ffff-ffff-ffff-" + id().substring(24);
        productAndBalance(secondProduct, secondBalance, 10);
        item(f.order, secondProduct, 3);
        // Force a database error after the first balance and reservation have been written.
        db.execute("ALTER TABLE erp.\"SalesOrderReservations\" ADD CONSTRAINT test_fail_second CHECK (\"OrderId\" <> '" + f.order + "'::uuid OR \"Quantity\" <> 3)");
        try {
            ResponseEntity<String> response = confirm(f.order);
            assertThat(response.getStatusCode().value()).isEqualTo(400);
            assertThat(JSON.readTree(response.getBody()).path("success").asBoolean()).isFalse();
            assertThat(response.getBody()).contains("test_fail_second");
            assertState(f, 0, "NONE", 0, 0, 0);
            assertThat(reserved(secondBalance)).isZero();
        } finally {
            db.execute("ALTER TABLE erp.\"SalesOrderReservations\" DROP CONSTRAINT test_fail_second");
        }
    }

    @Test
    void concurrentConfirmationsReserveOnlyOnce() throws Exception {
        Fixture f = fixture(4, 10);
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            var first = pool.submit(() -> { start.await(); return confirm(f.order); });
            var second = pool.submit(() -> { start.await(); return confirm(f.order); });
            start.countDown();
            assertSuccess(first.get(30, TimeUnit.SECONDS));
            assertSuccess(second.get(30, TimeUnit.SECONDS));
        }
        assertState(f, 2, "RESERVED", 4, 1, 4);
    }

    @Test
    void concurrentCancellationsReleaseOnlyOnce() throws Exception {
        Fixture f = fixture(4, 10);
        assertSuccess(confirm(f.order));
        try (var pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            var first = pool.submit(() -> { start.await(); return cancel(f.order); });
            var second = pool.submit(() -> { start.await(); return cancel(f.order); });
            start.countDown();
            assertSuccess(first.get(30, TimeUnit.SECONDS));
            assertSuccess(second.get(30, TimeUnit.SECONDS));
        }
        assertState(f, 7, "NONE", 0, 0, 0);
    }

    @Test
    void differentOrdersCompeteForSameBalanceWithBothUpdatesBlocked() throws Exception {
        Fixture first = fixture(4, 6);
        Fixture second = fixture(4, 6);
        String product = db.queryForObject("SELECT \"ProductId\"::text FROM erp.\"InventoryBalances\" WHERE \"Id\"=?::uuid", String.class, first.balance);
        db.update("UPDATE erp.\"SalesOrderItems\" SET \"ProductId\"=?::uuid WHERE \"SalesOrderId\"=?::uuid", product, second.order);
        try (Connection lock = lockRow("InventoryBalances", first.balance);
             var pool = Executors.newFixedThreadPool(2)) {
            try {
                var a = pool.submit(() -> confirm(first.order));
                var b = pool.submit(() -> confirm(second.order));
                awaitBlocked("UPDATE \"InventoryBalances\"", 2);
                lock.commit();
                var responses = java.util.List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
                assertThat(responses.stream().filter(r -> r.getStatusCode().value() == 200).count()).isEqualTo(1);
                assertThat(responses.stream().filter(r -> r.getStatusCode().value() == 400).count()).isEqualTo(1);
            } finally {
                lock.rollback();
            }
        }
        assertThat(reserved(first.balance)).isEqualTo(4);
        assertThat(db.queryForObject("SELECT count(*) FROM erp.\"SalesOrderReservations\" WHERE \"OrderId\" IN (?::uuid,?::uuid)", Integer.class, first.order, second.order)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM erp.\"SalesOrders\" WHERE \"Id\" IN (?::uuid,?::uuid) AND ((\"Status\"=2 AND \"ReservationState\"='RESERVED') OR (\"Status\"=0 AND \"ReservationState\"='NONE'))", Integer.class, first.order, second.order)).isEqualTo(2);
    }

    @Test
    void confirmationAndCancellationOverlapOnOrderLock() throws Exception {
        Fixture f = fixture(4, 10);
        try (Connection lock = lockRow("SalesOrders", f.order);
             var pool = Executors.newFixedThreadPool(2)) {
            try {
                var confirmation = pool.submit(() -> confirm(f.order));
                var cancellation = pool.submit(() -> cancel(f.order));
                awaitBlocked("FOR UPDATE", 2);
                lock.commit();
                ResponseEntity<String> result = confirmation.get(30, TimeUnit.SECONDS);
                assertThat(result.getStatusCode().value()).isIn(200, 400);
                assertSuccess(cancellation.get(30, TimeUnit.SECONDS));
            } finally {
                lock.rollback();
            }
        }
        assertState(f, 7, "NONE", 0, 0, 0);
    }

    @Test
    void failedSecondReleaseRollsBackFirstRelease() throws Exception {
        Fixture f = fixture(2, 10);
        String product = id(), balance = "ffffffff-ffff-ffff-ffff-" + id().substring(24);
        productAndBalance(product, balance, 10);
        item(f.order, product, 3);
        assertSuccess(confirm(f.order));
        String suffix = id().replace("-", "");
        String sequence = "test_release_sequence_" + suffix;
        String function = "test_release_function_" + suffix;
        String trigger = "test_release_trigger_" + suffix;
        try {
            db.execute("CREATE SEQUENCE erp." + sequence);
            db.execute("""
                    CREATE FUNCTION erp.%s() RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        IF OLD."QuantityReserved" = 3 AND NEW."QuantityReserved" = 0
                           AND (SELECT "QuantityReserved" FROM erp."InventoryBalances" WHERE "Id" = '%s'::uuid) = 0 THEN
                            PERFORM nextval('erp.%s');
                            RAISE EXCEPTION 'synthetic second release failure';
                        END IF;
                        RETURN NEW;
                    END $$
                    """.formatted(function, f.balance, sequence));
            db.execute("CREATE TRIGGER " + trigger + " BEFORE UPDATE ON erp.\"InventoryBalances\" "
                    + "FOR EACH ROW WHEN (OLD.\"Id\" = '" + balance + "'::uuid) EXECUTE FUNCTION erp." + function + "()");
            ResponseEntity<String> response = cancel(f.order);
            assertThat(response.getStatusCode().value()).isEqualTo(500);
            assertThat(JSON.readTree(response.getBody()).path("detail").asText()).isEqualTo("服务器内部错误");
            assertThat(db.queryForObject("SELECT is_called FROM erp." + sequence, Boolean.class)).isTrue();
            assertThat(db.queryForObject("SELECT last_value FROM erp." + sequence, Long.class)).isEqualTo(1L);
            assertState(f, 2, "RESERVED", 2, 2, 5);
            assertThat(reserved(balance)).isEqualTo(3);
        } finally {
            try {
                db.execute("DROP TRIGGER IF EXISTS " + trigger + " ON erp.\"InventoryBalances\"");
            } finally {
                try {
                    db.execute("DROP FUNCTION IF EXISTS erp." + function + "()");
                } finally {
                    db.execute("DROP SEQUENCE IF EXISTS erp." + sequence);
                }
            }
        }
    }

    @Test
    void movementOutflowAndOrderReservationCompeteWithoutOversellingReservedStock() throws Exception {
        String fromWarehouse = warehouse("WH-FROM-" + id().substring(0, 8));
        String toWarehouse = warehouse("WH-TO-" + id().substring(0, 8));
        Fixture f = warehouseFixture(fromWarehouse, 6, 10);
        String product = productOf(f.balance);
        String movement = id();
        db.update("""
                INSERT INTO erp."InventoryMovements" ("Id","CreatedAt","FromWarehouseId","IsDeleted","MovementDate","MovementNo","Operator","Remark","Status","ToWarehouseId")
                VALUES (?::uuid,now(),?::uuid,false,now(),?,'tester','',1,?::uuid)
                """, movement, fromWarehouse, "MV-" + movement.substring(0, 8), toWarehouse);
        db.update("""
                INSERT INTO erp."InventoryMovementItems" ("Id","CreatedAt","IsDeleted","MovementId","ProductId","Quantity")
                VALUES (?::uuid,now(),false,?::uuid,?::uuid,8.00)
                """, id(), movement, product);

        ResponseEntity<String> confirmResp;
        ResponseEntity<String> moveResp;
        try (Connection lock = lockRow("InventoryBalances", f.balance);
             var pool = Executors.newFixedThreadPool(2)) {
            try {
                var confirmTask = pool.submit(() -> confirm(f.order));
                var moveTask = pool.submit(() -> post("/api/InventoryMovement/" + movement + "/complete"));
                awaitBlocked("UPDATE \"InventoryBalances\"", 2);
                lock.commit();
                confirmResp = confirmTask.get(30, TimeUnit.SECONDS);
                moveResp = moveTask.get(30, TimeUnit.SECONDS);
            } finally {
                lock.rollback();
            }
        }

        int confirmStatus = confirmResp.getStatusCode().value();
        int moveStatus = moveResp.getStatusCode().value();
        assertThat(confirmStatus == 200 ^ moveStatus == 200)
                .as("confirm=%s %s, move=%s %s", confirmStatus, confirmResp.getBody(), moveStatus, moveResp.getBody())
                .isTrue();
        int finalOnHand = onHand(f.balance);
        int finalReserved = reserved(f.balance);
        assertThat(finalOnHand).isGreaterThanOrEqualTo(finalReserved);
        assertThat(finalReserved).isGreaterThanOrEqualTo(0);

        if (confirmStatus == 200) {
            assertThat(moveStatus).isEqualTo(409);
            assertState(f, 2, "RESERVED", 6, 1, 6);
            assertThat(finalOnHand).isEqualTo(10);
            assertThat(db.queryForObject("SELECT \"Status\" FROM erp.\"InventoryMovements\" WHERE \"Id\"=?::uuid", Integer.class, movement)).isEqualTo(1);
            assertThat(db.queryForObject("SELECT count(*) FROM erp.\"InventoryBalances\" WHERE \"ProductId\"=?::uuid AND \"WarehouseId\"=?::uuid", Integer.class, product, toWarehouse)).isZero();
        } else {
            assertThat(confirmStatus).isEqualTo(400);
            assertState(f, 0, "NONE", 0, 0, 0);
            assertThat(finalOnHand).isEqualTo(2);
            assertThat(db.queryForObject("SELECT \"Status\" FROM erp.\"InventoryMovements\" WHERE \"Id\"=?::uuid", Integer.class, movement)).isEqualTo(2);
            assertThat(db.queryForObject("SELECT \"QuantityOnHand\" FROM erp.\"InventoryBalances\" WHERE \"ProductId\"=?::uuid AND \"WarehouseId\"=?::uuid", Integer.class, product, toWarehouse)).isEqualTo(8);
        }
    }

    @Test
    void inventoryCountLossAndOrderReservationCompeteWithoutOversellingReservedStock() throws Exception {
        String wh = warehouse("WH-CNT-" + id().substring(0, 8));
        Fixture f = warehouseFixture(wh, 6, 10);
        String product = productOf(f.balance);
        String count = id();
        db.update("""
                INSERT INTO erp."InventoryCounts" ("Id","CountDate","CountNo","CreatedAt","IsDeleted","Operator","Remark","Status","WarehouseId")
                VALUES (?::uuid,now(),?,now(),false,'tester','',2,?::uuid)
                """, count, "CNT-" + count.substring(0, 8), wh);
        db.update("""
                INSERT INTO erp."InventoryCountItems" ("Id","ActualQuantity","BookQuantity","CountId","CreatedAt","Difference","IsDeleted","ProductId","Remark")
                VALUES (?::uuid,2.00,10.00,?::uuid,now(),-8.00,false,?::uuid,'')
                """, id(), count, product);

        ResponseEntity<String> confirmResp;
        ResponseEntity<String> countResp;
        try (Connection lock = lockRow("InventoryBalances", f.balance);
             var pool = Executors.newFixedThreadPool(2)) {
            try {
                var confirmTask = pool.submit(() -> confirm(f.order));
                var countTask = pool.submit(() -> post("/api/InventoryCount/" + count + "/approve"));
                awaitBlocked("UPDATE \"InventoryBalances\"", 2);
                lock.commit();
                confirmResp = confirmTask.get(30, TimeUnit.SECONDS);
                countResp = countTask.get(30, TimeUnit.SECONDS);
            } finally {
                lock.rollback();
            }
        }

        int confirmStatus = confirmResp.getStatusCode().value();
        int countStatus = countResp.getStatusCode().value();
        assertThat(confirmStatus == 200 ^ countStatus == 200)
                .as("confirm=%s %s, count=%s %s", confirmStatus, confirmResp.getBody(), countStatus, countResp.getBody())
                .isTrue();
        int finalOnHand = onHand(f.balance);
        int finalReserved = reserved(f.balance);
        assertThat(finalOnHand).isGreaterThanOrEqualTo(finalReserved);
        assertThat(finalReserved).isGreaterThanOrEqualTo(0);

        if (confirmStatus == 200) {
            assertThat(countStatus).isEqualTo(409);
            assertState(f, 2, "RESERVED", 6, 1, 6);
            assertThat(finalOnHand).isEqualTo(10);
            assertThat(db.queryForObject("SELECT \"Status\" FROM erp.\"InventoryCounts\" WHERE \"Id\"=?::uuid", Integer.class, count)).isEqualTo(2);
        } else {
            assertThat(confirmStatus).isEqualTo(400);
            assertState(f, 0, "NONE", 0, 0, 0);
            assertThat(finalOnHand).isEqualTo(2);
            assertThat(db.queryForObject("SELECT \"Status\" FROM erp.\"InventoryCounts\" WHERE \"Id\"=?::uuid", Integer.class, count)).isEqualTo(3);
        }
    }

    @Test
    void purchaseReceiptInflowAndOrderReservationOverlapAndBothCommit() throws Exception {
        String whCode = "WH-PR-" + id().substring(0, 8);
        String wh = warehouse(whCode);
        Fixture f = warehouseFixture(wh, 4, 4);
        String product = productOf(f.balance);
        String supplier = id(), po = id(), poItem = id(), receipt = id();
        db.update("""
                INSERT INTO erp."Suppliers" ("Id","Address","BankAccount","BankName","ContactEmail","ContactPerson","ContactPhone","CreatedAt","CreditLimit","IsDeleted","Level","PaymentTerms","Status","SupplierCode","SupplierName","TaxNumber")
                VALUES (?::uuid,'','','','','','',now(),0,false,0,0,0,?,'SyntheticSupplier','')
                """, supplier, "SUP-" + supplier.substring(0, 8));
        db.update("""
                INSERT INTO erp."PurchaseOrders" ("Id","CreatedAt","Currency","DiscountAmount","FinalAmount","IsDeleted","OrderDate","OrderNo","Remark","Status","SupplierId","TaxAmount","TotalAmount")
                VALUES (?::uuid,now(),'CNY',0,60,false,now(),?,'',2,?::uuid,0,60)
                """, po, "PO-" + po.substring(0, 8), supplier);
        db.update("""
                INSERT INTO erp."PurchaseOrderItems" ("Id","CreatedAt","IsDeleted","LineAmount","ProductId","PurchaseOrderId","Quantity","ReceivedQuantity","Remark","TaxRate","UnitPrice")
                VALUES (?::uuid,now(),false,60,?::uuid,?::uuid,6.00,0.00,'',0,10)
                """, poItem, product, po);
        db.update("""
                INSERT INTO erp."PurchaseReceipts" ("Id","CreatedAt","IsDeleted","Operator","PurchaseOrderId","ReceiptDate","ReceiptNo","Remark","Status","WarehouseCode")
                VALUES (?::uuid,now(),false,'tester',?::uuid,now(),?,'',0,?)
                """, receipt, po, "RCV-" + receipt.substring(0, 8), whCode);
        db.update("""
                INSERT INTO erp."PurchaseReceiptItems" ("Id","BatchNo","CreatedAt","DefectiveQuantity","IsDeleted","ProductId","PurchaseOrderItemId","QualifiedQuantity","Quantity","ReceiptId")
                VALUES (?::uuid,'B1',now(),0,false,?::uuid,?::uuid,6.00,6.00,?::uuid)
                """, id(), product, poItem, receipt);

        try (Connection lock = lockRow("InventoryBalances", f.balance);
             var pool = Executors.newFixedThreadPool(2)) {
            try {
                var confirmTask = pool.submit(() -> confirm(f.order));
                var receiptTask = pool.submit(() -> post("/api/PurchaseReceipt/" + receipt + "/complete"));
                awaitBlocked("UPDATE \"InventoryBalances\"", 2);
                lock.commit();
                assertSuccess(confirmTask.get(30, TimeUnit.SECONDS));
                assertSuccess(receiptTask.get(30, TimeUnit.SECONDS));
            } finally {
                lock.rollback();
            }
        }

        assertState(f, 2, "RESERVED", 4, 1, 4);
        assertThat(onHand(f.balance)).isEqualTo(10);
        assertThat(db.queryForObject("SELECT \"Status\" FROM erp.\"PurchaseReceipts\" WHERE \"Id\"=?::uuid", Integer.class, receipt)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM erp.\"InventoryTransactions\" WHERE \"ProductId\"=?::uuid AND \"ReferenceType\"='PurchaseReceipt'", Integer.class, product)).isEqualTo(1);
    }

    private Connection lockRow(String table, String id) throws Exception {
        Connection connection = db.getDataSource().getConnection();
        connection.setAutoCommit(false);
        try (var statement = connection.prepareStatement("SELECT 1 FROM erp.\"" + table + "\" WHERE \"Id\"=?::uuid FOR UPDATE")) {
            statement.setString(1, id);
            statement.executeQuery().close();
        } catch (Exception ex) {
            connection.close();
            throw ex;
        }
        return connection;
    }

    private void awaitBlocked(String sqlFragment, int count) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            Integer waiting = db.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE application_name='reservation-http-test' AND wait_event_type='Lock' AND position(? in query)>0", Integer.class, sqlFragment);
            if (waiting != null && waiting >= count) return;
            Thread.sleep(25);
        }
        throw new AssertionError("Timed out waiting for " + count + " blocked database requests: " + sqlFragment);
    }

    private Fixture fixture(int quantity, int onHand) {
        String order = id(), product = id(), customer = id(), balance = "00000000-0000-0000-0000-" + id().substring(24);
        productAndBalance(product, balance, onHand);
        db.update("""
                INSERT INTO erp."Customers" ("Id","CreatedAt","CreditLimit","CurrentBalance","CustomerCode","CustomerName","IsDeleted","Level","Status","TenantId")
                VALUES (?::uuid,now(),0,0,?,'Synthetic',false,0,0,?::uuid)
                """, customer, customer, TENANT);
        db.update("""
                INSERT INTO erp."SalesOrders" ("Id","CreatedAt","CustomerId","DiscountAmount","GrossMargin","IsDeleted","NetAmount","OrderDate","OrderNumber","Status","TaxAmount","TenantId","TotalAmount","ReservationState")
                VALUES (?::uuid,now(),?::uuid,0,0,false,0,now(),?,0,0,?::uuid,0,'NONE')
                """, order, customer, order, TENANT);
        item(order, product, quantity);
        return new Fixture(order, balance);
    }

    private void productAndBalance(String product, String balance, int onHand) {
        db.update("""
                INSERT INTO erp."Products" ("Id","CostPrice","CreatedAt","IsActive","IsDeleted","LeadTimeDays","MinPrice","ProductCode","ProductName","SafetyStockLevel","StandardPrice","TenantId","Weight")
                VALUES (?::uuid,1,now(),true,false,0,0,?,'Synthetic',0,1,?::uuid,0)
                """, product, product, TENANT);
        db.update("""
                INSERT INTO erp."InventoryBalances" ("Id","CreatedAt","IsDeleted","LastUpdated","ProductId","QuantityOnHand","QuantityReserved","TenantId")
                VALUES (?::uuid,now(),false,now(),?::uuid,?,0,?::uuid)
                """, balance, product, onHand, TENANT);
    }

    private void item(String order, String product, int quantity) {
        db.update("""
                INSERT INTO erp."SalesOrderItems" ("Id","CostPrice","CreatedAt","Discount","GrossMargin","IsDeleted","LineTotal","ProductId","Quantity","SalesOrderId","TenantId","UnitPrice")
                VALUES (?::uuid,0,now(),0,0,false,0,?::uuid,?,?::uuid,?::uuid,0)
                """, id(), product, quantity, order, TENANT);
    }

    private void assertState(Fixture f, int status, String marker, int reserved, int records, int quantity) {
        var row = db.queryForMap("SELECT \"Status\", \"ReservationState\" FROM erp.\"SalesOrders\" WHERE \"Id\"=?::uuid", f.order);
        assertThat(row.get("Status")).isEqualTo(status);
        assertThat(row.get("ReservationState")).isEqualTo(marker);
        assertThat(reserved(f.balance)).isEqualTo(reserved);
        var receipt = db.queryForMap("SELECT count(*) AS count, coalesce(sum(\"Quantity\"),0) AS quantity FROM erp.\"SalesOrderReservations\" WHERE \"OrderId\"=?::uuid AND \"TenantId\"=?::uuid", f.order, TENANT);
        assertThat(((Number) receipt.get("count")).intValue()).isEqualTo(records);
        assertThat(((Number) receipt.get("quantity")).intValue()).isEqualTo(quantity);
    }

    private Fixture warehouseFixture(String warehouseId, int quantity, int onHand) {
        String order = id(), product = id(), customer = id(), balance = "00000000-0000-0000-0000-" + id().substring(24);
        db.update("""
                INSERT INTO erp."Products" ("Id","CostPrice","CreatedAt","IsActive","IsDeleted","LeadTimeDays","MinPrice","ProductCode","ProductName","SafetyStockLevel","StandardPrice","TenantId","Weight")
                VALUES (?::uuid,1,now(),true,false,0,0,?,'Synthetic',0,1,?::uuid,0)
                """, product, product, TENANT);
        db.update("""
                INSERT INTO erp."InventoryBalances" ("Id","CreatedAt","IsDeleted","LastUpdated","ProductId","QuantityOnHand","QuantityReserved","TenantId","WarehouseId")
                VALUES (?::uuid,now(),false,now(),?::uuid,?,0,'00000000-0000-0000-0000-000000000000'::uuid,?::uuid)
                """, balance, product, onHand, warehouseId);
        db.update("""
                INSERT INTO erp."Customers" ("Id","CreatedAt","CreditLimit","CurrentBalance","CustomerCode","CustomerName","IsDeleted","Level","Status","TenantId")
                VALUES (?::uuid,now(),0,0,?,'Synthetic',false,0,0,?::uuid)
                """, customer, customer, TENANT);
        db.update("""
                INSERT INTO erp."SalesOrders" ("Id","CreatedAt","CustomerId","DiscountAmount","GrossMargin","IsDeleted","NetAmount","OrderDate","OrderNumber","Status","TaxAmount","TenantId","TotalAmount","ReservationState")
                VALUES (?::uuid,now(),?::uuid,0,0,false,0,now(),?,0,0,?::uuid,0,'NONE')
                """, order, customer, order, TENANT);
        item(order, product, quantity);
        return new Fixture(order, balance);
    }

    private String warehouse(String code) {
        String wh = id();
        db.update("""
                INSERT INTO erp."Warehouses" ("Id","Address","CreatedAt","IsActive","IsDeleted","Manager","Phone","Type","WarehouseCode","WarehouseName")
                VALUES (?::uuid,'',now(),true,false,'','',0,?,?)
                """, wh, code, code);
        return wh;
    }

    private String productOf(String balance) {
        return db.queryForObject("SELECT \"ProductId\"::text FROM erp.\"InventoryBalances\" WHERE \"Id\"=?::uuid", String.class, balance);
    }

    private int onHand(String balance) {
        return db.queryForObject("SELECT \"QuantityOnHand\" FROM erp.\"InventoryBalances\" WHERE \"Id\"=?::uuid", Integer.class, balance);
    }

    private int reserved(String balance) {
        return db.queryForObject("SELECT \"QuantityReserved\" FROM erp.\"InventoryBalances\" WHERE \"Id\"=?::uuid", Integer.class, balance);
    }

    private ResponseEntity<String> confirm(String order) throws Exception {
        return post("/api/OrderFulfillment/" + order + "/confirm");
    }

    private ResponseEntity<String> cancel(String order) throws Exception {
        return post("/api/SalesOrder/" + order + "/cancel");
    }

    private ResponseEntity<String> post(String path) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer("test-issuer").audience("test-audience")
                .expirationTime(Date.from(Instant.now().plusSeconds(3600)))
                .claim(PilotSubject.NAMESPACED_NAME, "reservation-test").claim("TenantId", TENANT)
                .claim("role", "admin").build();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(jwt.serialize());
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(headers), String.class);
    }

    private static void assertSuccess(ResponseEntity<String> response) throws Exception {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(200);
        JsonNode body = JSON.readTree(response.getBody());
        assertThat(body.path("success").asBoolean()).as(response.getBody()).isTrue();
    }

    private static String id() { return UUID.randomUUID().toString(); }
    private record Fixture(String order, String balance) { }
}
