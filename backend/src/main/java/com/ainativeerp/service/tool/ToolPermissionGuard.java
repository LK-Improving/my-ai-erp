package com.ainativeerp.service.tool;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.service.auth.RolePermissions;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 工具权限守卫，复用 service/auth/RolePermissions 的演示角色表。
 * 语义对齐 .NET RolePermissionGuard：空要求直接通过；拥有 "*" 视为全权；其余按大小写不敏感全部命中。
 * 角色优先取令牌 role，为空时按 .NET 惯例把 userId 当角色名；令牌里的 permission 声明与角色权限合并。
 */
@Component
@Profile("postgres & sales-pilot")
public class ToolPermissionGuard {

    public boolean hasAllPermissions(ToolIdentity identity, List<String> requiredPermissions) {
        return hasAllPermissions(identity, requiredPermissions, true);
    }

    public boolean hasExplicitPermissions(ToolIdentity identity, List<String> requiredPermissions) {
        return hasAllPermissions(identity, requiredPermissions, false);
    }

    private boolean hasAllPermissions(ToolIdentity identity, List<String> requiredPermissions, boolean allowUserFallback) {
        List<String> required = requiredPermissions == null
                ? List.of()
                : requiredPermissions.stream()
                        .filter(permission -> permission != null && !permission.isBlank())
                        .toList();
        if (required.isEmpty()) {
            return true;
        }

        Set<String> owned = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        owned.addAll(RolePermissions.of(roleOf(identity, allowUserFallback)));
        if (identity != null) {
            owned.addAll(identity.permissions());
        }
        if (owned.contains("*")) {
            return true;
        }
        return required.stream().allMatch(owned::contains);
    }

    private static String roleOf(ToolIdentity identity, boolean allowUserFallback) {
        if (identity == null) {
            return null;
        }
        String role = identity.role();
        if (allowUserFallback && (role == null || role.isBlank())) {
            role = identity.userId();
        }
        return role == null ? null : role.trim().toLowerCase(Locale.ROOT);
    }
}
