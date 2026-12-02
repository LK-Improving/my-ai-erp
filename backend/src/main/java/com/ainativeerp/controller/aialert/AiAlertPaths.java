package com.ainativeerp.controller.aialert;

import java.util.regex.Pattern;

/**
 * AI 预警的五个接口。.NET 路由大小写不敏感，这里统一按小写比较。
 */
public final class AiAlertPaths {

    private static final String UUID = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
    private static final Pattern RULE_CHECK = Pattern.compile("^/api/aialert/check/" + UUID + "$");
    private static final Pattern ACK = Pattern.compile("^/api/aialert/" + UUID + "/acknowledge$");
    private static final Pattern RESOLVE = Pattern.compile("^/api/aialert/" + UUID + "/resolve$");

    private AiAlertPaths() {
    }

    public static boolean matches(String method, String uri) {
        if (method == null || uri == null || !"POST".equalsIgnoreCase(method)) {
            return false;
        }
        String path = uri.toLowerCase();
        return "/api/aialert/check".equals(path)
                || "/api/aialert/list".equals(path)
                || RULE_CHECK.matcher(path).matches()
                || ACK.matcher(path).matches()
                || RESOLVE.matcher(path).matches();
    }
}
