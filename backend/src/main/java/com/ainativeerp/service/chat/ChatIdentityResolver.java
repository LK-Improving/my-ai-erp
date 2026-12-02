package com.ainativeerp.service.chat;

import java.util.List;

import com.ainativeerp.exception.ChatFailures;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.security.SalesPilotAllowList;
import com.ainativeerp.service.auth.LoginService;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * 聊天身份解析。认证请求以 JWT Name / TenantId 为准，忽略 body/query 里的身份；
 * 允许名单之外返回 403。未认证请求只在 erp.chat.allow-anonymous-dev=true 时回退 demo-user / demo-tenant。
 */
@Component
@Profile("postgres & sales-pilot")
public class ChatIdentityResolver {

    static final String DEMO_USER = "demo-user";
    static final String DEMO_TENANT = "demo-tenant";

    private final SalesPilotAllowList allowList;

    public ChatIdentityResolver(SalesPilotAllowList allowList) {
        this.allowList = allowList;
    }

    public ResolvedChatIdentity resolve(
            JwtAuthenticationToken authentication,
            boolean anonymousAllowed) {
        if (authentication != null && authentication.getToken() != null) {
            Jwt jwt = authentication.getToken();
            PilotSubject subject = PilotSubject.from(jwt);
            if (!allowList.permits(subject.username(), subject.tenantId())) {
                throw new ChatFailures.ChatAccessDenied();
            }
            String role = text(jwt, LoginService.ROLE_CLAIM);
            if (role == null) role = text(jwt, "role");
            List<String> permissions = permissions(jwt);
            ToolIdentity identity = new ToolIdentity(subject.username(), subject.tenantId(), role, permissions);
            return new ResolvedChatIdentity(subject.username(), subject.tenantId(), identity);
        }

        if (!anonymousAllowed) {
            throw new ChatFailures.ChatAccessDenied();
        }
        return new ResolvedChatIdentity(DEMO_USER, DEMO_TENANT,
                new ToolIdentity(DEMO_USER, DEMO_TENANT, null, List.of()));
    }

    private static List<String> permissions(Jwt jwt) {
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
        return value instanceof String string ? string : null;
    }
}
