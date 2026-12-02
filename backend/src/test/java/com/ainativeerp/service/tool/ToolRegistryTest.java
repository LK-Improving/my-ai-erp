package com.ainativeerp.service.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import com.ainativeerp.model.tool.RiskLevel;
import com.ainativeerp.model.tool.ToolDefinition;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.model.tool.ToolResult;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ToolRegistryTest {

    private final ToolRegistry registry = new ToolRegistry();
    private final ToolPermissionGuard guard = new ToolPermissionGuard();

    private static ToolIdentity identity(String userId, String role, String... permissions) {
        return new ToolIdentity(userId, "tenant-1", role, List.of(permissions));
    }

    private static ToolDefinition definition(String name) {
        return new ToolDefinition(name, "描述", "Data", RiskLevel.LOW, false, List.of(), "");
    }

    @Test
    void registersFiveReadOnlyTools() {
        assertThat(registry.getAll()).hasSize(5);
        assertThat(registry.getAll()).extracting(ToolDefinition::name)
                .containsExactlyInAnyOrder(
                        "query_data",
                        "query_customer",
                        "query_sales_order",
                        "query_inventory",
                        "query_purchase_order");
    }

    @Test
    void metadataMatchesDotNetForSalesOrder() {
        ToolDefinition tool = registry.get("query_sales_order");

        assertThat(tool.description())
                .isEqualTo("查询销售订单列表，支持最近N笔、客户、日期、状态过滤；用户问最近/最新/明细/订单列表时优先使用");
        assertThat(tool.category()).isEqualTo("Sales");
        assertThat(tool.riskLevel()).isEqualTo(RiskLevel.LOW);
        assertThat(tool.requiresHumanApproval()).isFalse();
        assertThat(tool.requiredPermissions()).containsExactly("Sales.Order.Read");
        assertThat(tool.inputSchema()).isEmpty();
    }

    @Test
    void everyRegisteredToolIsReadOnlyAndLowRisk() {
        assertThat(registry.getAll()).allSatisfy(tool -> {
            assertThat(tool.riskLevel()).isEqualTo(RiskLevel.LOW);
            assertThat(tool.requiresHumanApproval()).isFalse();
            assertThat(tool.requiredPermissions()).hasSize(1);
            assertThat(tool.inputSchema()).isEmpty();
        });
    }

    @Test
    void missingToolIsNullAndNotPresent() {
        assertThat(registry.get("query_unknown")).isNull();
        assertThat(registry.has("query_unknown")).isFalse();
        assertThat(registry.get(null)).isNull();
    }

    @Test
    void duplicateRegistrationReplacesDefinitionLikeDotNet() {
        registry.register(new ToolDefinition(
                "query_data", "覆盖后的描述", "Data", RiskLevel.LOW, false, List.of("Report.Generate"), ""));

        assertThat(registry.getAll()).hasSize(5);
        assertThat(registry.get("query_data").description()).isEqualTo("覆盖后的描述");
    }

    @Test
    void blankToolNameIsRejected() {
        assertThatThrownBy(() -> registry.register(definition("  ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("工具名称不能为空");
        assertThatThrownBy(() -> registry.register(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("工具名称不能为空");
    }

    @Nested
    class PermissionGuard {

        @Test
        void emptyRequirementAlwaysPasses() {
            assertThat(guard.hasAllPermissions(null, List.of())).isTrue();
            assertThat(guard.hasAllPermissions(identity("nobody", "guest"), null)).isTrue();
        }

        @Test
        void adminRoleHasWildcard() {
            assertThat(guard.hasAllPermissions(identity("admin", "admin"), List.of("Sales.Order.Read"))).isTrue();
            assertThat(guard.hasAllPermissions(identity("admin", null), List.of("Purchase.Order.Read"))).isTrue();
        }

        @Test
        void salesRoleCoversItsOwnPermissions() {
            assertThat(guard.hasAllPermissions(
                    identity("sales", "sales"), List.of("Sales.Order.Read", "Sales.Order.Approve"))).isTrue();
            assertThat(guard.hasAllPermissions(identity("sales", "sales"), List.of("Inventory.Read"))).isFalse();
        }

        @Test
        void warehouseRoleIsDeniedSalesOrderRead() {
            assertThat(guard.hasAllPermissions(identity("wh", "warehouse"), List.of("Sales.Order.Read"))).isFalse();
            assertThat(guard.hasAllPermissions(identity("wh", "warehouse"), List.of("Inventory.Read"))).isTrue();
        }

        @Test
        void roleAndPermissionComparisonIsCaseInsensitive() {
            assertThat(guard.hasAllPermissions(identity("u", "SALES"), List.of("sales.order.read"))).isTrue();
        }

        @Test
        void tokenPermissionClaimGrantsEvenWithoutKnownRole() {
            assertThat(guard.hasAllPermissions(
                    identity("u", "guest", "Purchase.Order.Read"), List.of("Purchase.Order.Read"))).isTrue();
        }

        @Test
        void unknownIdentityIsDenied() {
            assertThat(guard.hasAllPermissions(null, List.of("Sales.Order.Read"))).isFalse();
            assertThat(guard.hasAllPermissions(identity("stranger", "guest"), List.of("Sales.Order.Read"))).isFalse();
        }
    }

    @Nested
    class ExecutionRuntime {

        private final ToolExecutionRuntime runtime = new ToolExecutionRuntime(registry, guard, List.of());

        @Test
        void unknownToolReturnsStableNotFound() {
            ToolResult result = runtime.execute("query_unknown", Map.of(), identity("admin", "admin"));

            assertThat(result.success()).isFalse();
            assertThat(result.toolName()).isEqualTo("query_unknown");
            assertThat(result.traceId()).matches("[0-9a-f]{32}");
            assertThat(result.errorCode()).isEqualTo("TOOL_NOT_FOUND");
            assertThat(result.errorMessage()).isEqualTo("工具未找到: query_unknown");
        }

        @Test
        void insufficientPermissionReturnsStableDenied() {
            ToolResult result = runtime.execute("query_sales_order", Map.of(), identity("wh", "warehouse"));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo("PERMISSION_DENIED");
            assertThat(result.errorMessage())
                    .isEqualTo("权限不足：执行工具 query_sales_order 需要权限 [Sales.Order.Read]");
        }

        @Test
        void permittedToolWithoutHandlerIsNotImplemented() {
            ToolResult result = runtime.execute("query_data", Map.of(), identity("admin", "admin"));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo("HANDLER_NOT_IMPLEMENTED");
            assertThat(result.errorMessage()).isEqualTo("工具处理器未实现: query_data");
        }

        @Test
        void readOnlyHandlerResultIsReturned() {
            ReadOnlyToolHandler handler = new ReadOnlyToolHandler() {
                @Override
                public String toolName() {
                    return "query_data";
                }

                @Override
                public ToolResult execute(
                        Map<String, Object> parameters, ToolIdentity identity, String traceId) {
                    return new ToolResult(
                            true, "query_data", traceId, Map.of("count", 1), "完成", null, null, false, null);
                }
            };
            ToolExecutionRuntime runtimeWithHandler = new ToolExecutionRuntime(registry, guard, List.of(handler));

            ToolResult result = runtimeWithHandler.execute("query_data", Map.of(), identity("admin", "admin"));

            assertThat(result.success()).isTrue();
            assertThat(result.traceId()).matches("[0-9a-f]{32}");
            assertThat(result.data()).isEqualTo(Map.of("count", 1));
            assertThat(result.message()).isEqualTo("完成");
        }

        @Test
        void handlerFailureBecomesExecutionFailed() {
            ReadOnlyToolHandler handler = new ReadOnlyToolHandler() {
                @Override
                public String toolName() {
                    return "query_data";
                }

                @Override
                public ToolResult execute(
                        Map<String, Object> parameters, ToolIdentity identity, String traceId) {
                    throw new IllegalStateException("boom");
                }
            };
            ToolExecutionRuntime runtimeWithHandler = new ToolExecutionRuntime(registry, guard, List.of(handler));

            ToolResult result = runtimeWithHandler.execute("query_data", Map.of(), identity("admin", "admin"));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo("EXECUTION_FAILED");
            assertThat(result.errorMessage()).isEqualTo("工具执行失败: boom");
        }
    }
}
