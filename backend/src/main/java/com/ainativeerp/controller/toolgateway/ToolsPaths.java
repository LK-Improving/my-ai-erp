package com.ainativeerp.controller.toolgateway;

/**
 * 工具网关路径：GET /api/tool-gateway/tools 与 POST /api/tool-gateway/execute。
 */
public final class ToolsPaths {

    public static final String TOOLS = "/api/tool-gateway/tools";
    public static final String EXECUTE = "/api/tool-gateway/execute";

    private ToolsPaths() {
    }

    public static boolean isTools(String method, String uri) {
        return method != null && uri != null
                && "GET".equalsIgnoreCase(method)
                && TOOLS.equals(uri);
    }

    public static boolean isExecute(String method, String uri) {
        return method != null && uri != null
                && "POST".equalsIgnoreCase(method)
                && EXECUTE.equals(uri);
    }

    public static boolean isToolGateway(String method, String uri) {
        return isTools(method, uri) || isExecute(method, uri);
    }
}
