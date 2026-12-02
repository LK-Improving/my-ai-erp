package com.ainativeerp.controller.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;

import javax.sql.DataSource;

import com.ainativeerp.mapper.masterdata.CustomerMapper;
import com.ainativeerp.mapper.masterdata.DepartmentMapper;
import com.ainativeerp.mapper.masterdata.ProductMapper;
import com.ainativeerp.mapper.masterdata.SupplierMapper;
import com.ainativeerp.mapper.masterdata.WarehouseMapper;
import com.ainativeerp.model.masterdata.entity.CustomerRow;
import com.ainativeerp.model.masterdata.entity.DepartmentRow;
import com.ainativeerp.model.masterdata.entity.EmployeeRow;
import com.ainativeerp.model.masterdata.entity.ProductRow;
import com.ainativeerp.model.masterdata.entity.SupplierRow;
import com.ainativeerp.model.masterdata.entity.WarehouseRow;
import com.ainativeerp.security.PilotSubject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.profiles.active=postgres,sales-pilot,master-data-pilot",
        "spring.flyway.enabled=false",
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/erp?connectTimeout=1",
        "spring.datasource.username=skeleton",
        "spring.datasource.password=skeleton",
        "erp.sales-pilot.jwt-secret=synthetic-pilot-jwt-secret-32bytes!",
        "erp.sales-pilot.jwt-issuer=test-issuer",
        "erp.sales-pilot.jwt-audience=test-audience",
        "erp.sales-pilot.allowed-identities=pilot.user@demo-tenant"
})
class MasterDataEndpointTest {

    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final String ISSUER = "test-issuer";
    private static final String AUDIENCE = "test-audience";
    private static final String USER = "pilot.user";
    private static final String TENANT = "demo-tenant";
    private static final String CUSTOMER_ID = "11111111-1111-1111-1111-111111111111";
    private static final String PRODUCT_ID = "22222222-2222-2222-2222-222222222222";
    private static final String SUPPLIER_ID = "33333333-3333-3333-3333-333333333333";
    private static final String WAREHOUSE_ID = "44444444-4444-4444-4444-444444444444";
    private static final String DEPARTMENT_ID = "55555555-5555-5555-5555-555555555555";
    private static final String PARENT_ID = "66666666-6666-6666-6666-666666666666";
    private static final String CHILD_ID = "77777777-7777-7777-7777-777777777777";
    private static final String EMPLOYEE_ID = "88888888-8888-8888-8888-888888888888";

    @Autowired
    private TestRestTemplate rest;

    @MockitoBean
    private CustomerMapper customerMapper;

    @MockitoBean
    private ProductMapper productMapper;

    @MockitoBean
    private SupplierMapper supplierMapper;

    @MockitoBean
    private WarehouseMapper warehouseMapper;

    @MockitoBean
    private DepartmentMapper departmentMapper;

    @MockitoBean
    private DataSource dataSource;

    @BeforeEach
    void resetCalls() {
        reset(customerMapper, productMapper, supplierMapper, warehouseMapper, departmentMapper, dataSource);
    }

    @Test
    void customersReturnsBareArrayAndFiltersSoftDeleted() throws Exception {
        assertPilotProfile(MasterDataController.class);
        assertPilotProfile(CustomerMapper.class);
        String customerSql = sql(CustomerMapper.class, "selectPage", String.class, long.class, int.class);
        assertThat(customerSql).contains("\"IsDeleted\" = FALSE").contains("\"CustomerName\" LIKE").contains("ORDER BY (SELECT 1)");
        assertThat(customerSql).doesNotContain("TenantId");

        when(customerMapper.selectPage(eq("%Bei\\_Jing%"), eq(10L), eq(10))).thenReturn(List.of(customer(0, 0)));
        allowConnection();

        ResponseEntity<String> response = exchange(
                MasterDataPaths.CUSTOMER + "?keyword=Bei_Jing&pageIndex=2&pageSize=10", approvedToken());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertJsonUtf8(response);
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertThat(json.isArray()).isTrue();
        assertThat(json).hasSize(1);
        JsonNode row = json.get(0);
        assertThat(row.fieldNames()).toIterable().containsExactly(
                "id", "customerCode", "customerName", "contactPerson", "contactPhone", "contactEmail", "level", "status");
        assertThat(row.get("id").asText()).isEqualTo(CUSTOMER_ID);
        assertThat(row.get("level").isTextual()).isTrue();
        assertThat(row.get("level").asText()).isEqualTo("VIP");
        assertThat(row.get("status").asText()).isEqualTo("Active");
        assertThat(row.get("contactEmail").isNull()).isTrue();
        verify(customerMapper).selectPage("%Bei\\_Jing%", 10L, 10);
        verify(dataSource, atLeastOnce()).getConnection();
        verifyNoInteractions(productMapper, supplierMapper, warehouseMapper, departmentMapper);
    }

