package com.ainativeerp.model.tool.vo;

import com.ainativeerp.model.tool.ToolResult;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * POST /api/tool-gateway/execute 的响应体，字段对齐 .NET ToolGatewayController.Execute，
 * 失败时附加稳定 errorCode 供调用方区分未开放、未找到、权限不足、参数非法和执行失败。
 */
public record ToolExecuteView(
        boolean success,
        Object data,
        String message,
        String error,
        @JsonInclude(JsonInclude.Include.NON_NULL) String errorCode,
        String toolName,
        String traceId,
        String observation) {

    public static ToolExecuteView of(ToolResult result) {
        return new ToolExecuteView(
                result.success(),
                result.data(),
                result.message(),
                result.errorMessage(),
                result.success() ? null : result.errorCode(),
                result.toolName(),
                result.traceId(),
                result.observation());
    }
}
