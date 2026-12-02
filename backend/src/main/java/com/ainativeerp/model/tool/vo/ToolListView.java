package com.ainativeerp.model.tool.vo;

import java.util.List;

/**
 * GET /api/tool-gateway/tools 的响应包裹，与 .NET 的 { success, data, count } 一致。
 */
public record ToolListView(boolean success, List<ToolView> data, int count) {
}
