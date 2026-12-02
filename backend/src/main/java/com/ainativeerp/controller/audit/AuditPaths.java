package com.ainativeerp.controller.audit;

import java.util.regex.Pattern;

/**
 * 审计日志的查询、详情和统计。不注册写入。
 */
public final class AuditPaths {

    private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern ONE = Pattern.compile("^/api/AuditLog/" + UUID + "$");

    private AuditPaths() {
    }

    public static boolean matches(String method, String path) {
        if (method == null || path == null) {
            return false;
        }
        String verb = method.toUpperCase();
        if ("POST".equals(verb) && "/api/AuditLog/query".equals(path)) {
            return true;
        }
        if ("GET".equals(verb) && "/api/AuditLog/statistics".equals(path)) {
            return true;
        }
        return "GET".equals(verb) && ONE.matcher(path).matches();
    }
}
