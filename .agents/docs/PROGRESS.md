# 进度

这里记录已经写明的里程碑和阻塞。没有命令输出的项不算本次复验。

## S7 首条写入试点

首个写工具为销售订单草稿，由 Java + PostgreSQL 承接，默认关闭。已完成隔离 PostgreSQL 并发防重验证及真实 DeepSeek（`deepseek-chat`）端到端联调；现场业务验收与试点放行尚未执行。详见 [S7 启用与验收](../../docs/delivery/java-react-refactor/README.md#s7-销售订单草稿试点)。

## 已有结果

这些结果来自 [README](../../README.md) 和 [交接记录](../handoff.md) 引用的历史验收，不是本次治理初始化重跑的。

| 里程碑 | 记录 | 未关闭项 |
| --- | --- | --- |
| Umi 前端独立验收 | 父仓库 `docs/delivery/umi4-frontend/qa-report.md` | 真实上游、生产网关未验收 |
| 经营台账视觉改版 | 父仓库 `docs/delivery/umi4-frontend/visual-alignment.md` | 交接记录写明完整测试仍有 5 项采购用例超时 |
| Java 销售快照与订单试点 | `docs/delivery/java-react-refactor/p1-verification/`、`p2-verification/` | 产品目录可见性断言失败；订单行产品名为空 |
| React 与 Java 联调 | `docs/delivery/java-react-refactor/p2-verification/react-java-integration.md` | 同上；使用隔离环境 |

## 阻塞

- 主数据只读的 Java 代码和前端路径测试已落地。2026-11-27 隔离对照、路径回切和四个页面的真实服务核对退出码都是 0。`lists` 模式只把四条列表转到 Java，其余读取和写入仍走 .NET。开发代理和正式入口未改。见 [交接记录](../handoff.md)。
- 正式流量切换、写入归属和旧服务退役都要单独签认。
- 开发代理的登录已改读共享 PostgreSQL schema `erp` 的 `LoginAccounts`。写入和未迁移领域仍走 .NET 与 SQL Server。Java 销售和主数据只读也查这个 schema。见 [DATABASE.md](DATABASE.md)。已入库的日常 API OpenAPI 路径仍待确认。见 [API.md](API.md)。

## 本次

2026-12-02 完成 S7 补全计划（Phase 1–5）：
- **Phase 1（工程测试与试点放行清单）**：`RealModelSalesDraftIntegrationTest` 补齐 `@AfterEach` 隔离清理（与 `SalesDraftPostgresTest` 同库串行合跑 2/2 通过）；新增 `frontend/src/features/tool-approval/SalesDrafts.test.tsx`（4/4 通过）；新增试点放行与回滚检查表 `docs/delivery/java-react-refactor/s7-pilot-rollout-checklist.md`（不改默认关闭开关）。
- **Phase 2（真机浏览器 + 真实 DeepSeek 双账号 UI 全链路联调）**：启动隔离 PostgreSQL（`15441`）、Java 后端（`postgres,sales-pilot,master-data-pilot,sales-draft-pilot` + 真实 DeepSeek）与 Umi 开发服务（`8000`），真实 Chrome Playwright 脚本完成：`sales` 登录 → AI 助手流式触发真实 DeepSeek 创建销售草稿提案 → 「销售草稿」抽屉核对客户/商品/单位（`台`）/单价（`200.00`）并确认送审（自批按钮隐藏）→ 独立上下文 `admin` 登录批准生成 `SO-20261202-D8D906` → 「销售管理」页核对单号、客户与草稿状态可见。测后已销毁临时进程与容器。
- **Phase 3（S4 Agent 事件与追踪 PostgreSQL 持久化）**：新增 Flyway `V6__agent_events_and_traces.sql`、`AgentTelemetryMapper`、`AgentTelemetryStore`，在 `AgentSecurityConfiguration` 补 `@MapperScan`，`AgentEventBus` 与 `AgentTraceService` 同步持久化并在无库单测下优雅降级；`AgentTelemetryPostgresTest` 等 29 项测试全过，验证模拟重启清空内存后事件与追踪按租户/用户隔离完整读回。
- **Phase 4（扩展高频 AI 写工具：采购订单草稿）**：新增 Flyway `V7__purchase_draft_proposals.sql`、`PurchaseDraftMapper/Service/Controller`（独立 `purchase-draft-pilot` profile，默认关闭），接入 `ChatToolCatalog`、`ToolExecutionRuntime.executeFromChat`（普通网关直调仍拒绝 `TOOL_NOT_OPEN`）与 `ApprovalPaths`；前端新增 `PurchaseDrafts.tsx`、`PurchaseDrafts.test.tsx` 并接入 `ApprovalPanel` 与 `AIAssistant`。隔离 PostgreSQL `PurchaseDraftPostgresTest`（1/1）、前端审批/草稿测试（12/12、`tsc` 0 错）及真机 Chrome + Umi + Java + 真实 DeepSeek 双账号 UI 全链路联调（`purchase` 建提案确认 → `admin` 批准生成 `PO202612028723` → 采购管理页核对草稿状态）均已通过，测后已销毁临时进程与容器。

2026-12-02 推进 S7 真实模型端到端联调：
- 新增 `controller/approval/RealModelSalesDraftIntegrationTest`（默认跳过，经 `-Ds7.real.postgres.port=...` 与 `DEEPSEEK_API_KEY` 显式启用），在隔离 `postgres:17-alpine` 容器（端口 15437，Flyway V1–V5）+ 父目录真实 DeepSeek（`deepseek-chat`）上完成端到端闭环（1/1 通过，BUILD SUCCESS）：
  - 覆盖 `GET /api/chat/health`（不含密钥）、缺参澄清不盲猜建提案、非流式 `POST /api/chat/send` 与 SSE `POST /api/chat/stream` 直接调用 `create_sales_order` 生成提案、同 `requestId` 重放幂等、普通工具网关 `POST /api/tool-gateway/execute` 拒绝直调（`TOOL_NOT_OPEN`）、确认前审批人不可见/404、申请人确认、自批 403、跨租户不可见/404、同租户另一授权人批准同事务创建 `Draft` 订单（`Status=0`、总金额 `376.50`、重复审批回执幂等、`GET /api/SalesOrder` 可查）及拒绝不建单。
- 联调排查与优化：实测发现销售角色（无 `Inventory.Read`）触发提案时，模型会先调 `query_inventory` 被拒而中止提案；优化 `SpringAiChatAssistant` 系统提示词与 `ChatToolCatalog` 工具描述，明确完整参数时直接调用 `create_sales_order`（服务端校验主数据，无需先查库存），优化后非流式与 SSE 均单次工具调用稳定成功。
- 离线回归：`mvn -B -o -f backend/pom.xml "-Dtest=RealModelSalesDraftIntegrationTest,SalesDraftPostgresTest,ApprovalServiceTest,SpringAiChatAssistantTest,ToolGatewayExecuteEndpointTest,ChatStreamEndpointTest,ChatEndpointTest,ErpApplicationStartupTest" "-DargLine=-Djdk.attach.allowAttachSelf=true" test` 共 50 项运行、0 失败、0 错误（2 项真实隔离测试默认跳过），BUILD SUCCESS。测后已销毁临时 PostgreSQL 容器；未改前端代码，未切生产，现场业务验收与试点放行仍待确认。

2026-12-02 推进 S6 知识库状态与导入对齐：
- 抽取共享 `service/knowledge/KnowledgeVectorClient`（`QueryKnowledgeToolHandler` 复用），新增 `KnowledgeService`、`controller/knowledge/KnowledgeController`、`KnowledgePaths` 和 `security/KnowledgeSecurityConfiguration`，在 `postgres & sales-pilot` 下注册 `GET /api/knowledge/status` 与 `POST /api/knowledge/import?clearFirst=...`。
- 强制 JWT + 允许名单 + 显式 `Knowledge.Read` / `Knowledge.Write`；严格限定在 `ERP_KNOWLEDGE_COLLECTION` 独立集合内，按 `tenantId + knowledge_article` 隔离，`clearFirst=true` 只清理当前租户文章；未配置集合时返回 503。
- 前端开发代理 `frontend/config/config.ts` 新增 `isJavaKnowledge` 转发上述两条路径（`proxy.test.ts` 8 项通过、`tsc` 通过）。
- 真实 Qdrant 联调（2026-12-02）：启动隔离 `qdrant/qdrant:v1.13.2` 容器（端口 16333）并加载父目录 SiliconFlow `BAAI/bge-m3`（1024 维）配置，执行 `RealQdrantKnowledgeIntegrationTest`（1/1 通过，BUILD SUCCESS）：完成真实建集合 → 租户 A 导入 6 篇默认中文制度 → 租户 B `clearFirst=true` 导入 1 篇专属文档 → 双租户 `status` 计数隔离（6 vs 1）→ `query_knowledge` 真实语义检索分别精准命中本租户首条且无跨租户泄露（182ms / 131ms）。测后已销毁临时容器。
- 后端验证：`mvn -B -f backend/pom.xml "-Dtest=Knowledge*Test,Tool*Test,AiPropertiesTest,ErpApplicationStartupTest" "-DargLine=-Djdk.attach.allowAttachSelf=true" test` 共 69 项运行、0 失败、0 错误，BUILD SUCCESS（其中 `KnowledgeImportAndStatusEndpointTest` 用内存态 Qdrant + Embedding HTTP 替身验证导入 → 状态 → 检索 → 跨租户隔离闭环）。

2026-12-02 关闭 S2、S3、S5 复核遗留项并移入 `completed/`：
- **S2**：`ChatIdentityResolver.resolve` 移除未使用的外部身份参数，匿名开发模式固定落回 `demo-user`/`demo-tenant`（无角色/权限），`ChatAnonymousEndpointTest` 验证无法读写或删除外部用户会话；`ConversationHistoryStore` 新增 `addExchange`，`DatabaseConversationHistoryStore.addExchange` 单一 `@Transactional` 原子写入会话 + `user` + `assistant`，`ChatService.send` 改调 `addExchange` 防止失败部分落库。
- **S3**：`SpringAiChatAssistant.readRound` 改用 `Flux.subscribe` + 轮询队列，客户端断开或超过单轮有限超时立即 `dispose()` 上游订阅；`ChatStreamController` 将 `AsyncContext` 改为有限超时；补齐阻塞流主动取消/超时与提交点前后断连验证（`SpringAiChatAssistantTest`、`ChatStreamServiceTest`）。
- **S5**：`QueryDataToolHandler` 注入 `ToolPermissionGuard` 按分支校验细粒度权限（客户 `Sales.Customer.Read`、销售/订单 `Sales.Order.Read`、产品 `Inventory.Read`、供应商 `Purchase.Supplier.Read`）；`ToolParameters` 严格校验布尔、正整数 `limit`、合法状态码、标量文本和日期顺序，`QueryDataToolHandler` 拒绝未知非空 `queryType`，`QueryCustomerToolHandler` 使 `filter` 生效；`ToolQueryMapper` 为 `Products`、`SalesOrderItems`、`Customers` 关联行补齐租户过滤并明确共享口径。
- **验证**：`mvn -B -f backend/pom.xml "-Dtest=Chat*Test,SpringAiChatAssistantTest,ConversationHistory*Test,Tool*Test,Agent*Test,Approval*Test,SalesDraft*Test,DashboardAnalysis*Test,ErpApplicationStartupTest" "-DargLine=-Djdk.attach.allowAttachSelf=true" test` 135 项运行、0 失败、0 错误（1 项既有跳过），BUILD SUCCESS。未在本轮连接真实 PostgreSQL 验证关联行或连接外部模型实测。

S6/S7 开始推进：S6 增加可选的只读知识检索；S7 收紧现有审批租户、经办人、审批权限、过期判断及开发分流，但不执行写工具。S6 和 S7 分别独立 CR。Windows/JDK 21：`mvn -B -f backend/pom.xml '-Dtest=ApprovalServiceTest,KnowledgeSearchEndpointTest,AiPropertiesTest,Chat*Test,SpringAiChatAssistantTest,Tool*Test,ErpApplicationStartupTest' '-DargLine=-Djdk.attach.allowAttachSelf=true' test` 103 项通过（Embedding/Qdrant 使用本机合成 HTTP 替身）。`pnpm --dir frontend run tsc`、`pnpm --dir frontend exec vitest run src/services/request/proxy.test.ts`（6 项）、`pnpm --dir frontend build` 通过。未验证真实 Qdrant/Embedding、审批数据库并发、现网路由和自动执行。见[交接](../handoff.md)。

S1（目录与骨架）及 S4（Agent API 与内存追踪）通过独立复核并关闭；S2/S3/S5 保留 review。聊天和工具网关的开发代理已统一由 Java 裁决，避免回退到旧服务。隔离 PostgreSQL 验证了 S2 重启后历史仍在；S2 的匿名身份与失败事务、S3 的真实断连与超时、S5 的分支授权、参数校验和行级数据归属仍未验收。S6/S7 不变。

Java 已实现 `POST /api/chat/analyze-dashboard` 并接入 Umi 开发代理；复用配置的模型，强制 JWT，不调用工具、不写会话。模型由本机 HTTP 替身验证，尚未访问真实数据或外部模型。前端生产构建通过；库存页一条既有超时仍可复现。[契约与验收](../../docs/delivery/java-react-refactor/README.md#java-看板分析)。

2026-11-30 完成 S5 工具网关 execute 与 CR 修复（待复核）。在 `postgres & sales-pilot` 下注册 `POST /api/tool-gateway/execute`，强制试点 JWT 与允许名单（无令牌 401，名单外 403），路径与前端 `isJavaToolGateway` 保持精确小写一致。身份与租户只取 JWT `Name`/`TenantId`/角色/权限声明，忽略请求体 `userId`/`tenantId`（兼容 PascalCase 字段名），运行时同时剥离 `parameters` 中的 `tenantId`/`userId` 并写入 `AgentTraceService`（返回的 `traceId` 可经 `AgentTrace` 查询）。返回 `success/data/message/error/toolName/traceId/observation`（失败时附加稳定 `errorCode`）。仅开放 5 个只读工具，已知写工具与未开放工具返回 `TOOL_NOT_OPEN`（「本轮未开放」），不写 `ToolApprovalRequests`。`ToolQueryMapper` 对 `SalesOrders` 严格按 JWT 租户 UUID 过滤，对 `InventoryBalances`/`Customers` 兼容历史空 UUID 行同时隔离不同真实租户，并补齐关联表软删过滤；匿名开发 `demo-tenant` 映射为空 UUID。复验：`ToolGatewayExecuteEndpointTest`（13 项）、`ToolTenantIsolationTest`（6 项）、`ToolQuerySqlTest`（5 项）全部通过，其余 8 个工具/聊天/Agent/启动回归测试类 55 项通过；`pnpm --dir frontend run tsc` 通过。未连真实 PostgreSQL 或经 `pnpm dev`/MCP 实测。见 [S5 任务](../tasks/review/S5-tool-gateway-execute.md)。

2026-11-30 完成 S4 Agent 事件与追踪（待复核）。在 `postgres & sales-pilot` 下注册 `GET /api/agent/AgentEvent`、`GET /api/agent/AgentEvent/subscriptions`、`POST /api/agent/AgentEvent/trigger`、`GET /api/agent/AgentTrace` 和 `GET /api/agent/AgentTrace/{traceId}`（同时接受全小写路径）。全部强制 JWT 与允许名单，无令牌 401，名单外 403。内存有界：`AgentEventBus` 上限 100 条（最新在前，启动预注册与 .NET 一致的 5 个事件订阅，单个处理器异常仅记日志不阻断），`AgentTraceService` 上限 200 条（未知 `traceId` 返回 404「追踪 {id} 不存在」）。在 `ChatService`、`ChatStreamService` 和 `ToolExecutionRuntime` 通过 `AgentTraceContext` 埋点，记录 `ChatAssistant` 与只读工具的步骤、耗时和状态。开发代理 `frontend/config/config.ts` 新增 `isJavaAgent` 转发上述路由。`mvn -f backend/pom.xml "-Dtest=AgentEventBusTest,AgentTraceServiceTest,AgentEndpointTest" "-DargLine=-Djdk.attach.allowAttachSelf=true" test` 为 17 项、BUILD SUCCESS；含聊天/工具/启动的回归测试 61 项通过；前端 `pnpm run tsc` 通过。未连真实库、模型或经 `pnpm dev` 实测。见 [S4 任务](../tasks/completed/S4-agent-events-trace.md)。

2026-11-30 完成 S3 聊天 SSE（待复核）。`POST /api/chat/stream` 在 `postgres & sales-pilot` 下注册。事件顺序是 `meta`、零段或多段 `content`、`done`；模型异常发 `error`。无令牌 401、名单外 403，都发生在事件之前。工具轮次不推事件，最终回答用 Spring AI `stream` 逐 token 写出，每个事件 `flushBuffer`。开流先写 user；取消或异常不写 assistant；正文完整后才写 assistant，然后发 `done`。开发代理把 stream、history、conversations 一并转到 Java，`/api/chat/analyze-dashboard` 仍走 .NET。代理对 stream 去掉 `Content-Length`。`mvn -f backend/pom.xml -Dtest=ChatStreamEndpointTest,SpringAiChatAssistantTest,ConversationHistorySqlTest,ChatEndpointTest -DargLine=-Djdk.attach.allowAttachSelf=true test` 为 20 项、BUILD SUCCESS。`pnpm test -- src/services/streaming/sse.test.ts` 7 项通过，`pnpm run tsc` 通过。未连真实 PostgreSQL、模型或浏览器，也没有经 `pnpm dev` 对真实流做逐包计时。审查后再修两点：工具轮次里先出现的正文在确认有工具调用后丢弃，不推也不落库；客户端断开由异步监听标出，读模型流、执行工具和写 assistant 之前都会停。已在跑的只读 SQL 不中断。重跑 `ChatStreamEndpointTest,SpringAiChatAssistantTest,ChatEndpointTest` 为 18 项、BUILD SUCCESS。见 [S3 任务](../tasks/review/S3-chat-sse.md)。

2026-11-30 完成 S2 聊天最小闭环（待复核）。在 `postgres & sales-pilot` 下注册 `POST /api/chat/send`、`GET/DELETE /api/chat/history/{id}` 和 conversations 六类路由；身份取 JWT Name/TenantId，允许名单外 403，`erp.chat.allow-anonymous-dev=true` 时才回退 demo 身份。编排用 Spring AI 1.1.5 OpenAI 兼容客户端，把 5 个只读工具 schema 交给模型，关闭内部执行后手动最多 4 轮、单工具最多 2 次，经 `ToolExecutionRuntime` 执行 `query_data`/`query_customer`/`query_sales_order`/`query_inventory`/`query_purchase_order` 并回填。会话与历史读写 `erp."ConversationSessions"`/`"ConversationMessages"`，标题截断 50，首条用户消息补会话；所有会话与历史语句都带 `UserId` + `TenantId`，比 .NET 更严。当时前端 `isJavaChat` 只把 send 和 health 转到 Java，历史和会话留在 .NET。S3 已把 stream、history、conversations 一起转到 Java。审查修复：模型调用不重试；匿名开发身份用 admin 角色；健康检查无令牌返回 401；订单工具按名称、日期和状态名过滤，状态在 Java 里解析成整数；畸形 JSON 返回 400；会话 ID 冲突时不写孤儿消息。`mvn -f backend/pom.xml -Dtest=ChatServiceTest,ChatEndpointTest,ConversationHistorySqlTest,SpringAiChatAssistantTest,ChatAnonymousEndpointTest,ErpApplicationStartupTest -DargLine="-Djdk.attach.allowAttachSelf=true" test` 全部通过（聊天测试 20 项 + history SQL 4 项 + 工具 SQL 3 项 + 启动 4 项）；`pnpm run tsc` 通过。未连真实 PostgreSQL、模型密钥或浏览器；`mvn package` 的 repackage 被本机文件锁阻塞。见 [S2 任务](../tasks/review/S2-chat-minimal.md)。

2026-11-30 完成 S1 只读工具运行时骨架（待复核）。新增 `model/tool`、`service/tool`（`ToolRegistry`、`ToolPermissionGuard`、`ToolExecutionRuntime`、`ReadOnlyToolHandler`）和 `controller/toolgateway`，在 `postgres & sales-pilot` 下注册 `GET /api/tool-gateway/tools`，复用销售 JWT 与允许名单，返回 .NET 同形的 `success/data/count`。目录只含 5 个只读工具，`inputSchema` 与 .NET 一样为空字符串；未提供 execute，未实现业务处理器，未接聊天。`mvn -f backend/pom.xml -Dtest=ToolRegistryTest,ToolGatewayToolsEndpointTest -DargLine="-Djdk.attach.allowAttachSelf=true" test` 为 22 个测试、BUILD SUCCESS；`ErpApplicationStartupTest` 4 个通过。未连库、未做浏览器或外部调用对照。

2026-11-30 完成 S0 模型配置对齐与冒烟（已复核，completed）。`backend/src/main/resources/application.yml` 新增 `erp.ai.chat|embedding|ollama|qdrant`，沿用 .NET 同名环境变量；`config/AiProperties` 在所有 profile 下绑定并在启动时拒绝非法 provider，缺 key 不阻断；`controller/chat/ChatHealthController` 在 `postgres & sales-pilot` 下注册 `GET /api/chat/health`，复用销售 JWT 与允许名单，缺密钥返回 503，响应不含密钥。`mvn -f backend/pom.xml -Dtest=AiPropertiesTest,ChatHealthEndpointTest test` 为 12 个测试、BUILD SUCCESS；`ErpApplicationStartupTest` 4 个通过。已补环境变量名经 `application.yml` 的端到端绑定测试，并对空 `CHAT_MODEL`/`CHAT_ENDPOINT` 做 .NET 同款回退。本机 JDK 21 的 Mockito 需 `-Djdk.attach.allowAttachSelf=true` 才能跑 `@SpringBootTest`。没有连真实 .NET 或模型做运行时对照。

2026-11-30 完成 AI 能力迁移的拆解决策轮。聊天、Agent 事件/追踪、知识库、工具网关按 S0–S5 切片登记在 `.agents/tasks/pending/`；模型配置沿用 .NET 同名环境变量，不改 .NET 代码；工具审批仍只改状态；知识库（S6）与写执行（S7）延后。未改业务代码，未跑构建或测试。

2026-11-27 把开发 SQL Server 的表和行迁到共享 PostgreSQL 的 schema `erp`。Flyway 版本 1 和 2 都成功。`public` 仍是 12 张移动端表。SQL Server 只读，没有改结构或数据。`mvn -f backend/pom.xml -Dtest=ErpApplicationStartupTest,PostgresProfileTest,ErpSchemaMigrationSqlTest test` 为 BUILD SUCCESS。Java 业务读取没有切换。
