package com.ainativeerp.controller.agent;

import java.util.Locale;

/**
 * Agent 事件与追踪路径常量及大小写不敏感匹配/规范化。
 * .NET 路由不区分大小写，安全链与路径规范化共享同一口径，确保任意大小写变体都能命中 Controller，
 * 同时保留 {traceId} 路径变量的原始大小写。
 */
public final class AgentPaths {

    public static final String EVENT = "/api/agent/AgentEvent";
    public static final String EVENT_LOWER = "/api/agent/agentevent";
    public static final String EVENT_SUBSCRIPTIONS = "/api/agent/AgentEvent/subscriptions";
    public static final String EVENT_SUBSCRIPTIONS_LOWER = "/api/agent/agentevent/subscriptions";
    public static final String EVENT_TRIGGER = "/api/agent/AgentEvent/trigger";
    public static final String EVENT_TRIGGER_LOWER = "/api/agent/agentevent/trigger";

    public static final String TRACE = "/api/agent/AgentTrace";
    public static final String TRACE_LOWER = "/api/agent/agenttrace";
    public static final String TRACE_PREFIX_LOWER = "/api/agent/agenttrace/";

    private AgentPaths() {
    }

    public static boolean matches(String method, String uri) {
        return canonicalize(method, uri) != null;
    }

    /**
     * 将已匹配的任意大小写 Agent 路径规范化为小写路由；对 /api/agent/AgentTrace/{traceId} 保留 traceId 原始大小写。
     * 未匹配返回 null。
     */
    public static String canonicalize(String method, String uri) {
        if (method == null || uri == null) {
            return null;
        }
        String verb = method.toUpperCase(Locale.ROOT);
        String lower = uri.toLowerCase(Locale.ROOT);
        if ("GET".equals(verb)) {
            if (EVENT_LOWER.equals(lower)
                    || EVENT_SUBSCRIPTIONS_LOWER.equals(lower)
                    || TRACE_LOWER.equals(lower)) {
                return lower;
            }
            if (singleSegment(lower, TRACE_PREFIX_LOWER)) {
                return TRACE_PREFIX_LOWER + uri.substring(TRACE_PREFIX_LOWER.length());
            }
            return null;
        }
        return "POST".equals(verb) && EVENT_TRIGGER_LOWER.equals(lower) ? EVENT_TRIGGER_LOWER : null;
    }

    private static boolean singleSegment(String uri, String prefix) {
        if (!uri.startsWith(prefix)) {
            return false;
        }
        String rest = uri.substring(prefix.length());
        return !rest.isEmpty() && rest.indexOf('/') < 0 && rest.indexOf('?') < 0;
    }
}
