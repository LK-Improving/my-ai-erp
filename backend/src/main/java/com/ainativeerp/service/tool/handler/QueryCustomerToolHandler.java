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
 * query_customer：按 ID、名称或全部客户查询。只读，口径对齐 .NET QueryCustomerTool。
 */
@Component
@Profile("postgres & sales-pilot")
public class QueryCustomerToolHandler implements ReadOnlyToolHandler {

    private static final int MAX_ROWS = 200;

    private final ToolQueryMapper mapper;

    public QueryCustomerToolHandler(ToolQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String toolName() {
        return "query_customer";
    }

    @Override
    public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
        String tenantId = ToolParameters.resolveTenantUuid(identity == null ? null : identity.tenantId());
        if (tenantId == null) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "当前身份缺少有效的租户 UUID");
        }
        final String customerId;
        final String customerName;
        final String filter;
        try {
            customerId = ToolParameters.text(parameters, "customerId");
            customerName = ToolParameters.text(parameters, "customerName");
            filter = ToolParameters.text(parameters, "filter");
        } catch (IllegalArgumentException ex) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", ex.getMessage());
        }
        if (customerId != null && !ToolParameters.isUuid(customerId)) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "customerId 不是有效的 UUID");
        }
        String keyword = customerName != null ? customerName : filter;

        Object data;
        String message;
        if (customerId != null) {
            Map<String, Object> customer = mapper.customerById(tenantId.trim(), customerId);
            data = customer;
            message = customer == null
                    ? "未找到客户: " + customerId
                    : "客户查询成功: " + customer.get("customerName");
        } else {
            List<Map<String, Object>> customers = mapper.customers(tenantId.trim(), keyword, MAX_ROWS);
            data = customers;
            message = keyword != null
                    ? "找到 " + customers.size() + " 个匹配客户"
                    : "查询到 " + customers.size() + " 个客户";
        }

        String observation = String.format(
                "查询条件: ID=%s, 名称=%s, 过滤=%s",
                customerId == null ? "无" : customerId,
                customerName == null ? "无" : customerName,
                filter == null ? "无" : filter);
        return ToolResults.success(toolName(), traceId, data, message, observation);
    }
}
