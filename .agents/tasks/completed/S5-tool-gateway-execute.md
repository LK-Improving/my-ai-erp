# S5 工具网关 execute（只读）

- 状态：completed
- 前置：S1
- 归属：主代理实施
- 决策依据：2026-11-30 拆解轮 Q2 / Q5 / Q9

## 目标

让外部 Agent / MCP 通过统一入口执行只读工具，身份与租户不可被参数覆盖。

## 范围

- `POST /api/tool-gateway/execute`，需 JWT。
- 仅开放 5 个只读工具。
- 身份取 JWT `Name` / `TenantId`；忽略请求体 `userId` / `tenantId`。
- 返回 `success/data/message/error/toolName/traceId/observation`。
- 写工具或未开放工具返回明确「本轮未开放」，不创建审批记录。

## 实现路径

- `controller/toolgateway/ToolGatewayController.java`（复用 S1）
- `service/tool/ToolExecutionRuntime.java`（补 execute 路径）
- 测试：`ToolGatewayExecuteEndpointTest`、`ToolTenantIsolationTest`

## 本轮复核：已关闭（completed，2026-12-02）

1. **按查询分支授权**：`QueryDataToolHandler` 注入 `ToolPermissionGuard`，按实际分支校验细粒度权限（客户 `Sales.Customer.Read`、销售/订单 `Sales.Order.Read`、产品 `Inventory.Read`、供应商 `Purchase.Supplier.Read`），权限不足返回 `PERMISSION_DENIED` 且不触达数据库。
2. **非法参数不放宽查询**：`ToolParameters` 对 `bool`、`intValue`（`limit`）、数字状态码、非标量 `text` 与日期顺序做严格校验；`QueryDataToolHandler` 拒绝无法识别的非空 `queryType`；`QueryCustomerToolHandler` 使 `filter` 参数生效，不再静默丢弃变成全量查询。
3. **关联行租户隔离与共享口径**：`ToolQueryMapper` 为 `inventory` 关联的 `Products`、`salesOrders` 关联的 `SalesOrderItems` 与 `Customers` 补齐租户 UUID 过滤，并明确三类口径（`SalesOrders`/`SalesOrderItems` 严格按租户 UUID；`InventoryBalances`/`Products`/`Customers` 隔离专属租户行并兼容空 UUID 共享行；`Suppliers`/`PurchaseOrders`/`Warehouses` 无 `TenantId` 列属跨租户共享表）。
4. **验证**：`ToolParametersTest`、`ToolQuerySqlTest`、`ToolGatewayExecuteEndpointTest` 与全套 AI 回归共 135 项运行、0 失败、0 错误（1 项既有跳过），BUILD SUCCESS。真实 PostgreSQL 关联行数据隔离待有库环境联调时复核。

## 验收

1. execute 只读工具成功并返回 traceId。
2. 未知工具、权限不足、参数非法分别返回稳定错误。
3. 两个租户令牌只能看到各自数据；请求体 tenantId 无效。
4. 写工具请求被拒绝且不写 `ToolApprovalRequests`。
5. 无 token 401。
6. `mvn -f backend/pom.xml -Dtest=ToolGatewayExecuteEndpointTest,ToolTenantIsolationTest test` 通过。

## 不在范围

写工具、审批后执行、MCP Server 改造。

## 实施记录（2026-11-30）

