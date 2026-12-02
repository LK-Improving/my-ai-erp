package com.ainativeerp.controller.toolgateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import com.ainativeerp.security.PilotSubject;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.profiles.active=postgres,sales-pilot",
        "spring.flyway.enabled=false",
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/erp?connectTimeout=1",
        "spring.datasource.username=skeleton",
        "spring.datasource.password=skeleton",
        "erp.sales-pilot.jwt-secret=synthetic-pilot-jwt-secret-32bytes!",
        "erp.sales-pilot.jwt-issuer=test-issuer",
        "erp.sales-pilot.jwt-audience=test-audience",
        "erp.sales-pilot.allowed-identities=pilot.user@aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"
})
class ToolGatewayToolsEndpointTest {

    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final String ISSUER = "test-issuer";
    private static final String AUDIENCE = "test-audience";
    private static final String TENANT_A = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";

    @Autowired
    private TestRestTemplate rest;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void missingTokenIsUnauthorized() {
        ResponseEntity<String> response = exchange(null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().get(HttpHeaders.WWW_AUTHENTICATE)).containsExactly("Bearer");
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE)).isNull();
        assertThat(response.getBody()).isNullOrEmpty();
    }

    @Test
    void tokenOutsideAllowListIsForbidden() throws Exception {
        ResponseEntity<String> response = exchange(token("other.user", TENANT_A));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("status").asInt()).isEqualTo(403);
        assertThat(json.get("detail").asText()).isEqualTo("无权读取工具清单");
    }

    @Test
    void listsFiveToolsInDotNetOrderWithFullMetadata() throws Exception {
        ResponseEntity<String> response = exchange(token("pilot.user", TENANT_A));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertContentTypeJsonUtf8(response);

        JsonNode json = objectMapper.readTree(response.getBody());
        assertThat(json.get("success").asBoolean()).isTrue();
        assertThat(json.get("count").asInt()).isEqualTo(5);

        JsonNode data = json.get("data");
        assertThat(data.isArray()).isTrue();
        assertThat(data.size()).isEqualTo(5);
        assertThat(names(data)).containsExactly(
                "query_data",
                "query_inventory",
                "query_purchase_order",
                "query_customer",
                "query_sales_order");

        JsonNode first = data.get(0);
        assertThat(fields(first)).containsExactly(
                "name",
                "description",
                "category",
                "riskLevel",
                "requiresHumanApproval",
                "requiredPermissions",
                "inputSchema");
        assertThat(first.get("name").asText()).isEqualTo("query_data");
        assertThat(first.get("description").asText()).isEqualTo("查询常用数据");
        assertThat(first.get("category").asText()).isEqualTo("Data");
        assertThat(first.get("riskLevel").asText()).isEqualTo("Low");
        assertThat(first.get("requiresHumanApproval").asBoolean()).isFalse();
        assertThat(texts(first.get("requiredPermissions"))).containsExactly("Report.Generate");
        assertThat(first.get("inputSchema").asText()).isEmpty();
    }

    @Test
    void salesOrderToolMetadataMatchesDotNet() throws Exception {
        ResponseEntity<String> response = exchange(token("pilot.user", TENANT_A));

        JsonNode tool = find(objectMapper.readTree(response.getBody()).get("data"), "query_sales_order");
        assertThat(tool.get("description").asText())
                .isEqualTo("查询销售订单列表，支持最近N笔、客户、日期、状态过滤；用户问最近/最新/明细/订单列表时优先使用");
        assertThat(tool.get("category").asText()).isEqualTo("Sales");
        assertThat(tool.get("riskLevel").asText()).isEqualTo("Low");
        assertThat(tool.get("requiresHumanApproval").asBoolean()).isFalse();
        assertThat(texts(tool.get("requiredPermissions"))).containsExactly("Sales.Order.Read");
        assertThat(tool.get("inputSchema").asText()).isEmpty();
    }

    private ResponseEntity<String> exchange(String token) {
        HttpHeaders headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return rest.exchange(ToolsPaths.TOOLS, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    private static List<String> names(JsonNode data) {
        List<String> names = new ArrayList<>();
        data.forEach(node -> names.add(node.get("name").asText()));
        return names;
    }

    private static List<String> fields(JsonNode node) {
        List<String> fields = new ArrayList<>();
        node.fieldNames().forEachRemaining(fields::add);
        return fields;
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    private static JsonNode find(JsonNode data, String name) {
        for (JsonNode node : data) {
            if (name.equals(node.get("name").asText())) {
                return node;
            }
        }
        throw new AssertionError("tool not found: " + name);
    }

    private static void assertContentTypeJsonUtf8(ResponseEntity<?> response) {
        String header = response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
        MediaType mediaType = MediaType.parseMediaType(header);
        assertThat(mediaType.getType()).isEqualTo("application");
        assertThat(mediaType.getSubtype()).isEqualTo("json");
        assertThat(mediaType.getCharset()).isEqualTo(StandardCharsets.UTF_8);
    }

    private static String token(String username, String tenantId) throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .expirationTime(Date.from(Instant.now().plus(1, ChronoUnit.HOURS)))
                .claim("role", "Admin")
                .claim("permission", "*");
        if (username != null) {
            claims.claim(PilotSubject.NAMESPACED_NAME, username);
        }
        if (tenantId != null) {
            claims.claim("TenantId", tenantId);
        }
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        jwt.sign(new MACSigner(SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
