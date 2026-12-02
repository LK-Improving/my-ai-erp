package com.ainativeerp.service.tool.handler;

import java.util.List;
import java.util.Map;

import com.ainativeerp.mapper.chat.ToolQueryMapper;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;
import com.ainativeerp.service.tool.ReadOnlyToolHandler;
import com.ainativeerp.service.tool.ToolParameters;
import com.ainativeerp.service.tool.ToolResults;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * query_inventory：全部库存、指定产品或低库存预警。只读，口径对齐 .NET QueryInventoryTool。
 */
@Component
@Profile("postgres & sales-pilot")
public class QueryInventoryToolHandler implements ReadOnlyToolHandler {

    private static final int MAX_ROWS = 200;

    private final ToolQueryMapper mapper;

    public QueryInventoryToolHandler(ToolQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String toolName() {
        return "query_inventory";
    }

    @Override
    public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
        String tenantId = ToolParameters.resolveTenantUuid(identity == null ? null : identity.tenantId());
        if (tenantId == null) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "当前身份缺少有效的租户 UUID");
        }
        final String productId;
        final String warehouseId;
        final boolean lowStockOnly;
        try {
            productId = ToolParameters.text(parameters, "productId");
            warehouseId = ToolParameters.text(parameters, "warehouseId");
            lowStockOnly = ToolParameters.bool(parameters, "lowStockOnly", false);
        } catch (IllegalArgumentException ex) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", ex.getMessage());
        }
        if (productId != null && !ToolParameters.isUuid(productId)) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "productId 不是有效的 UUID");
        }
        if (warehouseId != null && !ToolParameters.isUuid(warehouseId)) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "warehouseId 不是有效的 UUID");
        }

        List<Map<String, Object>> rows = mapper.inventory(
                tenantId.trim(), productId, warehouseId, lowStockOnly, MAX_ROWS);
        String message = productId != null
                ? "产品库存查询成功"
                : lowStockOnly ? "低库存预警查询成功" : "库存查询成功";
        String observation = String.format(
                "查询条件: 产品=%s, 仓库=%s, 低库存=%s; 返回 %d 行",
                productId == null ? "全部" : productId,
                warehouseId == null ? "全部" : warehouseId,
                lowStockOnly,
                rows.size());
        return ToolResults.success(toolName(), traceId, rows, message, observation);
    }
}
