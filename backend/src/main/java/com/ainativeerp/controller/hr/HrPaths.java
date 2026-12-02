package com.ainativeerp.controller.hr;

import java.util.regex.Pattern;

/**
 * 人力里还没被列表只读覆盖的接口。部门列表和详情、员工列表、考勤列表仍由原有 GET 承接。
 */
public final class HrPaths {

    private static final Pattern DEPARTMENT_ID = Pattern.compile(
            "^/api/Department/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern EMPLOYEE_ID = Pattern.compile(
            "^/api/Employee/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern EMPLOYEE_TERMINATE = Pattern.compile(
            "^/api/Employee/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}/terminate$");
    private static final Pattern ATTENDANCE_ID = Pattern.compile(
            "^/api/Attendance/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final Pattern ATTENDANCE_CHECKOUT = Pattern.compile(
            "^/api/Attendance/[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}/checkout$");
    private static final Pattern LEAVE = Pattern.compile(
            "^/api/Leave(?:/[0-9a-fA-F-]{36}(?:/(submit|approve|reject|cancel))?)?$");
    private static final Pattern SALARY = Pattern.compile(
            "^/api/Salary(?:/[0-9a-fA-F-]{36}(?:/(confirm|pay|cancel))?)?$");

    private HrPaths() {
    }

    public static boolean matches(String method, String path) {
        if (method == null || path == null) {
            return false;
        }
        String verb = method.toUpperCase();
        if ("POST".equals(verb) && "/api/Department".equals(path)) {
            return true;
        }
        if ("PUT".equals(verb) && DEPARTMENT_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && "/api/Employee".equals(path)) {
            return true;
        }
        if ("PUT".equals(verb) && EMPLOYEE_ID.matcher(path).matches()) {
            return true;
        }
        if ("GET".equals(verb) && EMPLOYEE_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && EMPLOYEE_TERMINATE.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && "/api/Attendance/checkin".equals(path)) {
            return true;
        }
        if ("GET".equals(verb) && ATTENDANCE_ID.matcher(path).matches()) {
            return true;
        }
        if ("POST".equals(verb) && ATTENDANCE_CHECKOUT.matcher(path).matches()) {
            return true;
        }
        if (("GET".equals(verb) || "POST".equals(verb)) && (LEAVE.matcher(path).matches() || SALARY.matcher(path).matches())) {
            return true;
        }
        return false;
    }
}
