package com.ainativeerp.service.auth;

import java.util.List;
import java.util.Map;

/**
 * 与 .NET RolePermissionGuard 相同的演示角色权限。登录签发的令牌还要给仍留在 .NET 的对话和写入用。
 */
public final class RolePermissions {

    private static final Map<String, List<String>> BY_ROLE = Map.of(
            "admin", List.of("*"),
            "sales", List.of(
                    "Sales.Order.Read", "Sales.Order.Create", "Sales.Order.Approve",
                    "Sales.Quotation.Read", "Sales.Quotation.Create", "Sales.Quotation.Approve",
                    "Sales.Customer.Read", "Sales.Report.Read", "Sales.Analysis.Read",
                    "Workflow.Approve", "Report.Generate",
                    "Knowledge.Read", "Knowledge.Write"),
            "purchase", List.of(
                    "Purchase.Order.Read", "Purchase.Order.Create", "Purchase.Order.Approve",
                    "Purchase.Supplier.Read",
                    "Workflow.Approve", "Report.Generate",
                    "Knowledge.Read", "Knowledge.Write"),
            "warehouse", List.of(
                    "Inventory.Read", "Inventory.Alert.Read",
                    "Report.Generate",
                    "Knowledge.Read"),
            "finance", List.of(
                    "Finance.Invoice.Read", "Finance.Expense.Read", "Finance.Payment.Read",
                    "Finance.Cost.Read", "Finance.Expense.Audit",
                    "Workflow.Approve", "Report.Generate",
                    "Knowledge.Read"),
            "hr", List.of(
                    "HR.Employee.Read", "HR.Attendance.Read", "HR.Salary.Read", "HR.Leave.Read",
                    "Workflow.Approve", "Report.Generate",
                    "Knowledge.Read"),
            "production", List.of(
                    "Production.Order.Read", "Production.Order.Create", "Production.Order.Manage",
                    "Production.Bom.Read",
                    "Workflow.Approve", "Report.Generate",
                    "Knowledge.Read"));

    private RolePermissions() {
    }

    public static List<String> of(String role) {
        if (role == null) {
            return List.of();
        }
        return BY_ROLE.getOrDefault(role, List.of());
    }
}
