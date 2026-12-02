package com.ainativeerp.controller.dashboard;

import java.util.regex.Pattern;

/**
 * 工作台总览，以及四块看板的按日读取和刷新。
 * GET /api/SalesDashboard/latest 仍由销售快照链承接。
 */
public final class DashboardPaths {

    public static final String OVERVIEW = "/api/Dashboard/overview";
    public static final String REFRESH_ALL = "/api/Dashboard/refresh-all";

    private static final Pattern BOARD_DATE = Pattern.compile(
            "^/api/(Sales|Inventory|Production|Finance)Dashboard/\\d{4}-\\d{2}-\\d{2}(?:T[^/]*)?$");
    private static final Pattern BOARD_REFRESH = Pattern.compile(
            "^/api/(Sales|Inventory|Production|Finance)Dashboard/refresh$");

    private DashboardPaths() {
    }

    public static boolean isOverview(String method, String uri) {
        return method != null && "GET".equalsIgnoreCase(method) && OVERVIEW.equals(uri);
    }

    public static boolean matches(String method, String uri) {
        if (method == null || uri == null) {
            return false;
        }
        String verb = method.toUpperCase();
        if ("GET".equals(verb) && OVERVIEW.equals(uri)) {
            return true;
        }
        if ("POST".equals(verb) && REFRESH_ALL.equals(uri)) {
            return true;
        }
        if ("GET".equals(verb) && ("/api/InventoryDashboard/latest".equals(uri)
                || "/api/ProductionDashboard/latest".equals(uri)
                || "/api/FinanceDashboard/latest".equals(uri))) {
            return true;
        }
        if ("POST".equals(verb) && BOARD_REFRESH.matcher(uri).matches()) {
            return true;
        }
        return "GET".equals(verb) && BOARD_DATE.matcher(uri).matches();
    }
}
