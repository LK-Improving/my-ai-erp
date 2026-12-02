package com.ainativeerp.controller.approval;

import java.util.regex.Pattern;

/**
 * 工具审批的四个接口。前端调用小写 /api/approval，.NET 路由大小写不敏感，这里也按小写比较。
 */
public final class ApprovalPaths {

    private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern ID = Pattern.compile("^/api/approval/" + UUID + "$");
    private static final Pattern ACTION = Pattern.compile("^/api/approval/" + UUID + "/(approve|reject)$");

    private static final Pattern DRAFT_ACTION = Pattern.compile("^/api/approval/(sales-drafts|purchase-drafts)/" + UUID + "/(confirm|approve|reject)$");

    private ApprovalPaths() {
    }

    public static boolean matches(String method, String uri) {
        if (method == null || uri == null) {
            return false;
        }
        String verb = method.toUpperCase();
        String path = uri.toLowerCase();
        if ("GET".equals(verb) && ("/api/approval/pending".equals(path) || ID.matcher(path).matches())) {
            return true;
        }
        if ("GET".equals(verb) && ("/api/approval/sales-drafts".equals(path) || "/api/approval/purchase-drafts".equals(path))) {
            return true;
        }
        return "POST".equals(verb) && (ACTION.matcher(path).matches() || DRAFT_ACTION.matcher(path).matches());
    }
}
