package com.ainativeerp.controller.sales;

import java.util.regex.Pattern;

/**
 * 销售订单的创建、提交、审批和驳回。
 * 列表、履约详情和履约确认仍走各自已有的链。
 */
public final class SalesOrderCommandPaths {

    private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern ACTION = Pattern.compile(
            "^/api/SalesOrder/" + UUID + "/(submit|approve|reject|cancel)$");

    private SalesOrderCommandPaths() {
    }

    public static boolean matches(String method, String path) {
        if (method == null || path == null || !"POST".equals(method.toUpperCase())) {
            return false;
        }
        return "/api/SalesOrder".equals(path) || ACTION.matcher(path).matches();
    }
}
