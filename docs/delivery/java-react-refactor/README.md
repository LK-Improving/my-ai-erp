# AiNativeERP 重构 · 设计评审包

本目录记录设计、规划和旧系统基线。Java 骨架位于 `my-ai-erp/backend/`，销售快照试点仍按计划单独验收。用户确认：原型覆盖工作台、销售订单、AI 助手与审批；Java 和 .NET 分阶段共存，优先兼容现有 SQL Server 和 API。前端已是 React，本次保留 React，建议增量改造。

| 需求 | 评审基线 |
| --- | --- |
| REQ-01 工作台 | 先展示经营指标和待处理任务，能进入订单、AI 助手和审批。 |
| REQ-02 销售订单 | 筛选订单、查看单据和履约明细；原型模拟数据。 |
| REQ-03 AI 助手 | 区分查询结果、澄清和写操作草稿，草稿不是已执行。 |
| REQ-04 审批 | 查看草稿对象、变更和风险；模拟批准/拒绝及执行结果；不触发真实写入。 |
| REQ-05 迁移兼容 | 保留 React 技术路线；规划 Java/.NET 共存、API/JWT/SSE 兼容和 SQL Server 迁移回退。 |
| REQ-06 治理与发布 | 把权限、审计、幂等、切换及回滚验收列为上线前门槛。 |

在本地浏览器打开 [可点击原型](prototype.html)，无需启动 ERP 或登录。查看 [界面规范](ui-spec.md)、[重构计划](refactor-plan.md)、[需求](requirements.md) 与 [排期](schedule.md)。

上述文件用于业务试点评审，系统验收结果按各阶段记录。

## Java 看板分析

[OpenAPI 契约](dashboard-analysis.openapi.yaml)覆盖工作台、销售、库存和采购页面共用的 `POST /api/chat/analyze-dashboard`。Java 复用配置的对话模型，但不走通用助手工具或历史链。开发代理将 `/api/chat` 与 `/api/tool-gateway` 命名空间交给 Java，不回落到 .NET；Java 只接受已注册的接口。不改生产网关。

### 验收记录

- Windows / JDK 21.0.12：`mvn -B -f backend/pom.xml '-Dtest=DashboardAnalysisEndpointTest,Chat*Test,SpringAiChatAssistantTest,ConversationHistorySqlTest,Agent*Test,Tool*Test,ErpApplicationStartupTest' '-DargLine=-Djdk.attach.allowAttachSelf=true' test`，115 项通过。新接口测试启动真实 HTTP 容器、使用合成签名 JWT，将模型指向本机 HTTP 替身；验证了指标转发、无工具和身份字段、401/403/400、模型失败和空回答。未访问真实库或外部模型。
- Node 24.22.2 / pnpm 12.4.1：`pnpm --dir frontend run tsc`、`pnpm --dir frontend build`、`pnpm --dir frontend exec vitest run src/services/request/proxy.test.ts src/services/streaming/sse.test.ts` 通过（12 项）。四页、领域服务及 SSE 的定向回归 145 项通过，库存页的「刷新失败时保留上次库存数据与分析口径」达到 5 秒超时，单独复跑仍超时。
- 本机临时 PostgreSQL 18.4（独立端口、新集群，只运行 Flyway 与合成数据）、Java 三个 profiles、Umi `pnpm dev`，将 .NET 回退指向关闭的端口并将 `CHAT_ENDPOINT` 指向本机 HTTP 替身。经 Umi `POST /api/chat/analyze-dashboard` 返回 200 和预期分析。未逐页做浏览器联调，未验证生产切流、真实模型输出或真实业务数据。

## 2026-12-02 本地无 .NET 主流程验收

**结论：覆盖的主路径未依赖 .NET；初测发现的空库自动刷新及手动刷新故障已修复并通过复验。**