- `controller/toolgateway/ToolGatewayController.java`、`ToolsPaths.java`、`security/ToolGatewaySecurityConfiguration.java`：在 `postgres & sales-pilot` 下注册 `POST /api/tool-gateway/execute`，强制试点 JWT 与允许名单（无令牌 401，名单外 403「无权调用工具网关」），路径匹配大小写不敏感。
- 请求体校验：非 JSON 对象、空 `toolName`（返回 400 `{success:false,message:"toolName 不能为空"}`）、非对象 `parameters` 均返回 400。身份与租户只取 JWT `Name`、`TenantId`、角色（优先 `LoginService.ROLE_CLAIM`，回退 `role`）及 `permission` 声明，忽略请求体 `userId`/`tenantId`。
- `model/tool/vo/ToolExecuteView.java`：返回 `success/data/message/error/toolName/traceId/observation`，失败时附加稳定 `errorCode`（`TOOL_NOT_FOUND`、`TOOL_NOT_OPEN`、`PERMISSION_DENIED`、`INVALID_ARGUMENT`、`HANDLER_NOT_IMPLEMENTED`、`EXECUTION_FAILED`）。
- `service/tool/ToolExecutionRuntime.java`：拦截 .NET 已知写工具与未开放工具（含写前缀与非 LOW/需审批定义），返回 `TOOL_NOT_OPEN` 且明确提示「本轮未开放」，不写 `ToolApprovalRequests`；调用 handler 前剥离 `parameters` 中大小写无关的 `tenantId`/`userId`。
- `mapper/chat/ToolQueryMapper.java` 与 `service/tool/handler/Query*ToolHandler.java`：`InventoryBalances`、`Customers`、`SalesOrders` 查询强制带 `"TenantId" = CAST(#{tenantId,jdbcType=VARCHAR} AS uuid)` 过滤，并补齐 `customerId`/`productId`/`warehouseId` 与租户 UUID 校验（`Suppliers`、`PurchaseOrders` 在 schema `erp` 无 `TenantId` 列）。
- `frontend/config/config.ts`：新增 `isJavaToolGateway`，把 `GET /api/tool-gateway/tools` 与 `POST /api/tool-gateway/execute` 转到 Java。
- 验证：`mvn -f backend/pom.xml "-Dtest=ToolGatewayExecuteEndpointTest,ToolTenantIsolationTest,ToolGatewayToolsEndpointTest,ToolRegistryTest,ToolQuerySqlTest,ToolParametersTest,SpringAiChatAssistantTest,ChatEndpointTest,AgentEndpointTest,ErpApplicationStartupTest" "-DargLine=-Djdk.attach.allowAttachSelf=true" test` 为 69 项测试（其中 `ToolGatewayExecuteEndpointTest` 10 项、`ToolTenantIsolationTest` 3 项）、BUILD SUCCESS；`pnpm --dir frontend run tsc` 通过。未连真实 PostgreSQL、未在 `pnpm dev` 或 MCP Server 实测。

## 代码审查与修复（2026-11-30）

- 审查方式：1 个独立只读子代理审查改动，主代理核实 8 条发现后全部修复：
  1. `ToolQueryMapper`：`SalesOrders` 保持严格按 JWT 租户 UUID 过滤；`InventoryBalances`、`Customers` 兼容历史空 UUID（`00000000-...`）共享行同时隔离不同真实租户；关联表 `Warehouses`/`Customers`/`Suppliers` 补齐 `IsDeleted = FALSE`；显式记录 `PurchaseOrders`/`Suppliers` 表无 `TenantId` 列。
  2. `ToolsPaths` 与 `frontend/config/config.ts` 恢复与 Controller 一致的精确小写路径匹配，消除大写路径触发 MVC 500。
  3. `QueryDataToolHandler` 把租户校验移入各分支，修复 `"供应商产品"` 等复合词跳过 UUID 校验的问题。
  4. `ToolParameters.resolveTenantUuid` 将聊天匿名开发回退 `demo-tenant` 映射到空 UUID，避免破坏 `erp.chat.allow-anonymous-dev=true` 调试，同时不越权真实租户。
  5. `ToolGatewayController.execute` 接入 `AgentTraceService` 与 `AgentTraceContext`，返回的 `traceId` 可在 `GET /api/agent/AgentTrace/{traceId}` 查到完整步骤与状态。
  6. `ToolGatewayController.execute` 兼容 PascalCase 请求体字段（`ToolName`/`Parameters`），`ToolExecutionRuntime` 入口对 `toolName` 做 `trim`。
  7. 补齐大写路径、畸形 JSON/数组体、PascalCase+追踪联动、`query_customer(customerId)` 隔离、真实 `QueryDataToolHandler` 隔离与 `demo-tenant` 测试。
- 复验：`mvn -f backend/pom.xml "-Dtest=ToolGatewayExecuteEndpointTest,ToolTenantIsolationTest,ToolQuerySqlTest" "-DargLine=-Djdk.attach.allowAttachSelf=true" test` 为 24 项通过（`ToolGatewayExecuteEndpointTest` 13 项、`ToolTenantIsolationTest` 6 项、`ToolQuerySqlTest` 5 项）、BUILD SUCCESS；回归集（含 `ChatAnonymousEndpointTest` 等其余 8 个测试类 55 项）通过；`pnpm --dir frontend run tsc` 通过。
