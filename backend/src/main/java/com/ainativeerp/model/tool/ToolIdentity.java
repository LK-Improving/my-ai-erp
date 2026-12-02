package com.ainativeerp.model.tool;

import java.util.List;

/**
 * 工具调用主体。身份与租户以 JWT 为准，参数里的同名字段不能覆盖。
 * 角色和权限声明用于复用 service/auth/RolePermissions；角色为空时按 .NET 惯例回退到 userId。
 */
public record ToolIdentity(
        String userId,
        String tenantId,
        String role,
        List<String> permissions,
        String chatRequestId) {

    public ToolIdentity(String userId, String tenantId, String role, List<String> permissions) {
        this(userId, tenantId, role, permissions, null);
    }

    public ToolIdentity {
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
    }
}
