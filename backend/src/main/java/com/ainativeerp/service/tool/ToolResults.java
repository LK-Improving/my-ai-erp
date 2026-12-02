package com.ainativeerp.service.tool;

import com.ainativeerp.model.tool.ToolResult;

/** 只读工具成功结果的构造器；字段与 .NET ToolResult 一致。 */
public final class ToolResults {

    private ToolResults() {
    }

    public static ToolResult success(
            String toolName, String traceId, Object data, String message, String observation) {
        return new ToolResult(true, toolName, traceId, data, message, null, null, false, observation);
    }
}
