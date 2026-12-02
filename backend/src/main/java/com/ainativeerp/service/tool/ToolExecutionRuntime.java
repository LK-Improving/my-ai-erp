package com.ainativeerp.service.tool;

import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.ainativeerp.model.tool.RiskLevel;
import com.ainativeerp.model.tool.ToolDefinition;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;
import com.ainativeerp.service.agent.AgentTraceContext;
import com.ainativeerp.service.agent.AgentTraceService;
import com.ainativeerp.service.approval.PurchaseDraftService;
import com.ainativeerp.service.approval.SalesDraftService;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 只读工具执行运行时，对齐 .NET ToolExecutionRuntime：生成 traceId → 查目录 → 权限校验 → 只读处理器。
 * 当处于活跃 AgentTrace 上下文时，自动把工具步骤、耗时和状态记入 AgentTraceService。
 * 运行时只接受 ReadOnlyToolHandler，清洗参数中的身份/租户覆盖字段，并拦截写工具或未开放工具（不写 ToolApprovalRequests）。
 */
@Component
@Profile("postgres & sales-pilot")
public class ToolExecutionRuntime {

    private static final Logger log = LoggerFactory.getLogger(ToolExecutionRuntime.class);

    /** .NET Program.cs 已登记但本轮未开放的工具（含写工具与未迁移的查询工具）。 */
    private static final Set<String> UNOPENED_KNOWN_TOOLS = Set.of(
            "create_quotation",
            "create_sales_order",
            "approve_sales_order",
            "approve_quotation",
            "create_purchase_order",
            "approve_purchase_order",
            "add_knowledge",
            "create_production_order",
            "manage_production_order",
            "expense_audit",
            "workflow_approval",
            "query_sales_report",
            "analyze_sales_trend",
            "query_quotation",
            "query_supplier",
            "query_stock_alert",
            "query_knowledge",
            "query_bom",
            "query_production_order",
            "query_employee",
            "query_attendance",
            "attendance_statistics",
            "query_salary",
            "query_leave",
            "query_pending_approvals",
            "query_invoice",
            "query_expense",
            "query_payment",
            "generate_report",
            "llm_answer");

    private static final List<String> WRITE_TOOL_PREFIXES = List.of(
            "create_", "approve_", "update_", "delete_", "manage_", "add_", "submit_", "cancel_", "reject_", "workflow_");

    private final ToolRegistry registry;
    private final ToolPermissionGuard permissionGuard;
    private final Map<String, ReadOnlyToolHandler> handlers;
    private final AgentTraceService traceService;

    public ToolExecutionRuntime(
            ToolRegistry registry, ToolPermissionGuard permissionGuard, List<ReadOnlyToolHandler> handlers) {
        this(registry, permissionGuard, handlers, null, null, null);
    }

    public ToolExecutionRuntime(ToolRegistry registry, ToolPermissionGuard permissionGuard,
                                List<ReadOnlyToolHandler> handlers, AgentTraceService traceService) {
        this(registry, permissionGuard, handlers, traceService, null, null);
    }

    private final SalesDraftService salesDrafts;
    private final PurchaseDraftService purchaseDrafts;

    @Autowired
    public ToolExecutionRuntime(ToolRegistry registry, ToolPermissionGuard permissionGuard,
                                List<ReadOnlyToolHandler> handlers, AgentTraceService traceService,
                                java.util.Optional<SalesDraftService> salesDrafts,
                                java.util.Optional<PurchaseDraftService> purchaseDrafts) {
        this.salesDrafts = salesDrafts == null ? null : salesDrafts.orElse(null);
        this.purchaseDrafts = purchaseDrafts == null ? null : purchaseDrafts.orElse(null);
        this.registry = registry;
        this.permissionGuard = permissionGuard;
        this.traceService = traceService;
        Map<String, ReadOnlyToolHandler> byName = new HashMap<>();
        for (ReadOnlyToolHandler handler : handlers) {
            byName.put(handler.toolName(), handler);
        }
        this.handlers = Map.copyOf(byName);
    }

    public ToolResult execute(String toolName, Map<String, Object> parameters, ToolIdentity identity) {
        long started = System.nanoTime();
        ToolResult result = invoke(toolName, parameters, identity);
        recordTrace(toolName, started, result);
        return result;
    }

