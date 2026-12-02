package com.ainativeerp.controller.purchase;

import java.util.regex.Pattern;

/**
 * 采购里还没被列表只读覆盖的接口。供应商 GET 仍由主数据承接，采购订单列表 GET 仍由 domain 承接。
 * POST /api/Supplier 是新增，不包含子路径。
 */
public final class PurchasePaths {

    private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern SUPPLIER_ID = Pattern.compile("^/api/Supplier/" + UUID + "$");
    private static final Pattern ORDER_ID = Pattern.compile("^/api/PurchaseOrder/" + UUID + "$");
    private static final Pattern ORDER_ACTION = Pattern.compile("^/api/PurchaseOrder/" + UUID + "/(submit|approve|cancel)$");
    private static final Pattern ORDER_NO = Pattern.compile("^/api/PurchaseOrder/orderno/[^/]+$");
    private static final Pattern RECEIPT_ID = Pattern.compile("^/api/PurchaseReceipt/" + UUID + "$");
    private static final Pattern RECEIPT_COMPLETE = Pattern.compile("^/api/PurchaseReceipt/" + UUID + "/complete$");

    private PurchasePaths() {
    }

    public static boolean matches(String method, String path) {
        if (method == null || path == null) {
            return false;
        }
        String verb = method.toUpperCase();
        if ("POST".equals(verb) && "/api/Supplier".equals(path)) {
            return true;
        }
        if ("PUT".equals(verb) && SUPPLIER_ID.matcher(path).matches()) {
            return true;
        }
        if ("DELETE".equals(verb) && SUPPLIER_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && "/api/PurchaseOrder".equals(path)) {
            return true;
        }
        if ("PUT".equals(verb) && ORDER_ID.matcher(path).matches()) {
            return true;
        }
        if ("GET".equals(verb) && ORDER_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && ORDER_ACTION.matcher(path).matches()) {
            return true;
        }
        if ("GET".equals(verb) && ORDER_NO.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && "/api/PurchaseReceipt".equals(path)) {
            return true;
        }
        if ("GET".equals(verb) && ("/api/PurchaseReceipt".equals(path) || RECEIPT_ID.matcher(path).matches())) {
            return true;
        }
        return "POST".equals(verb) && RECEIPT_COMPLETE.matcher(path).matches();
    }
}
