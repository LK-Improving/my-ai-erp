package com.ainativeerp.controller.exchange;

import java.util.regex.Pattern;

/**
 * 导入、导出和模板下载。导出内容与 .NET 一样是空表；导入不写库。
 */
public final class ExchangePaths {

    private static final Pattern TEMPLATE = Pattern.compile("^/api/DataImportExport/template/[^/]+$");

    private ExchangePaths() {
    }

    public static boolean matches(String method, String path) {
        if (method == null || path == null) {
            return false;
        }
        String verb = method.toUpperCase();
        if ("POST".equals(verb) && ("/api/DataImportExport/export".equals(path) || "/api/DataImportExport/import".equals(path))) {
            return true;
        }
        return "GET".equals(verb) && TEMPLATE.matcher(path).matches();
    }
}
