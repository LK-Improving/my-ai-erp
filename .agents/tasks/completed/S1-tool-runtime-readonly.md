# S1 只读工具运行时骨架

- 状态：completed（仅目录与运行时骨架）
- 前置：S0
- 归属：主代理实施
- 决策依据：2026-11-30 拆解轮 Q2 / Q3 / Q9

## 目标

建立与 .NET 等价的工具目录、权限校验和只读执行入口，为聊天与工具网关共用。

## 范围

- 工具定义：`query_data`、`query_customer`、`query_sales_order`、`query_inventory`、`query_purchase_order`。
- 名称、描述、分类、风险级别、`requiresHumanApproval`、所需权限、入参 schema 对齐 .NET `Program.cs` 与 `ToolHandlers`。
- `ToolRegistry`、`PermissionGuard`（复用 `service/auth/RolePermissions`）、`ToolExecutionRuntime`（只读）、traceId 生成与日志钩子。
- `GET /api/tool-gateway/tools`，需 JWT。
- 不提供 execute；不接写工具；不持久化事件/追踪。

## 实现路径

- `backend/src/main/java/com/ainativeerp/model/tool/`：`ToolDefinition`、`ToolResult`、`RiskLevel`
- `backend/src/main/java/com/ainativeerp/service/tool/`：`ToolRegistry`、`ToolPermissionGuard`、`ToolExecutionRuntime`
- `backend/src/main/java/com/ainativeerp/controller/toolgateway/ToolGatewayController.java`
- 测试：`ToolRegistryTest`、`ToolGatewayToolsEndpointTest`

## 验收

1. tools 清单返回 5 个工具及全部元数据，字段与 .NET 一致。
2. 无 token 401。
3. 权限不足返回稳定错误码与可读消息。
4. 只读工具执行不写库、不回调 .NET。
5. `mvn -f backend/pom.xml -Dtest=ToolRegistryTest,ToolGatewayToolsEndpointTest test` 通过。

## 不在范围

execute、写工具、审批执行、事件/追踪持久化。

## 实施记录（2026-11-30）

- 新增 `model/tool/`：`ToolDefinition`、`ToolResult`、`RiskLevel`、`ToolIdentity`；`model/tool/vo/`：`ToolView`、`ToolListView`。
- 新增 `service/tool/`：`ToolRegistry`（登记 5 个只读工具）、`ToolPermissionGuard`（复用 `service/auth/RolePermissions`，空要求放行、`*` 全权、大小写不敏感、角色为空回退 userId）、`ToolExecutionRuntime`（traceId → 查目录 → 权限 → 只读处理器）、`ReadOnlyToolHandler`。
- 新增 `controller/toolgateway/ToolGatewayController` 与 `ToolsPaths`，`security/ToolGatewaySecurityConfiguration`，`exception/ToolGatewayFailures`，并在 `ApiExceptionHandler` 映射 403。
- `GET /api/tool-gateway/tools` 需试点 JWT 与允许名单，返回 `success/data/count`，排序先 `category` 再 `name`，与 .NET 一致。
- 与 .NET 的差异：只登记 S1 约定的 5 个只读工具，不是 .NET 全量目录；5 个工具的 `inputSchema` 与 .NET 一样为空字符串（.NET 由 `AIFunctionFactory` 运行时生成，未写进 `ToolDefinition`）；清单额外要求允许名单。
- 验证：`mvn -f backend/pom.xml -Dtest=ToolRegistryTest,ToolGatewayToolsEndpointTest -DargLine="-Djdk.attach.allowAttachSelf=true" test` 为 22 个测试、BUILD SUCCESS；`-Dtest=ErpApplicationStartupTest` 4 个通过。未连数据库、未起真实 JWT 环境做浏览器或外部调用对照，未实现任何只读业务处理器。

## 代码审查（2026-11-30）

方式：2 个独立上下文子代理并行、只读审查（需求与安全契约 / 行为与回归风险），不继承实施过程；主代理核对发现并对照 .NET `Program.cs`、`RolePermissionGuard.cs`、`ToolServices.cs` 与 V3 种子账号复核。**结论：无阻断或高等级问题。**

按影响排序，均无当前线上触发路径：

1. 中｜已确认差异｜`service/tool/ToolPermissionGuard.java:32-52`。Java 以令牌 `role` 优先并合并 `permission` 声明；.NET 只把 `userId` 当角色键（`RolePermissionGuard.cs:83-93`，网关传 JWT Name）。V3 种子 `admin`/`sales` 的用户名等于角色，故当前无差异；出现「用户名≠角色」账号时 Java 放行、.NET 拒绝，属放宽。**待定**：S2/S5 前用真实令牌定稿，并明确读取 `LoginService.ROLE_CLAIM`（命名空间 URI）。
2. 中｜已确认口径｜`ToolExecutionRuntime` 无 HTTP 入口。验收 3「权限不足稳定错误码」只在运行时单元层可复现；`GET /tools` 只校验允许名单。与 S1 范围自洽，验收应按「运行时级」理解。
3. 低｜测试缺口｜`ToolRegistryTest.java:42-62`、`ToolGatewayToolsEndpointTest.java:96-126` 只对 `query_sales_order`、`query_data` 做精确断言，其余 3 个工具靠通用断言。已逐项比对 `Program.cs`，5 个工具元数据与排序一致，非产品缺陷，但验收 1 的测试覆盖不全。
4. 低｜行为差异｜`ToolsPaths.java:13-17`。只匹配精确 GET；POST/HEAD/尾斜杠/大小写变体落到 `SecurityConfig` 全局 denyAll（403），.NET 路由大小写不敏感且容忍尾斜杠。前端无该接口调用方，影响低。
5. 低｜注释过强｜`ReadOnlyToolHandler.java:12-16`。「只读」是类型约定，实现仍可自行注入 Mapper 写库；当前无实现、无写路径。
6. 低｜疑似遗漏｜`frontend/config/config.ts` 未加 `/api/tool-gateway/**`。需求文档 §4.6 列了代理，S1 任务不含前端，且前端目前无调用方；S5 若需经代理再补。
7. 低｜潜在并发｜`ToolRegistry.java:21` 用 `LinkedHashMap` + 公开 `register`，非 .NET 的 `ConcurrentDictionary`。当前仅构造期注册；S2/S5 运行时注册需改并发容器或冻结。
8. 建议｜`ToolExecutionRuntime` 只 catch `RuntimeException`；handler 返回 null 会 NPE；空 message 会输出「工具执行失败: null」；重复 handler 名静默覆盖。均无现实触发。

已核对无问题：5 个工具元数据逐字段一致；清单字段/顺序/`count`/UTF-8 与排序正确；无 token 401 空体带 `WWW-Authenticate: Bearer`，名单外 403 可读；profile 门控与既有 `@Order(0)` 链互斥、未匹配仍走全局拒绝，无绕过；空 `List<ReadOnlyToolHandler>` 注入可行。

未覆盖：未在真实 JWT/PostgreSQL 环境做 HTTP 对照；未验证 .NET 对 HEAD/尾斜杠的真实响应；S1 无数据读取，未做多租户隔离验证。
