package com.ainativeerp.controller.masterdata;

/**
 * 主数据路径。列表和详情只登记 GET。POST /api/Customer 和 POST /api/Product 是新增，都不包含子路径。
 */
public final class MasterDataPaths {

    public static final String CUSTOMER = "/api/Customer";

    public static final String PRODUCT = "/api/Product";

    public static final String SUPPLIER = "/api/Supplier";

    public static final String WAREHOUSE = "/api/Warehouse";

    public static final String DEPARTMENT = "/api/Department";

    public static final String JSON_UTF8 = "application/json; charset=utf-8";

    private MasterDataPaths() {
    }

    public static boolean isCustomerCreate(String method, String uri) {
        return method != null && "POST".equalsIgnoreCase(method) && CUSTOMER.equals(uri);
    }

    public static boolean isProductCreate(String method, String uri) {
        return method != null && "POST".equalsIgnoreCase(method) && PRODUCT.equals(uri);
    }

    public static boolean isRead(String method, String uri) {
        if (method == null || !"GET".equalsIgnoreCase(method) || uri == null) {
            return false;
        }
        return CUSTOMER.equals(uri)
                || PRODUCT.equals(uri)
                || isUnder(uri, SUPPLIER)
                || isUnder(uri, WAREHOUSE)
                || isUnder(uri, DEPARTMENT);
    }

    private static boolean isUnder(String uri, String prefix) {
        return uri.equals(prefix) || uri.startsWith(prefix + "/");
    }
}
