package com.ainativeerp.controller.domain;

/**
 * 页面还在调用、而销售和主数据试点没有覆盖的只读列表。只登记 GET。
 */
public final class DomainReadPaths {

    public static final String INVENTORY_TRANSACTION = "/api/InventoryTransaction";

    public static final String EMPLOYEE = "/api/Employee";

    public static final String ATTENDANCE = "/api/Attendance";

    public static final String PURCHASE_ORDER = "/api/PurchaseOrder";

    public static final String PRODUCTION_ORDER = "/api/ProductionOrder";

    public static final String BOM = "/api/Bom";

    public static final String INVOICE = "/api/Invoice";

    public static final String EXPENSE = "/api/Expense";

    public static final String PAYMENT = "/api/Payment";

    private static final String[] EXACT = {
            INVENTORY_TRANSACTION,
            EMPLOYEE,
            ATTENDANCE,
            PURCHASE_ORDER,
            PRODUCTION_ORDER,
            BOM,
            INVOICE,
            EXPENSE,
            PAYMENT
    };

    private DomainReadPaths() {
    }

    public static boolean isRead(String method, String uri) {
        if (method == null || !"GET".equalsIgnoreCase(method) || uri == null) {
            return false;
        }
        for (String path : EXACT) {
            if (path.equals(uri)) {
                return true;
            }
        }
        return false;
    }
}
