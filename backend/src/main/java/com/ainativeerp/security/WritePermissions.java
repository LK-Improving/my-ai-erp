package com.ainativeerp.security;

import java.util.regex.Pattern;

/**
 * 已定义的业务写权限。没有明确权限的写入返回 {@code *}，只允许管理员。
 * GET 不在这里加权限。
 */
public final class WritePermissions {

    private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern SALES_APPROVE = Pattern.compile("^/api/SalesOrder/" + UUID + "/(approve|reject)$");
    private static final Pattern PURCHASE_APPROVE = Pattern.compile("^/api/PurchaseOrder/" + UUID + "/approve$");
    private static final Pattern PURCHASE_UPDATE = Pattern.compile("^/api/PurchaseOrder/" + UUID + "$");
    private static final Pattern PRODUCTION_MANAGE = Pattern.compile(
            "^/api/ProductionOrder/" + UUID + "/(release|complete|cancel)$");

    private WritePermissions() {
    }

    public static String required(String method, String path) {
        if (method == null || path == null || "GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method)) {
            return null;
        }
        if ("POST".equalsIgnoreCase(method) && "/api/SalesOrder".equals(path)) {
            return "Sales.Order.Create";
        }
        if ("POST".equalsIgnoreCase(method) && SALES_APPROVE.matcher(path).matches()) {
            return "Sales.Order.Approve";
        }
        if ("POST".equalsIgnoreCase(method) && "/api/PurchaseOrder".equals(path)) {
            return "Purchase.Order.Create";
        }
        if ("POST".equalsIgnoreCase(method) && PURCHASE_APPROVE.matcher(path).matches()) {
            return "Purchase.Order.Approve";
        }
        if ("POST".equalsIgnoreCase(method) && "/api/ProductionOrder".equals(path)) {
            return "Production.Order.Create";
        }
        if ("POST".equalsIgnoreCase(method) && PRODUCTION_MANAGE.matcher(path).matches()) {
            return "Production.Order.Manage";
        }
        if ("PUT".equalsIgnoreCase(method) && PURCHASE_UPDATE.matcher(path).matches()) {
            return "*";
        }
        return "*";
    }
}
