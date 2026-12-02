package com.ainativeerp.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import com.ainativeerp.service.auth.LoginService;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class WritePermissionsTest {

    @Test
    void definedWritesUseTheirPermissionAndOtherWritesRequireAdmin() {
        assertThat(WritePermissions.required("GET", "/api/SalesOrder")).isNull();
        assertThat(WritePermissions.required("POST", "/api/SalesOrder")).isEqualTo("Sales.Order.Create");
        assertThat(WritePermissions.required(
                "POST", "/api/SalesOrder/aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa/approve"))
                .isEqualTo("Sales.Order.Approve");
        assertThat(WritePermissions.required(
                "POST", "/api/SalesOrder/aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa/submit"))
                .isEqualTo("*");
        assertThat(WritePermissions.required("POST", "/api/PurchaseOrder")).isEqualTo("Purchase.Order.Create");
        assertThat(WritePermissions.required("POST", "/api/Customer")).isEqualTo("*");
        assertThat(WritePermissions.required("POST", "/api/Invoice")).isEqualTo("*");
    }

    @Test
    void roleComesFromTheTokenAndUsernameIsNotARole() {
        assertThat(PilotWriteAuthorizationManager.permits(token("sales", "sales"), "Sales.Order.Create")).isTrue();
        assertThat(PilotWriteAuthorizationManager.permits(token("sales", "sales"), "*")).isFalse();
        assertThat(PilotWriteAuthorizationManager.permits(token("admin", "admin"), "*")).isTrue();
        assertThat(PilotWriteAuthorizationManager.permits(token(null, "admin"), "*")).isFalse();
    }

    private static JwtAuthenticationToken token(String role, String username) {
        Jwt.Builder builder = Jwt.withTokenValue("synthetic")
                .header("alg", "none")
                .issuedAt(Instant.parse("2026-12-02T00:00:00Z"))
                .claim("sub", username);
        if (role != null) {
            builder.claim(LoginService.ROLE_CLAIM, role);
        }
        return new JwtAuthenticationToken(builder.build(), List.of(), username);
    }
}
