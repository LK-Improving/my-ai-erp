package com.ainativeerp.service.tool;

import java.util.Map;

import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;

/**
 * 只读工具处理器。S1 只定义接口，不实现业务查询；S2/S5 再按需注册实现。
 * 类型名明确限定为只读，运行时因此不存在写库入口。
 */
public interface ReadOnlyToolHandler {

    String toolName();

    ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId);
}
