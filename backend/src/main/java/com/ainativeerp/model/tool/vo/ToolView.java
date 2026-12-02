package com.ainativeerp.model.tool.vo;

import java.util.List;

import com.ainativeerp.model.tool.ToolDefinition;

/**
 * GET /api/tool-gateway/tools 的单个工具。字段与 .NET ToolGatewayController 投影一致，
 * riskLevel 用 .NET 的展示名，inputSchema 未定义时为空字符串。
 */
public record ToolView(
        String name,
        String description,
        String category,
        String riskLevel,
        boolean requiresHumanApproval,
        List<String> requiredPermissions,
        String inputSchema) {

    public static ToolView of(ToolDefinition definition) {
        return new ToolView(
                definition.name(),
                definition.description(),
                definition.category(),
                definition.riskLevel().displayName(),
                definition.requiresHumanApproval(),
                definition.requiredPermissions(),
                definition.inputSchema());
    }
}
