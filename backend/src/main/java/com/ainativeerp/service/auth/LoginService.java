package com.ainativeerp.service.auth;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.ainativeerp.mapper.auth.LoginAccountMapper;
import com.ainativeerp.model.auth.LoginAccount;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.security.SalesPilotSecurityConfiguration;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot")
class LoginConfiguration {

    @Bean
    PasswordEncoder loginPasswordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    LoginService loginService(
            LoginAccountMapper accounts,
            PasswordEncoder loginPasswordEncoder,
            SalesPilotSecurityConfiguration.Settings settings) {
        return new LoginService(accounts, loginPasswordEncoder, settings);
    }
}

public class LoginService {

    public static final String ROLE_CLAIM = "http://schemas.microsoft.com/ws/2008/06/identity/claims/role";

    private final LoginAccountMapper accounts;
    private final PasswordEncoder passwords;
    private final SalesPilotSecurityConfiguration.Settings settings;

    public LoginService(
            LoginAccountMapper accounts,
            PasswordEncoder passwords,
            SalesPilotSecurityConfiguration.Settings settings) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> login(String username, String password) {
        LoginAccount account = find(username, password);
        if (account == null) {
            throw new Rejected();
        }
        String token = sign(account);
        return session(token, account.getUsername(), account.getDisplayName(), account.getTenantId(), account.getRole());
    }

    public Map<String, Object> currentUser(Jwt jwt) {
        PilotSubject subject = PilotSubject.from(jwt);
        if (subject.username() == null || subject.tenantId() == null) {
            throw new Rejected();
        }
        String role = text(jwt, ROLE_CLAIM);
        return Map.of(
                "username", subject.username(),
                "displayName", text(jwt, "DisplayName") == null ? "" : text(jwt, "DisplayName"),
                "tenantId", subject.tenantId(),
                "role", role == null ? "" : role,
                "permissions", permissionsOf(jwt));
    }

    private LoginAccount find(String username, String password) {
        if (username == null || password == null || username.isBlank() || password.isBlank()) {
            return null;
        }
        LoginAccount account = accounts.findByUsername(username.trim());
        if (account == null || account.getPasswordHash() == null || account.getTenantId() == null) {
            return null;
        }
        if (!passwords.matches(password, account.getPasswordHash())) {
            return null;
        }
        return account;
    }

    private String sign(LoginAccount account) {
        Instant now = Instant.now();
        List<String> permissions = RolePermissions.of(account.getRole());
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer(settings.getJwtIssuer())
                    .audience(settings.getJwtAudience())
                    .jwtID(UUID.randomUUID().toString())
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(now.plus(Duration.ofHours(24))))
                    .claim(PilotSubject.NAMESPACED_NAME, account.getUsername())
                    .claim("DisplayName", account.getDisplayName())
                    .claim("TenantId", account.getTenantId())
                    .claim(ROLE_CLAIM, account.getRole())
                    .claim("permission", permissions)
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            byte[] secret = settings.getJwtSecret().getBytes(StandardCharsets.UTF_8);
            jwt.sign(new MACSigner(secret));
            return jwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException("login token could not be signed", ex);
        }
    }

    private static Map<String, Object> session(
            String token, String username, String displayName, String tenantId, String role) {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("username", username);
        user.put("displayName", displayName);
        user.put("tenantId", tenantId);
        user.put("role", role);
        user.put("permissions", RolePermissions.of(role));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("token", token);
        body.put("user", user);
        return body;
    }

    private static List<String> permissionsOf(Jwt jwt) {
        Object value = jwt.getClaims().get("permission");
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }

    private static String text(Jwt jwt, String claim) {
        Object value = jwt.getClaims().get(claim);
        return value instanceof String text ? text : null;
    }

    public static final class Rejected extends RuntimeException {
    }
}
