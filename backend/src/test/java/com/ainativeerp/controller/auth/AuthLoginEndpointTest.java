package com.ainativeerp.controller.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import com.ainativeerp.mapper.auth.LoginAccountMapper;
import com.ainativeerp.model.auth.LoginAccount;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.auth.LoginService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.crypto.MACVerifier;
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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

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
class AuthLoginEndpointTest {

    private static final String SECRET = "synthetic-pilot-jwt-secret-32bytes!";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String PASSWORD = "correct-password";

    @Autowired
    private TestRestTemplate rest;

    @MockitoBean
    private LoginAccountMapper accounts;

    @MockitoBean
    private DataSource dataSource;

    @Test
    void loginIssuesUuidTenantAndRejectsWrongPassword() throws Exception {
        String hash = new BCryptPasswordEncoder().encode(PASSWORD);
        LoginAccount account = new LoginAccount();
        account.setUsername("pilot.user");
        account.setPasswordHash(hash);
        account.setDisplayName("试点用户");
        account.setRole("sales");
        account.setTenantId(TENANT);
        when(accounts.findByUsername("pilot.user")).thenReturn(account);
        Connection connection = mock(Connection.class);
        when(connection.getAutoCommit()).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(connection);

        ResponseEntity<String> loggedIn = post("pilot.user", PASSWORD);
        assertThat(loggedIn.getStatusCode()).as(loggedIn.getBody()).isEqualTo(HttpStatus.OK);
        JsonNode body = new ObjectMapper().readTree(loggedIn.getBody());
        assertThat(body.get("success").asBoolean()).isTrue();
        assertThat(body.get("data").get("user").get("tenantId").asText()).isEqualTo(TENANT);
        assertThat(UUID.fromString(body.get("data").get("user").get("tenantId").asText()).toString()).isEqualTo(TENANT);
        assertThat(loggedIn.getBody()).doesNotContain("passwordHash").doesNotContain(hash);

        String token = body.get("data").get("token").asText();
        SignedJWT jwt = SignedJWT.parse(token);
        assertThat(jwt.verify(new MACVerifier(SECRET.getBytes(StandardCharsets.UTF_8)))).isTrue();
        assertThat(jwt.getJWTClaimsSet().getStringClaim(PilotSubject.NAMESPACED_NAME)).isEqualTo("pilot.user");
        assertThat(jwt.getJWTClaimsSet().getStringClaim("TenantId")).isEqualTo(TENANT);
        assertThat(jwt.getJWTClaimsSet().getStringClaim(LoginService.ROLE_CLAIM)).isEqualTo("sales");
        assertThat(jwt.getJWTClaimsSet().getStringListClaim("permission")).contains("Sales.Order.Read");
        assertThat(UUID.fromString(jwt.getJWTClaimsSet().getStringClaim("TenantId"))).isNotNull();

        HttpHeaders bearer = new HttpHeaders();
        bearer.setBearerAuth(token);
        ResponseEntity<String> me = rest.exchange(
                AuthController.ME_PATH, HttpMethod.GET, new HttpEntity<>(bearer), String.class);
        assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode current = new ObjectMapper().readTree(me.getBody());
        assertThat(current.get("data").get("username").asText()).isEqualTo("pilot.user");
        assertThat(current.get("data").get("tenantId").asText()).isEqualTo(TENANT);
        assertThat(me.getBody()).doesNotContain("passwordHash");

        ResponseEntity<String> wrong = post("pilot.user", "wrong-password");
        assertThat(wrong.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        JsonNode rejected = new ObjectMapper().readTree(wrong.getBody());
        assertThat(rejected.get("success").asBoolean()).isFalse();
        assertThat(rejected.get("message").asText()).isEqualTo("用户名或密码错误");
        assertThat(rejected.get("errorCode").asText()).isEqualTo("AUTH_FAILED");

        ResponseEntity<String> missing = post("missing", PASSWORD);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<String> anonymous = rest.exchange(
                AuthController.ME_PATH, HttpMethod.GET, new HttpEntity<>(new HttpHeaders()), String.class);
        assertThat(anonymous.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private ResponseEntity<String> post(String username, String password) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return rest.exchange(
                AuthController.LOGIN_PATH,
                HttpMethod.POST,
                new HttpEntity<>(Map.of("username", username, "password", password), headers),
                String.class);
    }
}
