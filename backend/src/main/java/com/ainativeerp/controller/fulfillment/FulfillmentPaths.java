package com.ainativeerp.controller.fulfillment;

import java.util.regex.Pattern;

/**
 * 履约确认，以及 OrderFulfillment 的状态。
 * GET /api/SalesOrder/{id}/fulfillment 仍由销售只读链承接。
 */
public final class FulfillmentPaths {

    private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern ORDER_STATUS = Pattern.compile("^/api/OrderFulfillment/" + UUID + "/status$");
    private static final Pattern ORDER_CONFIRM = Pattern.compile("^/api/OrderFulfillment/" + UUID + "/confirm$");
    private static final Pattern SALES_CONFIRM = Pattern.compile("^/api/SalesOrder/" + UUID + "/confirm-fulfillment$");

    private FulfillmentPaths() {
    }

    public static boolean matches(String method, String path) {
        if (method == null || path == null) {
            return false;
        }
        String verb = method.toUpperCase();
        if ("GET".equals(verb) && ORDER_STATUS.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && (ORDER_CONFIRM.matcher(path).matches() || SALES_CONFIRM.matcher(path).matches())) {
            return true;
        }
        return false;
    }
}
