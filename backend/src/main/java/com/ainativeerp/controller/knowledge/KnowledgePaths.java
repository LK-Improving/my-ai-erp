package com.ainativeerp.controller.knowledge;

/**
 * 知识库状态与导入路径，对齐 .NET KnowledgeImportController。
 */
public final class KnowledgePaths {

    public static final String STATUS = "/api/knowledge/status";
    public static final String IMPORT = "/api/knowledge/import";

    private KnowledgePaths() {
    }

    public static boolean isKnowledge(String method, String uri) {
        if (uri == null || method == null) {
            return false;
        }
        String normalized = uri.endsWith("/") && uri.length() > 1 ? uri.substring(0, uri.length() - 1) : uri;
        if ("GET".equalsIgnoreCase(method) && STATUS.equals(normalized)) {
            return true;
        }
        return "POST".equalsIgnoreCase(method) && IMPORT.equals(normalized);
    }
}
