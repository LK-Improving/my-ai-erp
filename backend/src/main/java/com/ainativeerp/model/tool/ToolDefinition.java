package com.ainativeerp.model.tool;

import java.util.List;

/**
 * 工具定义，字段对齐 .NET AiNativeERP.Agent.Interfaces.ToolDefinition。
 * 只保留工具清单接口暴露的字段；处理器由运行时按名称查找。
 */
public record ToolDefinition(
        String name,
        String description,
        String category,
        RiskLevel riskLevel,
        boolean requiresHumanApproval,
        List<String> requiredPermissions,
        String inputSchema) {

    public ToolDefinition {
        requiredPermissions = requiredPermissions == null ? List.of() : List.copyOf(requiredPermissions);
        inputSchema = inputSchema == null ? "" : inputSchema;
    }
}
