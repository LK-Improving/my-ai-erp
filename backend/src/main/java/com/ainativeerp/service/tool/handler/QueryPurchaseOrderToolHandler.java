package com.ainativeerp.service.tool.handler;

import java.time.LocalDateTime;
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
 * query_purchase_order：采购订单列表，可按供应商和状态过滤。只读，口径对齐 .NET QueryPurchaseOrderTool。
 */
@Component
@Profile("postgres & sales-pilot")
public class QueryPurchaseOrderToolHandler implements ReadOnlyToolHandler {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final ToolQueryMapper mapper;

    public QueryPurchaseOrderToolHandler(ToolQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String toolName() {
        return "query_purchase_order";
    }

    @Override
    public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
        final String supplierId;
        final String supplierName;
        final Integer status;
        final LocalDateTime startDate;
        final LocalDateTime endDate;
        final int limit;
        try {
            supplierId = ToolParameters.text(parameters, "supplierId");
            if (supplierId != null && !ToolParameters.isUuid(supplierId)) {
                return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "supplierId 不是有效的 UUID");
            }
            supplierName = ToolParameters.text(parameters, "supplierName");
            status = ToolParameters.purchaseStatus(ToolParameters.text(parameters, "status"));
            startDate = ToolParameters.rangeStart(ToolParameters.text(parameters, "startDate"));
            endDate = ToolParameters.rangeEnd(ToolParameters.text(parameters, "endDate"));
            ToolParameters.validateDateRange(startDate, endDate);
            limit = ToolParameters.intValue(parameters, "limit", DEFAULT_LIMIT, MAX_LIMIT);
        } catch (IllegalArgumentException ex) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", ex.getMessage());
        }

        List<Map<String, Object>> orders = mapper.purchaseOrders(
                supplierId, supplierName, status, startDate, endDate, limit);
        String observation = String.format(
                "查询条件: 供应商=%s, 状态=%s, 上限=%d; 返回 %d 笔采购订单",
                supplierId == null ? "全部" : supplierId,
                status == null ? "全部" : status,
                limit,
                orders.size());
        return ToolResults.success(
                toolName(), traceId, orders, "已返回最近 " + orders.size() + " 笔采购订单", observation);
    }
}