    @Test
    void customersMapUnknownLevelToDecimalString() throws Exception {
        when(customerMapper.selectPage(isNull(), eq(0L), eq(50))).thenReturn(List.of(customer(9, -1)));
        allowConnection();

        ResponseEntity<String> response = exchange(MasterDataPaths.CUSTOMER, approvedToken());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode row = new ObjectMapper().readTree(response.getBody()).get(0);
        assertThat(row.get("level").asText()).isEqualTo("9");
        assertThat(row.get("status").asText()).isEqualTo("-1");
        assertThat(response.getBody()).contains("\"level\":\"9\"").contains("\"status\":\"-1\"");
        verify(customerMapper).selectPage(null, 0L, 50);
    }

    @Test
    void productsReturnNumericPricesAndIgnorePaging() throws Exception {
        assertPilotProfile(ProductMapper.class);
        String productSql = sql(ProductMapper.class, "selectList", String.class);
        assertThat(productSql).contains("\"IsDeleted\" = FALSE").contains("LIMIT 200").contains("ORDER BY \"ProductName\"");
        assertThat(productSql).contains("\"ProductName\" LIKE").contains("\"ProductCode\" LIKE");
        assertThat(productSql).doesNotContain("SafetyStockLevel").doesNotContain("TenantId").doesNotContain("OFFSET");
        assertThat(productSql).doesNotContain("IsActive =");

        when(productMapper.selectList("%Bo\\_lt%")).thenReturn(List.of(product()));
        allowConnection();

        ResponseEntity<String> response = exchange(
                MasterDataPaths.PRODUCT + "?keyword=Bo_lt&pageIndex=9&pageSize=abc", approvedToken());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertThat(json.isArray()).isTrue();
        JsonNode row = json.get(0);
        assertThat(row.fieldNames()).toIterable().containsExactly(
                "id", "productCode", "productName", "category", "unit", "standardPrice", "costPrice", "isActive");
        assertThat(row.get("standardPrice").isNumber()).isTrue();
        assertThat(row.get("standardPrice").isTextual()).isFalse();
        assertThat(row.get("costPrice").isNumber()).isTrue();
        assertThat(row.get("isActive").isBoolean()).isTrue();
        assertThat(row.has("safetyStockLevel")).isFalse();
        assertThat(response.getBody()).contains("\"standardPrice\":9999999999999999.99");
        assertThat(response.getBody()).contains("\"costPrice\":1.239");
        assertThat(response.getBody()).doesNotContain("\"standardPrice\":\"");
        assertThat(response.getBody()).doesNotContain("\"costPrice\":\"");
        verify(productMapper).selectList("%Bo\\_lt%");
    }