    public ToolResult executeFromChat(String toolName, Map<String, Object> parameters, ToolIdentity identity) {
        boolean isSalesDraft = salesDrafts != null && SalesDraftService.TOOL.equals(toolName);
        boolean isPurchaseDraft = purchaseDrafts != null && PurchaseDraftService.TOOL.equals(toolName);
        if (!isSalesDraft && !isPurchaseDraft) {
            return execute(toolName, parameters, identity);
        }
        String traceId = UUID.randomUUID().toString();
        long started = System.nanoTime();
        ToolResult result;
        try {
            String id = isSalesDraft
                    ? salesDrafts.propose(identity, parameters)
                    : purchaseDrafts.propose(identity, parameters);
            String label = isSalesDraft ? "销售草稿" : "采购草稿";
            result = ToolResults.success(toolName, traceId, Map.of("proposalId", id),
                    "已生成" + label + "提案，不是订单。请到助手侧栏的审批面板核对并确认，之后由另一位授权人审批。", null);
        } catch (ResponseStatusException ex) {
            result = ToolResult.failure(toolName, traceId,
                    ex.getStatusCode() == HttpStatus.FORBIDDEN ? "PERMISSION_DENIED" : "INVALID_ARGUMENT", ex.getReason());
        } catch (RuntimeException ex) {
            log.error("创建草稿提案失败，tool={} traceId={}", toolName, traceId, ex);
            result = ToolResult.failure(toolName, traceId, "EXECUTION_FAILED", "创建草稿提案失败");
        }
        recordTrace(toolName, started, result);
        return result;
    }

    private ToolResult invoke(String rawToolName, Map<String, Object> parameters, ToolIdentity identity) {
        String toolName = rawToolName == null ? null : rawToolName.trim();
        AgentTraceContext.ActiveTrace active = AgentTraceContext.current();
        String traceId = active != null && "ToolGateway".equals(active.agentName())
                ? active.trace().traceId()
                : UUID.randomUUID().toString().replace("-", "");
        log.info("[ToolRuntime][{}] Executing tool: {}", traceId, toolName);

        ToolDefinition tool = registry.get(toolName);
        if (tool == null) {
            if (isUnopenedOrWriteTool(toolName)) {
                return ToolResult.failure(
                        toolName, traceId, "TOOL_NOT_OPEN", "工具本轮未开放: " + toolName + "（仅开放只读工具，不创建审批记录）");
            }
            return ToolResult.failure(toolName, traceId, "TOOL_NOT_FOUND", "工具未找到: " + toolName);
        }

        if (tool.requiresHumanApproval() || tool.riskLevel() != RiskLevel.LOW) {
            return ToolResult.failure(
                    toolName, traceId, "TOOL_NOT_OPEN", "工具本轮未开放: " + toolName + "（仅开放只读工具，不创建审批记录）");
        }

        boolean permitted = "query_knowledge".equals(toolName)
                ? permissionGuard.hasExplicitPermissions(identity, tool.requiredPermissions())
                : permissionGuard.hasAllPermissions(identity, tool.requiredPermissions());
        if (!permitted) {
            String required = String.join(", ", tool.requiredPermissions());
            return ToolResult.failure(
                    toolName, traceId, "PERMISSION_DENIED", "权限不足：执行工具 " + toolName + " 需要权限 [" + required + "]");
        }

        ReadOnlyToolHandler handler = handlers.get(toolName);
        if (handler == null) {
            log.warn("[ToolRuntime][{}] No handler found for tool: {}", traceId, toolName);
            return ToolResult.failure(toolName, traceId, "HANDLER_NOT_IMPLEMENTED", "工具处理器未实现: " + toolName);
        }

        try {
            Map<String, Object> safeParameters = sanitizeParameters(parameters);
            ToolResult result = handler.execute(safeParameters, identity, traceId);
            if (result == null) {
                return ToolResult.failure(toolName, traceId, "EXECUTION_FAILED", "工具执行失败: 返回结果为空");
            }
            return result;
        } catch (RuntimeException ex) {
            log.error("[ToolRuntime][{}] Tool execution failed: {}", traceId, toolName, ex);
            String detail = ex.getMessage() == null || ex.getMessage().isBlank()
                    ? ex.getClass().getSimpleName()
                    : ex.getMessage();
            return ToolResult.failure(toolName, traceId, "EXECUTION_FAILED", "工具执行失败: " + detail);
        }
    }

    private static boolean isUnopenedOrWriteTool(String toolName) {
        if (toolName == null || toolName.isBlank()) {
            return false;
        }
        String normalized = toolName.trim().toLowerCase(Locale.ROOT);
        if (UNOPENED_KNOWN_TOOLS.contains(normalized)) {
            return true;
        }
        for (String prefix : WRITE_TOOL_PREFIXES) {
            if (normalized.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Object> sanitizeParameters(Map<String, Object> parameters) {
        if (parameters == null || parameters.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            String key = entry.getKey();
            if (key == null) {
                continue;
            }
            String lower = key.toLowerCase(Locale.ROOT);
            if ("tenantid".equals(lower) || "userid".equals(lower)) {
                continue;
            }
            sanitized.put(key, entry.getValue());
        }
        return Collections.unmodifiableMap(sanitized);
    }

    private void recordTrace(String toolName, long startedNanos, ToolResult result) {
        if (traceService == null) {
            return;
        }
        AgentTraceContext.ActiveTrace active = AgentTraceContext.current();
        if (active == null) {
            return;
        }
        traceService.recordToolCall(
                active.trace(),
                toolName,
                active.agentName(),
                Duration.ofNanos(System.nanoTime() - startedNanos),
                result.success(),
                result.success() ? null : result.errorMessage());
    }
}