- 环境：Windows、Java 21.0.12、Umi 4.7.37、Chrome（Playwright）、隔离 `postgres:17-alpine`（17.11，回环端口 `18432`，Flyway V1–V7）。`mvn -o -B -f backend/pom.xml '-Dmaven.test.skip=true' package` 成功，未跑 Maven 测试；`java -jar backend/target/ainativeerp-backend-0.0.1-SNAPSHOT.jar` 在 `18380` 启用 `postgres,sales-pilot,master-data-pilot`，`pnpm --dir frontend dev` 在 `18300` 转到 Java。未启动旧 Web API 或 MCP；Umi 旧上游指向未监听的 `18399`。对照请求 `/api/__javaonly_fallback_control` 返回 504，Umi 记录 `ECONNREFUSED`；其余验收请求（包括看板错误）均有 Java Tomcat access log。
- 登录与销售（REQ-02/05）：经 Umi 代理调用真实 Java API，验证错误口令、未登录 401、成功登录和当前用户 200；用 Java 登录签发的会话进入 Chrome（未点浏览器登录表单）。在隔离库新建客户和商品，创建销售订单 → 提交 → 审批 → 列表及履约详情读取全部 200；列表状态 `Approved`、金额字符串 `"25.00"`，数据库状态 `2`、金额 `25.00`。未执行确认履约。
- 浏览器（REQ-01/02/03/05）：从合成快照读取仪表盘，打开销售、库存、采购、生产、人力、财务、AI 助手的首屏；库存等未种业务单据的模块只验证列表请求与空态，不代表已验写操作。最终 Chrome 采集 23 次 API 响应、19 个不同方法/路径（忽略查询参数），均为 200；此统计不含前置 API 检查和刻意触发的旧上游对照。AI 助手发送到真实 Java SSE，浏览器渲染本机模型替身回答，帧为 `meta`、`content`、`done`；历史 API 读回，数据库核对有 2 条消息。仪表盘 AI 分析返回 200 并渲染同一替身回执。无业务数据或提示词发往外部模型。
- 缺陷：无快照时 `GET /api/Dashboard/overview` 返回 404，触发 `POST /api/Dashboard/refresh-all`，后者在 Java 返回 500；补合成快照后只读恢复 200，刷新仍为 500。服务端在 [`DashboardMapper.java:21`](../../../backend/src/main/java/com/ainativeerp/mapper/dashboard/DashboardMapper.java#L21) 的静态 SQL 将字面量 `&lt;` 送到 PostgreSQL，报 `column "lt" does not exist`（修前 traceId `77`）。初测未修改业务代码，修复和空库复验见下。
- 修复复验（REQ-01/05）：`DashboardMapper` 的静态注解 SQL 改用原生 `<`、`<=`；新增 MyBatis `BoundSql` 回归，修前定向用例因 SQL 仍含 `&lt;` 失败。修后 `mvn -o -B -f backend/pom.xml '-Dtest=DashboardSqlTest,DashboardServiceTest,DashboardAnalysisEndpointTest' '-DargLine=-Djdk.attach.allowAttachSelf=true' package` 成功，17 项测试全部通过。使用新的隔离 PostgreSQL（Flyway V1–V7、四张快照表起初均为零行、不预置快照），Chrome 首次打开工作台记录 `GET overview 404 → POST refresh-all 200 → GET overview 200`；点「刷新数据」记录 `POST 200 → GET 200`。Tomcat 记录同一请求序列，旧上游对照仍为 504。数据库核对当日四张快照表各 1 行，手动刷新更新已有行，没有重复。未修改 API、鉴权或启动配置。
- 未验：带真实业务数据的看板聚合、真实模型、S6/S7 试点、独立 MCP、生产切流、其他业务写路径。

## 销售订单取消与库存预留真库验证

- 环境：Windows、Java 21.0.12、临时隔离 `postgres:17-alpine`（PostgreSQL 17.11）容器，使用合成身份和数据；测试经真实 Java HTTP 接口写入，并通过独立数据库连接核对提交状态。所有临时容器均在测试后清理，未连接共享库。
- 缺陷修复：跨业务库存并发审查发现 [`InventoryMapper.java:147`](../../../backend/src/main/java/com/ainativeerp/mapper/inventory/InventoryMapper.java#L147) 的 `addOnHand` 仅校验 `"QuantityOnHand" + #{delta} >= 0`，在调拨出库或盘点盘亏（`delta < 0`）与销售预留并发或先后执行时，可能把 `QuantityOnHand` 扣到低于 `QuantityReserved`。已补充 `AND (#{delta} >= 0 OR "QuantityOnHand" + #{delta} >= "QuantityReserved")`，允许正向入库/盘盈继续补货，同时阻止负向扣减侵入已预留库存，并在 `InventorySqlTest` 补充 SQL 回归断言。
- 事务与跨业务并发：`mvn -o -B -f backend/pom.xml -Dtest=SalesReservationPostgresHttpTest test`（显式注入临时容器与 nonce），**10 项通过、0 跳过**（Flyway 空库执行 V1–V8）。除原有 7 项（确认预留、取消及重复取消、预留/释放中途故障回滚、同单双请求确认/取消、确认与取消竞争、不同订单争抢同一余额）外，新增 3 项均通过 `InventoryBalances` 行锁强制重叠的跨业务并发：调拨完成出库 vs 订单预留（恰好一方成功，保持 `QuantityOnHand >= QuantityReserved >= 0` 且失败方回滚）、盘点审批盘亏 vs 订单预留（同上）、采购收货入库 vs 订单预留（双双提交且不丢更新）。
- V1–V7 历史数据原地升级 V8：`mvn -o -B -f backend/pom.xml -Dtest=SalesReservationUpgradePostgresHttpTest test`（独立临时容器与 nonce），**1 项通过、0 跳过**。先通过 Flyway 迁移至 V7 并写入历史草稿/待审/已审批/已取消订单及已有 `QuantityReserved = 4` 的库存余额，再启动应用原地升级到 V8。验证了 V1–V8 全部成功且历史行 `ReservationState` 保持 `NULL`、历史库存未变；历史草稿/待审/已审批订单取消返回 409 人工核对、历史草稿/待审订单确认返回 400 人工核对、历史已审批确认与已取消取消保持幂等、历史草稿仍可走工作流提交；升级后经 `POST /api/SalesOrder` 新建的订单带 `ReservationState = 'NONE'`，可正常预留并在取消后精确回落至历史原有预留量。
- 常规回归：`mvn -o -B -f backend/pom.xml "-Dtest=InventorySqlTest,InventoryServiceTest,PurchaseServiceTest,FulfillmentServiceTest,SalesOrderCommandTest,SalesReservationPostgresHttpTest,SalesReservationUpgradePostgresHttpTest" "-DargLine=-Djdk.attach.allowAttachSelf=true" test` 47 项通过、11 项默认跳过（两项真库测试未显式启用时不连接数据库）。
- 未验证：全量后端测试、前端与浏览器真实联调。

## S7 销售订单草稿试点

- 范围（REQ-03/04/06）：首个写工具 `create_sales_order`。只开放聊天创建提案；普通工具网关仍拒绝写入。申请人确认后，同租户另一位具有 `Workflow.Approve` 和 `Sales.Order.Approve` 的人才能批准或拒绝。申请人须有 `Sales.Order.Create`，执行时重查申请人账号与权限。JWT 与 Java `LoginAccounts` 的当前授权均须满足，不接受客户端身份覆盖。
- 启用：使用隔离 PostgreSQL 启动 `postgres,sales-pilot,master-data-pilot,sales-draft-pilot`，配置两个同租户试点账号和 JWT 允许名单。V4 新增 `erp."SalesDraftProposals"`，V5 增加租户、申请人和聊天请求 ID 的唯一约束；删除 `sales-draft-pilot` 后不再提供该工具或执行，保留现有记录。无共享、空 UUID 或别的租户主数据回退。不要把试点密钥、连接串填到仓库。
- 操作：在助手要求创建草稿并提供客户 UUID、商品 UUID、数量和两位小数单价；在全页「销售草稿」或侧栏「审批 → 销售草稿」核对后确认。第二位账号刷新同一面板，批准后查看订单号。执行只创建 `Draft` 订单，不提交、不占库存、不履约。不向旧服务转发。已有审批仍走原有接口，旧记录不接入执行。
- 契约：`GET /api/approval/sales-drafts` 返回本人提案及有权查看的同租户待审/已决记录（未过期待办优先，最多 50 条）；创建提案的聊天请求必须带 UUID `requestId`，同一次请求重放时复用该 ID，不同请求可提交相同内容。提案展示商品计量单位，审批时单位变更会拒绝执行。`POST /api/approval/sales-drafts/{id}/confirm|approve|reject` 不读取请求体。成功返回 `success/data`；401 未登录、403 权限不足或自批、404 不可见或试点未启用、409 过期/状态冲突。重复批准同一提案返回已落库回执；订单、订单行、决定人与订单号同事务保存。
- 验证：Windows/JDK 21、临时回环 PostgreSQL 18，Flyway V1–V5，全部使用合成数据。`mvn -B -o -f backend/pom.xml '-Dtest=SalesDraftPostgresTest,ApprovalServiceTest,SpringAiChatAssistantTest,ToolGatewayExecuteEndpointTest,ChatStreamEndpointTest,ChatEndpointTest' '-DargLine=-Djdk.attach.allowAttachSelf=true' test`（显式设置 `ERP_S7_ISOLATED_TEST_PORT`）41 项通过，覆盖同一请求并发复用、不同请求可创建同内容提案、计量单位变更阻止执行、网关拒绝、自批、跨租户、回执失败回滚与并发审批。前端 `tsc` 和审批面板、聊天会话及命令面板的 17 项定向测试通过。前端在当前页面中原样重发上一条未确认请求时复用 ID，正常收尾后的相同消息换新 ID；普通 HTTP 通过 `getRandomValues` 生成标准 UUID。此恢复范围不含页面重载、跨入口或多条失败请求。独立 Chrome 复验（临时 Umi 副本 + 本机 HTTP 替身）：丢响应原样重发请求体不变、SSE `done` 后同文新发换 ID、非回环 HTTP 无 `randomUUID` 仍发有效 UUID v4，三项通过。临时副本构建和类型检查通过；全量 Vitest 265 项通过，库存刷新失败、采购挂起防重各一项超时，未归因于 S7。2026-12-02 补齐真实模型端到端联调：启动隔离 `postgres:17-alpine` 容器（端口 15437，Flyway V1–V5）并加载父目录真实 DeepSeek（`deepseek-chat`）配置，执行 `RealModelSalesDraftIntegrationTest`（`-Ds7.real.postgres.port=15437`，默认跳过不阻塞离线构建）1/1 通过，覆盖健康检查、缺参澄清不建提案、非流式与 SSE 流式直接调用 `create_sales_order` 生成提案、同 `requestId` 重放幂等、工具网关直调拒绝（`TOOL_NOT_OPEN`）、申请人确认、自批 403、跨租户不可见/404、同租户另一授权人批准同事务创建 `Draft` 订单（`GET /api/SalesOrder` 可查、重复审批幂等回执）及拒绝不建单；联调中同步优化了系统提示词与工具描述，明确销售角色提供完整参数时无需先查库存。测后已销毁临时容器。未启动 .NET、未访问共享库、未切生产，现场业务验收与试点放行仍待确认。
