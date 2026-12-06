package com.ainativeerp.security;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

import com.ainativeerp.service.auth.LoginService;
import com.ainativeerp.service.auth.RolePermissions;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

/**
 * 已登录后的写权限。角色只取令牌声明，不把用户名当成角色。
 */
@Component
@Profile("postgres & sales-pilot")
public class PilotWriteAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {

    @Override
    public AuthorizationDecision check(Supplier<Authentication> authentication, RequestAuthorizationContext context) {
        Authentication current = authentication.get();
        if (current == null || !current.isAuthenticated()) {
            return new AuthorizationDecision(false);
        }
        String path = AuditSecurityConfiguration.path(context.getRequest());
        if ("POST".equalsIgnoreCase(context.getRequest().getMethod())
                && path.matches("^/api/SalesOrder/[0-9a-fA-F-]{36}/cancel$")) {
            if (!(current instanceof JwtAuthenticationToken jwtAuthentication)) {
                return new AuthorizationDecision(false);
            }
            String role = text(jwtAuthentication.getToken(), LoginService.ROLE_CLAIM);
            if (role == null) {
                role = text(jwtAuthentication.getToken(), "role");
            }
            return new AuthorizationDecision("admin".equalsIgnoreCase(role));
        }
        String required = WritePermissions.required(context.getRequest().getMethod(), path);
        if (required == null) {
            return new AuthorizationDecision(true);
        }
        return new AuthorizationDecision(permits(current, required));
    }

    static boolean permits(Authentication authentication, String required) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            return false;
        }
        Set<String> owned = permissions(jwtAuthentication.getToken());
        if (owned.contains("*")) {
            return true;
        }
        return !"*".equals(required) && owned.contains(required);
    }

    private static Set<String> permissions(Jwt jwt) {
        Set<String> owned = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        String role = text(jwt, LoginService.ROLE_CLAIM);
        if (role == null) {
            role = text(jwt, "role");
        }
        if (role != null) {
            owned.addAll(RolePermissions.of(role.toLowerCase(Locale.ROOT)));
        }
        Object permission = jwt.getClaims().get("permission");
        if (permission instanceof Collection<?> values) {
            for (Object value : values) {
                if (value instanceof String text && !text.isBlank()) {
                    owned.add(text);
                }
            }
        } else if (permission instanceof String text && !text.isBlank()) {
            owned.add(text);
        }
        return owned;
    }

    private static String text(Jwt jwt, String claim) {
        Object value = jwt.getClaims().get(claim);
        return value instanceof String text && !text.isBlank() ? text : null;
    }
}
