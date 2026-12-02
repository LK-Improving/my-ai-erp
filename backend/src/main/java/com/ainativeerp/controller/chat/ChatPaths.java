package com.ainativeerp.controller.chat;

/** 聊天与看板分析的 HTTP 路径。 */
public final class ChatPaths {

    public static final String HEALTH = "/api/chat/health";
    public static final String SEND = "/api/chat/send";
    public static final String STREAM = "/api/chat/stream";
    public static final String ANALYZE_DASHBOARD = "/api/chat/analyze-dashboard";
    public static final String HISTORY_PREFIX = "/api/chat/history/";
    public static final String CONVERSATIONS = "/api/chat/conversations";
    public static final String CONVERSATIONS_PREFIX = "/api/chat/conversations/";

    private ChatPaths() {
    }

    public static boolean isHealth(String method, String uri) {
        return method != null && uri != null
                && "GET".equalsIgnoreCase(method)
                && HEALTH.equals(uri);
    }

    public static boolean isDashboardAnalysis(String method, String uri) {
        return "POST".equalsIgnoreCase(method) && ANALYZE_DASHBOARD.equals(uri);
    }

    public static boolean matches(String method, String uri) {
        if (method == null || uri == null) {
            return false;
        }
        String verb = method.toUpperCase(java.util.Locale.ROOT);
        if ("GET".equals(verb) && HEALTH.equals(uri)) {
            return true;
        }
        if (isDashboardAnalysis(verb, uri)
                || ("POST".equals(verb) && (SEND.equals(uri) || STREAM.equals(uri)))) {
            return true;
        }
        if (("GET".equals(verb) || "DELETE".equals(verb)) && singleSegment(uri, HISTORY_PREFIX)) {
            return true;
        }
        if (CONVERSATIONS.equals(uri)) {
            return "GET".equals(verb) || "POST".equals(verb);
        }
        if (singleSegment(uri, CONVERSATIONS_PREFIX)) {
            return "GET".equals(verb) || "PUT".equals(verb) || "DELETE".equals(verb);
        }
        return false;
    }

    private static boolean singleSegment(String uri, String prefix) {
        if (!uri.startsWith(prefix)) {
            return false;
        }
        String rest = uri.substring(prefix.length());
        return !rest.isEmpty() && rest.indexOf('/') < 0 && rest.indexOf('?') < 0;
    }
}
