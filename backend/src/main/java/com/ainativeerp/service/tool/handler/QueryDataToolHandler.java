package com.ainativeerp.service.tool.handler;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.ainativeerp.mapper.chat.ToolQueryMapper;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;
import com.ainativeerp.service.tool.ReadOnlyToolHandler;
import com.ainativeerp.service.tool.ToolParameters;
import com.ainativeerp.service.tool.ToolPermissionGuard;
import com.ainativeerp.service.tool.ToolResults;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * query_data：按 queryType（或 entity）路由到客户、销售、产品、供应商或订单。只读，口径对齐 .NET QueryDataTool。
 * 按实际命中的查询分支校验细粒度数据权限；未提供 queryType 时走缺省客户分支，显式传入无法识别的 queryType 拒绝执行。
 */
@Component
@Profile("postgres & sales-pilot")
public class QueryDataToolHandler implements ReadOnlyToolHandler {

    private final ToolQueryMapper mapper;
    private final ToolPermissionGuard permissionGuard;

    public QueryDataToolHandler(ToolQueryMapper mapper) {
        this(mapper, new ToolPermissionGuard());
    }

    @Autowired
    public QueryDataToolHandler(ToolQueryMapper mapper, ToolPermissionGuard permissionGuard) {
        this.mapper = mapper;
        this.permissionGuard = permissionGuard == null ? new ToolPermissionGuard() : permissionGuard;
    }

    @Override
    public String toolName() {
        return "query_data";
    }

    @Override
    public ToolResult execute(Map<String, Object> parameters, ToolIdentity identity, String traceId) {
        final String queryType;
        final String filter;
        try {
            String rawType = ToolParameters.text(parameters, "queryType");
            if (rawType == null) {
                rawType = ToolParameters.text(parameters, "entity");
            }
            queryType = rawType;
            filter = ToolParameters.text(parameters, "filter");
        } catch (IllegalArgumentException ex) {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", ex.getMessage());
        }
        String type = queryType == null ? "" : queryType;
        String normalized = type.toLowerCase(Locale.ROOT);
        String tenantId = ToolParameters.resolveTenantUuid(identity == null ? null : identity.tenantId());

        Object data;
        String message;
        if (type.isEmpty() || contains(type, normalized, "客户", "customer")) {
            ToolResult denied = requireBranchPermission(identity, traceId, "客户", "Sales.Customer.Read");
            if (denied != null) {
                return denied;
            }
            if (tenantId == null) {
                return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "当前身份缺少有效的租户 UUID");
            }
            List<Map<String, Object>> customers = mapper.customers(tenantId, filter, 50);
            data = customers;
            message = "查询到 " + customers.size() + " 个客户";
        } else if (contains(type, normalized, "销售", "sales")) {
            ToolResult denied = requireBranchPermission(identity, traceId, "销售订单", "Sales.Order.Read");
            if (denied != null) {
                return denied;
            }
            if (tenantId == null) {
                return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "当前身份缺少有效的租户 UUID");
            }
            List<Map<String, Object>> orders = mapper.salesOrders(
                    tenantId, null, null, null, null, null, 20);
            data = orders;
            message = "销售数据查询成功";
        } else if (contains(type, normalized, "产品", "product")) {
            ToolResult denied = requireBranchPermission(identity, traceId, "产品库存", "Inventory.Read");
            if (denied != null) {
                return denied;
            }
            if (tenantId == null) {
                return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "当前身份缺少有效的租户 UUID");
            }
            List<Map<String, Object>> inventory = mapper.inventory(tenantId, null, null, false, 200);
            data = inventory;
            message = "产品数据查询成功";
        } else if (contains(type, normalized, "供应商", "supplier")) {
            ToolResult denied = requireBranchPermission(identity, traceId, "供应商", "Purchase.Supplier.Read");
            if (denied != null) {
                return denied;
            }
            List<Map<String, Object>> suppliers = mapper.suppliers(filter, 50);
            data = suppliers;
            message = "查询到 " + suppliers.size() + " 个供应商";
        } else if (contains(type, normalized, "订单", "order")) {
            ToolResult denied = requireBranchPermission(identity, traceId, "销售订单", "Sales.Order.Read");
            if (denied != null) {
                return denied;
            }
            if (tenantId == null) {
                return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "当前身份缺少有效的租户 UUID");
            }
            List<Map<String, Object>> orders = mapper.salesOrders(
                    tenantId, null, null, null, null, null, 50);
            data = orders;
            message = "查询到 " + orders.size() + " 个销售订单";
        } else {
            return ToolResult.failure(toolName(), traceId, "INVALID_ARGUMENT", "不支持的查询类型: " + type);
        }

        String observation = String.format(
                "查询类型: %s, 过滤条件: %s",
                queryType == null ? "缺省" : queryType,
                filter == null ? "无" : filter);
        return ToolResults.success(toolName(), traceId, data, message, observation);
    }

    private ToolResult requireBranchPermission(
            ToolIdentity identity, String traceId, String branchLabel, String permission) {
        if (permissionGuard.hasAllPermissions(identity, List.of(permission))) {
            return null;
        }
        return ToolResult.failure(
                toolName(),
                traceId,
                "PERMISSION_DENIED",
                "权限不足：查询" + branchLabel + "需要权限 [" + permission + "]");
    }

    private static boolean contains(String raw, String normalized, String chinese, String english) {
        return raw.contains(chinese) || normalized.contains(english);
    }
}
