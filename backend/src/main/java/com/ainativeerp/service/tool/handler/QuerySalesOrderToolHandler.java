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
 * query_sales_order：最近 N 笔销售订单，可按客户和状态过滤。只读，口径对齐 .NET QuerySalesOrderTool。
 */
@Component
@Profile("postgres & sales-pilot")
public class QuerySalesOrderToolHandler implements ReadOnlyToolHandler {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final ToolQueryMapper mapper;

    public QuerySalesOrderToolHandler(ToolQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String toolName() {
        return "query_sales_order";
    }

    @Override
    public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
        String tenantId = ToolParameters.resolveTenantUuid(identity == null ? null : identity.tenantId());
        if (tenantId == null) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "当前身份缺少有效的租户 UUID");
        }
        final String customerId;
        final String customerName;
        final Integer status;
        final LocalDateTime startDate;
        final LocalDateTime endDate;
        final int limit;
        try {
            customerId = ToolParameters.text(parameters, "customerId");
            if (customerId != null && !ToolParameters.isUuid(customerId)) {
                return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "customerId 不是有效的 UUID");
            }
            customerName = ToolParameters.text(parameters, "customerName");
            status = ToolParameters.salesStatus(ToolParameters.text(parameters, "status"));
            startDate = ToolParameters.rangeStart(ToolParameters.text(parameters, "startDate"));
            endDate = ToolParameters.rangeEnd(ToolParameters.text(parameters, "endDate"));
            ToolParameters.validateDateRange(startDate, endDate);
            limit = ToolParameters.intValue(parameters, "limit", DEFAULT_LIMIT, MAX_LIMIT);
        } catch (IllegalArgumentException ex) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", ex.getMessage());
        }

        List<Map<String, Object>> orders = mapper.salesOrders(
                tenantId.trim(), customerId, customerName, status, startDate, endDate, limit);
        String observation = String.format(
                "查询条件: 客户=%s, 状态=%s, 上限=%d; 返回 %d 笔销售订单",
                customerId == null ? "全部" : customerId,
                status == null ? "全部" : status,
                limit,
                orders.size());
        return ToolResults.success(
                toolName(), traceId, orders, "已返回最近 " + orders.size() + " 笔销售订单", observation);
    }
}
