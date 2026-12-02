package com.ainativeerp.model.tool;

/**
 * 工具执行结果，字段对齐 .NET AiNativeERP.Agent.Models.ToolResult。
 * 失败时用稳定的 errorCode 区分未找到、权限不足、未实现和执行失败。
 */
public record ToolResult(
        boolean success,
        String toolName,
        String traceId,
        Object data,
        String message,
        String errorCode,
        String errorMessage,
        boolean requiresFollowup,
        String observation) {

    public static ToolResult failure(String toolName, String traceId, String errorCode, String errorMessage) {
        return new ToolResult(false, toolName, traceId, null, "", errorCode, errorMessage, false, null);
    }
}