    @Test
    void suppliersReturnPageAndNumericEnums() throws Exception {
        assertPilotProfile(SupplierMapper.class);
        assertThat(sql(SupplierMapper.class, "count", String.class, Integer.class, Integer.class))
                .contains("\"IsDeleted\" = FALSE").doesNotContain("TenantId");
        String pageSql = sql(SupplierMapper.class, "selectPage", String.class, Integer.class, Integer.class, long.class, int.class);
        assertThat(pageSql).contains("\"IsDeleted\" = FALSE").contains("ORDER BY \"CreatedAt\" DESC").doesNotContain("TenantId");
        assertThat(sql(SupplierMapper.class, "selectById", String.class)).contains("\"IsDeleted\" = FALSE");
        assertThat(sql(SupplierMapper.class, "selectByCode", String.class)).contains("\"IsDeleted\" = FALSE");

        when(supplierMapper.count("%ab%", 1, 0)).thenReturn(11L);
        when(supplierMapper.selectPage("%ab%", 1, 0, 5L, 5)).thenReturn(List.of(supplier()));
        when(supplierMapper.selectById(SUPPLIER_ID)).thenReturn(supplier());
        when(supplierMapper.selectByCode("SUP-1")).thenReturn(supplier());
        allowConnection();

        ResponseEntity<String> response = exchange(
                MasterDataPaths.SUPPLIER + "?keyword=ab&level=1&status=0&pageIndex=2&pageSize=5", approvedToken());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertThat(json.fieldNames()).toIterable().containsExactly(
                "success", "items", "total", "pageIndex", "pageSize", "totalPages");
        assertThat(json.get("success").asBoolean()).isTrue();
        assertThat(json.get("total").asInt()).isEqualTo(11);
        assertThat(json.get("pageIndex").asInt()).isEqualTo(2);
        assertThat(json.get("pageSize").asInt()).isEqualTo(5);
        assertThat(json.get("totalPages").asInt()).isEqualTo(3);
        JsonNode item = json.get("items").get(0);
        assertThat(item.get("level").isNumber()).isTrue();
        assertThat(item.get("level").asInt()).isEqualTo(1);
        assertThat(item.get("status").isNumber()).isTrue();
        assertThat(item.get("status").asInt()).isEqualTo(2);
        assertThat(item.get("creditLimit").isNumber()).isTrue();
        assertThat(item.has("purchaseOrders")).isFalse();
        assertThat(item.has("contacts")).isFalse();
        assertThat(response.getBody()).contains("\"creditLimit\":1000.50").contains("\"level\":1").contains("\"status\":2");
        assertThat(response.getBody()).doesNotContain("\"creditLimit\":\"");
        assertThat(response.getBody()).doesNotContain("\"level\":\"Preferred\"");

        ResponseEntity<String> byId = exchange(MasterDataPaths.SUPPLIER + "/" + SUPPLIER_ID, approvedToken());
        JsonNode idJson = new ObjectMapper().readTree(byId.getBody());
        assertThat(byId.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(idJson.fieldNames()).toIterable().containsExactly("success", "data", "message", "errorCode");
        assertThat(idJson.get("success").asBoolean()).isTrue();
        assertThat(idJson.get("message").isNull()).isTrue();
        assertThat(idJson.get("errorCode").isNull()).isTrue();
        assertThat(idJson.get("data").get("supplierCode").asText()).isEqualTo("SUP-1");

        ResponseEntity<String> byCode = exchange(MasterDataPaths.SUPPLIER + "/code/SUP-1", approvedToken());
        assertThat(byCode.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(new ObjectMapper().readTree(byCode.getBody()).get("data").get("id").asText()).isEqualTo(SUPPLIER_ID);
        verify(supplierMapper).count("%ab%", 1, 0);
        verify(supplierMapper).selectPage("%ab%", 1, 0, 5L, 5);
        verify(supplierMapper).selectById(SUPPLIER_ID);
        verify(supplierMapper).selectByCode("SUP-1");
    }

    @Test
    void warehousesReturnPageAndNumericType() throws Exception {
        assertPilotProfile(WarehouseMapper.class);
        String pageSql = sql(WarehouseMapper.class, "selectPage", String.class, Integer.class, Boolean.class, long.class, int.class);
        assertThat(pageSql).contains("\"IsDeleted\" = FALSE").contains("ORDER BY \"CreatedAt\" DESC").doesNotContain("TenantId");
        assertThat(sql(WarehouseMapper.class, "count", String.class, Integer.class, Boolean.class)).contains("\"IsDeleted\" = FALSE");
        assertThat(sql(WarehouseMapper.class, "selectById", String.class)).contains("\"IsDeleted\" = FALSE");

        when(warehouseMapper.count("%Main\\_1%", 3, true)).thenReturn(9L);
        when(warehouseMapper.selectPage("%Main\\_1%", 3, true, 0L, 4)).thenReturn(List.of(warehouse()));
        when(warehouseMapper.selectById(WAREHOUSE_ID)).thenReturn(warehouse());
        allowConnection();

        ResponseEntity<String> response = exchange(
                MasterDataPaths.WAREHOUSE + "?keyword=Main_1&type=3&isActive=true&pageSize=4", approvedToken());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isTrue();
        assertThat(json.get("totalPages").asInt()).isEqualTo(3);
        assertThat(json.get("pageIndex").asInt()).isEqualTo(1);
        assertThat(json.get("pageSize").asInt()).isEqualTo(4);
        JsonNode item = json.get("items").get(0);
        assertThat(item.get("type").isNumber()).isTrue();
        assertThat(item.get("type").asInt()).isEqualTo(3);
        assertThat(item.get("isActive").isBoolean()).isTrue();
        assertThat(item.get("isActive").asBoolean()).isTrue();
        assertThat(item.has("zones")).isFalse();
        assertThat(response.getBody()).contains("\"type\":3");

        ResponseEntity<String> byId = exchange(MasterDataPaths.WAREHOUSE + "/" + WAREHOUSE_ID, approvedToken());
        assertThat(byId.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(new ObjectMapper().readTree(byId.getBody()).get("data").get("warehouseCode").asText()).isEqualTo("WH-1");
        verify(warehouseMapper).selectById(WAREHOUSE_ID);
    }

    @Test
    void departmentsReturnPageWithoutSoftDeleteFilter() throws Exception {
        assertPilotProfile(DepartmentMapper.class);
        String listSql = sql(DepartmentMapper.class, "selectPage", String.class, Boolean.class, long.class, int.class);
        String countSql = sql(DepartmentMapper.class, "count", String.class, Boolean.class);
        assertThat(listSql).doesNotContain("\"IsDeleted\" = FALSE").doesNotContain("TenantId");
        assertThat(listSql).contains("ORDER BY \"Level\", \"DepartmentCode\"").contains("\"IsDeleted\" AS isDeleted");
        assertThat(countSql).doesNotContain("\"IsDeleted\" = FALSE");
        assertThat(sql(DepartmentMapper.class, "selectById", String.class)).doesNotContain("\"IsDeleted\" = FALSE");
        assertThat(sql(DepartmentMapper.class, "selectChildren", String.class)).doesNotContain("\"IsDeleted\" = FALSE");
        String employees = sql(DepartmentMapper.class, "selectEmployees", String.class);
        assertThat(employees).contains("\"IsDeleted\" = FALSE").doesNotContain("BaseSalary").doesNotContain("IdCard");

        when(departmentMapper.count(PARENT_ID, false)).thenReturn(1L);
        when(departmentMapper.selectPage(PARENT_ID, false, 0L, 20)).thenReturn(List.of(department(DEPARTMENT_ID, PARENT_ID, true)));
        allowConnection();

        ResponseEntity<String> response = exchange(
                MasterDataPaths.DEPARTMENT + "?keyword=ignored&parentDepartmentId=" + PARENT_ID + "&isActive=false",
                approvedToken());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertThat(json.fieldNames()).toIterable().containsExactly(
                "success", "items", "total", "pageIndex", "pageSize", "totalPages");
        JsonNode item = json.get("items").get(0);
        assertThat(item.get("isDeleted").asBoolean()).isTrue();
        assertThat(item.has("children")).isFalse();
        assertThat(item.has("employees")).isFalse();
        assertThat(item.has("parentDepartment")).isFalse();
        assertThat(json.get("pageSize").asInt()).isEqualTo(20);
        verify(departmentMapper).count(PARENT_ID, false);
        verify(departmentMapper).selectPage(PARENT_ID, false, 0L, 20);
        verify(departmentMapper, never()).selectChildren(any());
        verify(departmentMapper, never()).selectEmployees(any());
    }

    @Test
    void departmentByIdReturnsScalarsParentChildrenAndEmployees() throws Exception {
        DepartmentRow parent = department(PARENT_ID, null, false);
        DepartmentRow child = department(CHILD_ID, DEPARTMENT_ID, false);
        when(departmentMapper.selectById(DEPARTMENT_ID)).thenReturn(department(DEPARTMENT_ID, PARENT_ID, false));
        when(departmentMapper.selectById(PARENT_ID)).thenReturn(parent);
        when(departmentMapper.selectChildren(DEPARTMENT_ID)).thenReturn(List.of(child));
        when(departmentMapper.selectEmployees(DEPARTMENT_ID)).thenReturn(List.of(employee()));
        allowConnection();

        ResponseEntity<String> response = exchange(MasterDataPaths.DEPARTMENT + "/" + DEPARTMENT_ID, approvedToken());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertThat(json.get("message").isNull()).isTrue();
        assertThat(json.get("errorCode").isNull()).isTrue();
        JsonNode data = json.get("data");
        assertThat(data.get("departmentCode").asText()).isEqualTo("D-" + DEPARTMENT_ID.substring(0, 4));
        JsonNode parentJson = data.get("parentDepartment");
        assertThat(parentJson.get("id").asText()).isEqualTo(PARENT_ID);
        assertThat(parentJson.has("children")).isFalse();
        assertThat(parentJson.has("employees")).isFalse();
        assertThat(parentJson.has("parentDepartment")).isFalse();
        JsonNode childJson = data.get("children").get(0);
        assertThat(childJson.get("id").asText()).isEqualTo(CHILD_ID);
        assertThat(childJson.has("children")).isFalse();
        assertThat(childJson.has("employees")).isFalse();
        JsonNode employeeJson = data.get("employees").get(0);
        assertThat(employeeJson.fieldNames()).toIterable().containsExactly(
                "id", "employeeCode", "name", "departmentId", "isDeleted");
        assertThat(employeeJson.get("isDeleted").isBoolean()).isTrue();
        assertThat(employeeJson.has("baseSalary")).isFalse();
        assertThat(employeeJson.has("phone")).isFalse();
        verify(departmentMapper).selectChildren(DEPARTMENT_ID);
        verify(departmentMapper).selectEmployees(DEPARTMENT_ID);
    }

    @Test
    void missingRowsAreNotFoundAndIllegalGuidsDoNotQuery() throws Exception {
        assertFail(exchange(MasterDataPaths.SUPPLIER + "/not-a-guid", approvedToken()), 404, "供应商 not-a-guid 不存在", "NOT_FOUND");
        assertFail(exchange(MasterDataPaths.WAREHOUSE + "/not-a-guid", approvedToken()), 404, "仓库 not-a-guid 不存在", "NOT_FOUND");
        assertFail(exchange(MasterDataPaths.DEPARTMENT + "/not-a-guid", approvedToken()), 404, "部门 not-a-guid 不存在", "NOT_FOUND");
        verifyNoInteractions(customerMapper, productMapper, supplierMapper, warehouseMapper, departmentMapper);
        verify(dataSource, never()).getConnection();

        allowConnection();
        when(supplierMapper.selectById(SUPPLIER_ID)).thenReturn(null);
        when(supplierMapper.selectByCode("SUP-9")).thenReturn(null);
        when(warehouseMapper.selectById(WAREHOUSE_ID)).thenReturn(null);
        when(departmentMapper.selectById(DEPARTMENT_ID)).thenReturn(null);

        assertFail(exchange(MasterDataPaths.SUPPLIER + "/" + SUPPLIER_ID, approvedToken()), 404, "供应商 " + SUPPLIER_ID + " 不存在", "NOT_FOUND");
        assertFail(exchange(MasterDataPaths.SUPPLIER + "/code/SUP-9", approvedToken()), 404, "供应商 SUP-9 不存在", "NOT_FOUND");
        assertFail(exchange(MasterDataPaths.WAREHOUSE + "/" + WAREHOUSE_ID, approvedToken()), 404, "仓库 " + WAREHOUSE_ID + " 不存在", "NOT_FOUND");
        assertFail(exchange(MasterDataPaths.DEPARTMENT + "/" + DEPARTMENT_ID, approvedToken()), 404, "部门 " + DEPARTMENT_ID + " 不存在", "NOT_FOUND");
        verify(supplierMapper).selectById(SUPPLIER_ID);
        verify(supplierMapper).selectByCode("SUP-9");
        verify(warehouseMapper).selectById(WAREHOUSE_ID);
        verify(departmentMapper).selectById(DEPARTMENT_ID);
        verify(departmentMapper, never()).selectChildren(any());
        verify(departmentMapper, never()).selectEmployees(any());
    }

    @Test
    void badPageSizeDoesNotQuery() throws Exception {
        assertFail(exchange(MasterDataPaths.CUSTOMER + "?pageSize=0", approvedToken()), 400, "pageSize 必须大于 0", "BAD_REQUEST");
        assertFail(exchange(MasterDataPaths.SUPPLIER + "?pageSize=0", approvedToken()), 400, "pageSize 必须大于 0", "BAD_REQUEST");
        assertFail(exchange(MasterDataPaths.WAREHOUSE + "?pageSize=-1", approvedToken()), 400, "pageSize 必须大于 0", "BAD_REQUEST");
        assertFail(exchange(MasterDataPaths.DEPARTMENT + "?pageSize=abc", approvedToken()), 400, "pageSize 必须大于 0", "BAD_REQUEST");
        assertFail(exchange(MasterDataPaths.SUPPLIER + "?pageIndex=0", approvedToken()), 400, "pageIndex 必须大于 0", "BAD_REQUEST");
        assertFail(exchange(MasterDataPaths.DEPARTMENT + "?parentDepartmentId=nope", approvedToken()), 400, "parentDepartmentId 无效", "BAD_REQUEST");
        assertFail(exchange(MasterDataPaths.SUPPLIER + "?level=Gold", approvedToken()), 400, "level 无效", "BAD_REQUEST");
        assertFail(exchange(MasterDataPaths.WAREHOUSE + "?isActive=yes", approvedToken()), 400, "isActive 无效", "BAD_REQUEST");
        verifyNoInteractions(customerMapper, productMapper, supplierMapper, warehouseMapper, departmentMapper);
        verify(dataSource, never()).getConnection();
    }

    @Test
    void outsiderIsForbiddenWithoutQuery() throws Exception {
        String[] paths = {
                MasterDataPaths.CUSTOMER,
                MasterDataPaths.PRODUCT,
                MasterDataPaths.SUPPLIER + "?pageSize=0",
                MasterDataPaths.SUPPLIER + "/" + SUPPLIER_ID,
                MasterDataPaths.SUPPLIER + "/code/SUP-1",
                MasterDataPaths.WAREHOUSE,
                MasterDataPaths.WAREHOUSE + "/" + WAREHOUSE_ID,
                MasterDataPaths.DEPARTMENT,
                MasterDataPaths.DEPARTMENT + "/" + DEPARTMENT_ID
        };
        for (String path : paths) {
            assertFail(exchange(path, token(PilotSubject.NAMESPACED_NAME, "other.user", TENANT)), 403, "无权访问", "FORBIDDEN");
        }
        assertFail(exchange(MasterDataPaths.CUSTOMER, token(null, null, TENANT)), 403, "无权访问", "FORBIDDEN");
        assertFail(exchange(MasterDataPaths.CUSTOMER, token(PilotSubject.NAMESPACED_NAME, USER, null)), 403, "无权访问", "FORBIDDEN");
        assertFail(exchange(MasterDataPaths.PRODUCT, token("unique_name", USER, TENANT)), 403, "无权访问", "FORBIDDEN");
        ResponseEntity<String> forbidden = exchange(MasterDataPaths.CUSTOMER, token(PilotSubject.NAMESPACED_NAME, "other.user", TENANT));
        assertThat(forbidden.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isNull();
        verifyNoInteractions(customerMapper, productMapper, supplierMapper, warehouseMapper, departmentMapper);
        verify(dataSource, never()).getConnection();
    }

    @Test
    void missingTokenIsUnauthorized() throws Exception {
        String[] paths = {
                MasterDataPaths.CUSTOMER,
                MasterDataPaths.PRODUCT,
                MasterDataPaths.SUPPLIER,
                MasterDataPaths.WAREHOUSE,
                MasterDataPaths.DEPARTMENT,
                MasterDataPaths.SUPPLIER + "/" + SUPPLIER_ID
        };
        for (String path : paths) {
            assertUnauthorized(exchange(path, null));
        }
        assertUnauthorized(exchange(MasterDataPaths.PRODUCT, "not-a-token"));
        verifyNoInteractions(customerMapper, productMapper, supplierMapper, warehouseMapper, departmentMapper);
    }

    private void allowConnection() throws Exception {
        Connection connection = mock(Connection.class);
        when(connection.getAutoCommit()).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(connection);
    }

    private String approvedToken() throws Exception {
        return token(PilotSubject.NAMESPACED_NAME, USER, TENANT);
    }

    private ResponseEntity<String> exchange(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    private static void assertPilotProfile(Class<?> type) {
        Profile profile = type.getAnnotation(Profile.class);
        assertThat(profile).isNotNull();
        assertThat(profile.value()).containsExactly("postgres & sales-pilot & master-data-pilot");
    }

    private static String sql(Class<?> mapper, String name, Class<?>... parameters) throws Exception {
        Select select = mapper.getMethod(name, parameters).getAnnotation(Select.class);
        assertThat(select).isNotNull();
        return String.join("\n", select.value());
    }

    private static void assertJsonUtf8(ResponseEntity<?> response) {
        String header = response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
        org.springframework.http.MediaType mediaType = org.springframework.http.MediaType.parseMediaType(header);
        assertThat(mediaType.getType()).isEqualTo("application");
        assertThat(mediaType.getSubtype()).isEqualTo("json");
        assertThat(mediaType.getCharset()).isEqualTo(StandardCharsets.UTF_8);
        assertThat(header).doesNotContain("problem");
    }

    private static void assertFail(ResponseEntity<String> response, int status, String message, String errorCode) throws Exception {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertJsonUtf8(response);
        JsonNode json = new ObjectMapper().readTree(response.getBody());
        assertThat(json.fieldNames()).toIterable().containsExactly("success", "data", "message", "errorCode");
        assertThat(json.get("success").asBoolean()).isFalse();
        assertThat(json.get("data").isNull()).isTrue();
        assertThat(json.get("message").asText()).isEqualTo(message);
        assertThat(json.get("errorCode").asText()).isEqualTo(errorCode);
        assertThat(response.getBody()).doesNotContain("traceId");
    }

    private static void assertUnauthorized(ResponseEntity<String> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().get(HttpHeaders.WWW_AUTHENTICATE)).containsExactly("Bearer");
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE)).isNull();
        assertThat(response.getBody()).isNullOrEmpty();
    }

    private static String token(String usernameClaim, String username, String tenantId) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .expirationTime(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
                .claim("role", "Admin")
                .claim("permission", "*");
        if (usernameClaim != null) {
            claims.claim(usernameClaim, username);
        }
        if (tenantId != null) {
            claims.claim("TenantId", tenantId);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private static CustomerRow customer(int level, int status) {
        CustomerRow row = new CustomerRow();
        row.setId(java.util.UUID.fromString(CUSTOMER_ID));
        row.setCustomerCode("C-1");
        row.setCustomerName("北_京");
        row.setContactPerson("林");
        row.setContactPhone("13800000000");
        row.setLevel(level);
        row.setStatus(status);
        return row;
    }

    private static ProductRow product() {
        ProductRow row = new ProductRow();
        row.setId(java.util.UUID.fromString(PRODUCT_ID));
        row.setProductCode("P-1");
        row.setProductName("Bolt");
        row.setCategory("原料");
        row.setUnit("个");
        row.setStandardPrice(new BigDecimal("9999999999999999.99"));
        row.setCostPrice(new BigDecimal("1.239"));
        row.setIsActive(true);
        return row;
    }

    private static SupplierRow supplier() {
        SupplierRow row = new SupplierRow();
        row.setId(java.util.UUID.fromString(SUPPLIER_ID));
        row.setCreatedAt(LocalDateTime.of(2026, 11, 27, 8, 30, 0));
        row.setIsDeleted(false);
        row.setSupplierCode("SUP-1");
        row.setSupplierName("华北");
        row.setContactPerson("周");
        row.setCreditLimit(new BigDecimal("1000.50"));
        row.setPaymentTerms(30);
        row.setLevel(1);
        row.setStatus(2);
        return row;
    }

    private static WarehouseRow warehouse() {
        WarehouseRow row = new WarehouseRow();
        row.setId(java.util.UUID.fromString(WAREHOUSE_ID));
        row.setCreatedAt(LocalDateTime.of(2026, 11, 27, 8, 30, 0));
        row.setIsDeleted(false);
        row.setWarehouseCode("WH-1");
        row.setWarehouseName("主仓");
        row.setType(3);
        row.setIsActive(true);
        return row;
    }

    private static DepartmentRow department(String id, String parentId, boolean deleted) {
        DepartmentRow row = new DepartmentRow();
        row.setId(java.util.UUID.fromString(id));
        row.setCreatedAt(LocalDateTime.of(2026, 11, 27, 8, 30, 0));
        row.setIsDeleted(deleted);
        row.setDepartmentCode("D-" + id.substring(0, 4));
        row.setDepartmentName("部门" + id.substring(0, 4));
        if (parentId != null) {
            row.setParentDepartmentId(java.util.UUID.fromString(parentId));
        }
        row.setLevel(parentId == null ? 1 : 2);
        row.setIsActive(!deleted);
        return row;
    }

    private static EmployeeRow employee() {
        EmployeeRow row = new EmployeeRow();
        row.setId(java.util.UUID.fromString(EMPLOYEE_ID));
        row.setEmployeeCode("E-1");
        row.setName("陈");
        row.setDepartmentId(java.util.UUID.fromString(DEPARTMENT_ID));
        row.setIsDeleted(false);
        return row;
    }
}
