package com.ainativeerp.service.chat;

import com.ainativeerp.model.tool.ToolIdentity;

/** 聊天请求解析后的身份：JWT 的 user/tenant，加上工具运行时需要的角色与权限。 */
public record ResolvedChatIdentity(String userId, String tenantId, ToolIdentity toolIdentity) {
    public ResolvedChatIdentity withRequestId(String requestId) {
        return new ResolvedChatIdentity(userId, tenantId, new ToolIdentity(toolIdentity.userId(),
                toolIdentity.tenantId(), toolIdentity.role(), toolIdentity.permissions(), requestId));
    }
}
