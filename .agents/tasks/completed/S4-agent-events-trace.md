# S4 Agent 事件与追踪（内存）

- 状态：completed（仅 Agent API 与内存追踪）
- 前置：S2、S1 的现有实现
- 归属：已独立复核。定向回归 Agent 23 项通过；不覆盖 S3 真实断连。
- 决策依据：2026-11-30 拆解轮 Q2 / Q4 / Q5

## 目标

提供与 .NET 等价的最近事件、订阅列表、手动触发和追踪查询。

## 范围

- `GET /api/agent/AgentEvent?limit=50`
- `GET /api/agent/AgentEvent/subscriptions`
- `POST /api/agent/AgentEvent/trigger`
- `GET /api/agent/AgentTrace?conversationId&limit=20`
- `GET /api/agent/AgentTrace/{traceId}`
- 内存有界：事件 100 条、追踪 200 条；重启丢失。
- 在聊天（`ChatService`、`ChatStreamService`）和工具执行（`ToolExecutionRuntime`）处埋点：经 `AgentTraceContext` 记录 agent/tool 步骤、耗时、状态。
- 全部需 JWT 与试点允许名单（与 .NET 不鉴权的偏差已在 2026-11-30 确认）。
- 前端开发代理 `frontend/config/config.ts` 新增 `isJavaAgent`（大小写不敏感）转发上述五条路由到 Java。

## 实现路径

- `model/agent/`：`AgentEvent`、`AgentStep`、`ToolCallStep`、`AgentTrace`、`TraceStatus` 及 `model/agent/vo/*`
- `service/agent/`：`AgentEventBus`、`AgentEventSubscriptions`、`AgentTraceService`、`AgentTraceContext`
- `controller/agent/`：`AgentPaths`、`AgentEventController`、`AgentTraceController`
- `security/AgentSecurityConfiguration.java`、`exception/AgentFailures.java`、`exception/ApiExceptionHandler.java`
- 埋点：`service/chat/ChatService.java`、`service/chat/ChatStreamService.java`、`service/tool/ToolExecutionRuntime.java`
- 代理：`frontend/config/config.ts`（`isJavaAgent`）
- 测试：`AgentEventBusTest`、`AgentTraceServiceTest`、`AgentEndpointTest`

## 验收

1. 触发事件后出现在最近事件（最新在前，上限 100 条淘汰最旧，按令牌租户隔离）；订阅列表包含与 .NET 一致的 5 个初始事件（`stock_alert`、`order_approved`、`payment_overdue`、`production_completed`、`approval_created`）。
2. 一次带工具聊天（`ChatService.send` 与 `AgentEndpointTest` 端到端链路）产生追踪，含 `agentSteps`（`ChatAssistant`）与 `toolSteps`（`query_inventory`）步骤、耗时及状态；流式失败/取消标记 `Failed`（不重复记步，已落库完成后 `done` 写失败不覆写为 `Failed`），按用户+租户隔离。
3. 未知或非本人/非本租户 `traceId` 返回 404 且消息为 `追踪 {traceId} 不存在`（保留原始大小写）。
4. 无 token 访问全部 5 个端点返回 401（空体 + `WWW-Authenticate: Bearer`）；允许名单外返回 403。
5. 任意大小写变体（PascalCase、全小写、驼峰等混合大小写）均可路由。

## 验证

- 2026-11-30 CR 复核修复后关联回归：`mvn -f backend/pom.xml "-Dtest=AgentEventBusTest,AgentTraceServiceTest,AgentEndpointTest,ChatServiceTest,ChatEndpointTest,ChatStreamEndpointTest,SpringAiChatAssistantTest,ToolRegistryTest,ErpApplicationStartupTest" "-DargLine=-Djdk.attach.allowAttachSelf=true" test`：67 项（其中 Agent 23 项：Endpoint 9、EventBus 6、TraceService 8），BUILD SUCCESS（本机 JDK 21.0.12）。
- 前端：`pnpm --dir frontend run tsc` 通过（exit 0）。
- 未连真实 PostgreSQL、模型或经 `pnpm dev` 启动真实代理验证。改完需重启 `pnpm dev`。这不是正式切流。

## 已知差异

- 全部 5 条 Agent 接口除强制 JWT 外，还叠加试点允许名单 `SalesPilotAllowList`（.NET 经 `Program.cs` 全局 `FallbackPolicy` 同样要求已认证用户，但无允许名单），并补充了租户/用户隔离（追踪按 `(userId, tenantId)` 隔离，事件按 `tenantId` 隔离）。
- `POST /api/agent/AgentEvent/trigger` 兼容 camelCase 与 PascalCase 字段名，对缺失/空白/非字符串 `eventName`、非字符串 `source`、非对象 `data` 及畸形 JSON 统一返回 400 `AgentMessageResponse`（.NET 缺省 `eventName` 为空字符串）。
- 追踪详情 VO 保留 .NET 的 `totalDuration` / `duration`（TimeSpan 字符串）与整数 `status`（0/1/2），同时补充 `totalDurationMs` / `durationMs` 便于前端和调用方读取。

## 不在范围

持久化（V4）、事件驱动 Agent 扩展。
