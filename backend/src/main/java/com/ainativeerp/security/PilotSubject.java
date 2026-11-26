package com.ainativeerp.security;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * 旧 Web API 的已签发令牌把用户名放在 namespaced Name 声明。
 * 隔离采样确认线协议只有这个长 URI 和 TenantId，没有可匹配的 unique_name。
 * 角色、permission、name 和 unique_name 都不作为主体。
 */
public record PilotSubject(String username, String tenantId) {

    public static final String NAMESPACED_NAME = "http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name";

    public static PilotSubject from(Jwt jwt) {
        return new PilotSubject(text(jwt, NAMESPACED_NAME), text(jwt, "TenantId"));
    }

    private static String text(Jwt jwt, String claim) {
        Object value = jwt.getClaims().get(claim);
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        return null;
    }
}
