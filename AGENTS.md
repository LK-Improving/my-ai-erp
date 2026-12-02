# My AI ERP 项目指引

## 项目事实

- 技术栈：Umi 4.7（内置 Vite）、React 18、TypeScript、Ant Design 5、pnpm；Java 21、Spring Boot 3.5.16、Maven、MyBatis-Plus、SQL Server JDBC。日常业务读写和 AI 请求走父目录的 ASP.NET Core Web API（`../src/AiNativeERP.WebApi`）。Java 在同时启用 `postgres` 与 `sales-pilot` 时提供销售快照、订单列表、履约详情，以及 `POST /api/auth/login`、`GET /api/auth/me`。登录读 schema `erp` 的 `LoginAccounts`，签发的 `TenantId` 是 UUID。主数据，以及库存流水、员工、考勤、采购订单、生产订单、BOM、发票、费用、付款这些精确列表 GET，还要再加 `master-data-pilot`。财务详情、状态命令、应收应付，人力写入、请假和工资，生产详情、状态命令、工单和领料，采购的供应商修改删除、订单状态命令和采购入库，库存的仓库写入、流水详情、库存移动和盘点，审计查询和统计、导入导出、履约确认，也在这组 profile 下注册。销售订单的创建、提交、审批和驳回与销售只读一起注册。四块看板的按日读取和刷新，以及 `POST /api/Dashboard/refresh-all`，与 `master-data-pilot` 一起注册。`POST /api/Customer` 和 `POST /api/Supplier` 也在这组 profile 下注册。`POST /api/Product` 也已注册。.NET 产品控制器仍然只有列表 GET。工具审批和 AI 预警也在这组 profile 下注册。聊天的非流式发送、SSE、历史和会话管理，以及 Agent 事件与追踪（内存版），也在 `postgres` 与 `sales-pilot` 下注册。开发代理把 send、stream、health、history、conversations 与 Agent 事件/追踪转到 Java。`POST /api/chat/analyze-dashboard` 与其余写入仍走 .NET。
- 入口：前端 `frontend/config/config.ts`、`frontend/config/routes.ts`、`frontend/src/app.tsx`；Java `backend/src/main/java/com/ainativeerp/ErpApplication.java`。`../frontend/` 是旧 React，只做行为对照。
- API 与文档：Java 试点契约是 `docs/delivery/java-react-refactor/pilot-api.yaml` 和 `docs/delivery/java-react-refactor/p2-sales-order.yaml`。来源优先级和 .NET 边界见 `.agents/docs/API.md`。

## 最小上下文

- 先读目标文件、直接调用处、关联样式或测试，以及下面路由到的规则。
- 跨模块、路由、接口、数据或架构变更前读 `.agents/repowiki.md`。涉及主仓库 .NET、旧前端或部署时，再读 [AiNativeERP 架构索引](../repowiki.md) 的对应部分。
- 保留工作区已有改动，只修改本次任务的写入范围。

## 任务交接

接手已有任务或在新会话继续项目时，先读 [`.agents/handoff.md`](.agents/handoff.md)，核对当前分支、未提交改动和最近的验收记录，再确认下一步。
首次开展任务且交接文件不存在时，按当前需求开始。

Lead 在阶段结束、暂停或移交时更新交接记录，写明已确认的决定、未完成事项、验证结果和下一步。

## 项目文档与任务

- 需求范围读 `.agents/docs/PRD.md`，细节以 `docs/delivery/` 里已有需求文档为准。
- 架构读 `.agents/docs/ARCHITECTURE.md` 和 `.agents/repowiki.md`。
- 接口读 `.agents/docs/API.md`，数据存储读 `.agents/docs/DATABASE.md`。
- 用 `.agents/tasks/` 跟踪的任务，文件一次只放在一个状态目录：`pending` → `in-progress` → `review` → `completed`。验收不通过则进入 `rejected`，返工时回到 `in-progress`。移动后同步 `.agents/docs/TASKS.md` 和 `.agents/docs/PROGRESS.md`。
- 已经在 `.agents/handoff.md` 或 `docs/delivery/` 里跟踪的工作保持原路径。`.agents/docs/TASKS.md` 只做索引，不另写一套矛盾状态。
- 本项目没有 OpenSpec 变更库。不要引用 OpenSpec 技能，除非以后仓库里出现对应存储并单独确认。

## 多 Agent 协作

- 派工前阅读本次相关的项目文档和任务来源。每个子代理只拿到该任务需要的目标、文档路径、上下文、任务标识、可写范围、依赖、验收标准、验证方式和回报要求。
- `TASKS.md`、`PROGRESS.md`、`handoff.md` 以及共享的 OpenSpec 任务文件（当前没有）只由主代理或指定的一名协调者，在复核证据之后更新。
- 每个任务文件在状态变更期间只有一个负责人。

## 按任务读取

| 任务 | 项目规则或技能 |
| --- | --- |
| 前端代码、路由、构建配置、测试配置或依赖 | [React 前端规则](.agents/rules/react-frontend.mdc)、[前端实现](.agents/skills/react-page-implementation/SKILL.md) |
| Java 源码、配置、测试或 Maven 依赖 | [Spring 后端规则](.agents/rules/spring-layer.mdc)、[后端交付](.agents/skills/api-backend-delivery/SKILL.md) |
| HTTP、Bearer、SSE 或试点契约 | [接口规则](.agents/rules/api-contract.mdc)、[接口文档转契约](.agents/skills/api-docs-to-contract/SKILL.md) |
| 需求整理、原型或界面规格 | [需求到设计](.agents/skills/prd-to-design/SKILL.md)、[原型到规格](.agents/skills/prototype-to-ui/SKILL.md) |
| 跨角色交付、联调或验收 | [产物交接规则](.agents/rules/artifact-handoff.mdc)、[联调验收](.agents/skills/integration-acceptance/SKILL.md) |

涉及意图路由、工具、RAG 或审批时，读主仓库 [AI 治理约束](../docs/zh/ai-governance.md)。涉及模块边界、入口或启动配置时，同步维护本项目架构索引，并核对主仓库索引中的相关条目。验收记录说明实际运行的命令、环境、结果和未验证项。

## 交付与验证

- 审查本次差异的范围、逻辑、接口影响和回归风险。
- 只运行与改动直接相关的检查。前端在 `frontend/` 使用 `pnpm run tsc`、`pnpm test`，单文件加 `pnpm test -- <路径>`；路由或构建入口变化时再 `pnpm build`。Java 在本目录使用 `mvn -f backend/pom.xml verify`，或加 `-Dtest=类名`。
- 最终说明变更、实际执行的验证和未验证项。只改治理文件时，不把未运行的构建或测试写成已通过。
