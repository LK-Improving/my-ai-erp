package com.ainativeerp.controller.production;

import java.util.regex.Pattern;

/**
 * 生产里还没被列表只读覆盖的接口。BOM 和生产订单的列表 GET 仍由 domain 承接。
 */
public final class ProductionPaths {

    private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern BOM_ID = Pattern.compile("^/api/Bom/" + UUID + "$");
    private static final Pattern ORDER_ID = Pattern.compile("^/api/ProductionOrder/" + UUID + "$");
    private static final Pattern ORDER_ACTION = Pattern.compile("^/api/ProductionOrder/" + UUID + "/(release|complete|cancel)$");
    private static final Pattern WORK = Pattern.compile("^/api/WorkOrder(?:/" + UUID + "(?:/(start|report|complete|cancel))?)?$");
    private static final Pattern ISSUE = Pattern.compile("^/api/MaterialIssue(?:/" + UUID + "(?:/(complete|cancel))?)?$");

    private ProductionPaths() {
    }

    public static boolean matches(String method, String path) {
        if (method == null || path == null) {
            return false;
        }
        String verb = method.toUpperCase();
        if ("POST".equals(verb) && "/api/Bom".equals(path)) {
            return true;
        }
        if ("PUT".equals(verb) && BOM_ID.matcher(path).matches()) {
            return true;
        }
        if ("GET".equals(verb) && BOM_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && "/api/ProductionOrder".equals(path)) {
            return true;
        }
        if ("GET".equals(verb) && ORDER_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && ORDER_ACTION.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && (WORK.matcher(path).matches() || ISSUE.matcher(path).matches())) {
            return true;
        }
        if ("GET".equals(verb) && (workRead(path) || issueRead(path))) {
            return true;
        }
        return false;
    }

    private static boolean workRead(String path) {
        return "/api/WorkOrder".equals(path) || path.matches("^/api/WorkOrder/" + UUID + "$");
    }

    private static boolean issueRead(String path) {
        return "/api/MaterialIssue".equals(path) || path.matches("^/api/MaterialIssue/" + UUID + "$");
    }
}
