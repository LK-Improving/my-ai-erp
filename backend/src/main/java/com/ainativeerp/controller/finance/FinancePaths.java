package com.ainativeerp.controller.finance;

import java.util.regex.Pattern;

/**
 * 财务里还没被列表只读覆盖的接口。发票、付款、费用的列表 GET 仍由 domain 承接。
 */
public final class FinancePaths {

    private static final Pattern INVOICE_ID = Pattern.compile(
            "^/api/Invoice/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern INVOICE_ISSUE = Pattern.compile(
            "^/api/Invoice/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}/issue$");
    private static final Pattern INVOICE_CANCEL = Pattern.compile(
            "^/api/Invoice/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}/cancel$");
    private static final Pattern PAYMENT_ID = Pattern.compile(
            "^/api/Payment/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern EXPENSE_ID = Pattern.compile(
            "^/api/Expense/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern EXPENSE_ACTION = Pattern.compile(
            "^/api/Expense/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}/(submit|approve|reject|mark-paid)$");
    private static final Pattern RECEIVABLE = Pattern.compile("^/api/AccountReceivable(?:/[0-9a-fA-F-]{36}(?:/payment)?)?$");
    private static final Pattern PAYABLE = Pattern.compile("^/api/AccountPayable(?:/[0-9a-fA-F-]{36}(?:/payment)?)?$");

    private FinancePaths() {
    }

    public static boolean matches(String method, String path) {
        if (method == null || path == null) {
            return false;
        }
        String verb = method.toUpperCase();
        if ("POST".equals(verb) && "/api/Invoice".equals(path)) {
            return true;
        }
        if ("GET".equals(verb) && INVOICE_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && (INVOICE_ISSUE.matcher(path).matches() || INVOICE_CANCEL.matcher(path).matches())) {
            return true;
        }
        if ("POST".equals(verb) && "/api/Payment".equals(path)) {
            return true;
        }
        if ("GET".equals(verb) && PAYMENT_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && "/api/Expense".equals(path)) {
            return true;
        }
        if ("GET".equals(verb) && EXPENSE_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && EXPENSE_ACTION.matcher(path).matches()) {
            return true;
        }
        if (("GET".equals(verb) || "POST".equals(verb)) && (RECEIVABLE.matcher(path).matches() || PAYABLE.matcher(path).matches())) {
            return true;
        }
        return false;
    }
}
