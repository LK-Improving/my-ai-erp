package com.ainativeerp.controller.inventory;

import java.util.regex.Pattern;

/**
 * 库存里还没被列表只读覆盖的接口。仓库 GET 仍由主数据承接，库存流水列表 GET 仍由 domain 承接。
 */
public final class InventoryPaths {

    private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern WAREHOUSE_ID = Pattern.compile("^/api/Warehouse/" + UUID + "$");
    private static final Pattern TRANSACTION_ID = Pattern.compile("^/api/InventoryTransaction/" + UUID + "$");
    private static final Pattern MOVEMENT = Pattern.compile("^/api/InventoryMovement(?:/" + UUID + "(?:/(ship|complete|cancel))?)?$");
    private static final Pattern COUNT = Pattern.compile("^/api/InventoryCount(?:/" + UUID + "(?:/(start|complete|approve))?)?$");

    private InventoryPaths() {
    }

    public static boolean matches(String method, String path) {
        if (method == null || path == null) {
            return false;
        }
        String verb = method.toUpperCase();
        if ("POST".equals(verb) && "/api/Warehouse".equals(path)) {
            return true;
        }
        if (("PUT".equals(verb) || "DELETE".equals(verb)) && WAREHOUSE_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && "/api/InventoryTransaction".equals(path)) {
            return true;
        }
        if ("GET".equals(verb) && TRANSACTION_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && (MOVEMENT.matcher(path).matches() || COUNT.matcher(path).matches())) {
            return true;
        }
        if ("GET".equals(verb) && (movementRead(path) || countRead(path))) {
            return true;
        }
        return false;
    }

    private static boolean movementRead(String path) {
        return "/api/InventoryMovement".equals(path) || path.matches("^/api/InventoryMovement/" + UUID + "$");
    }

    private static boolean countRead(String path) {
        return "/api/InventoryCount".equals(path) || path.matches("^/api/InventoryCount/" + UUID + "$");
    }
}
