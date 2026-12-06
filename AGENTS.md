# My AI ERP 项目指引

## 项目事实

- 技术栈：Umi 4.7（内置 Vite）、React 18、TypeScript、Ant Design 5、pnpm；Java 21、Spring Boot 3.5.16、Maven、MyBatis-Plus、PostgreSQL（schema `erp`，由 Flyway 维护）。本项目已完全从旧版 .NET 架构重构为独立的前后端工程，所有业务读写、认证、看板、审批与 AI 能力均由 `backend/` Java 服务提供。启用 `postgres` 与 `sales-pilot` 时提供销售快照、订单列表、履约详情、销售订单创建/提交/审批/驳回/取消、`POST /api/auth/login`、`GET /api/auth/me`、工具审批、AI 预警、聊天（非流式发送、SSE、历史、会话管理与看板分析）以及 Agent 事件与追踪（V6 PostgreSQL 持久化）。登录读 schema `erp` 的 `LoginAccounts`，签发的 `TenantId` 是 UUID。再加 `master-data-pilot` 时提供主数据与库存流水、员工、考勤、采购订单、生产订单、BOM、发票、费用、付款的列表及详情/状态命令/写入（含财务应收应付、人力请假与工资、生产工单与领料、采购供应商与入库、库存移动与盘点、审计查询与统计、导入导出、履约确认、四块看板按日读取/刷新与 `POST /api/Dashboard/refresh-all`，以及客户、供应商、产品新增）。本地开发代理将 `/api` 统一转发到 Java（默认 `http://127.0.0.1:8080`，可用 `JAVA_PROXY_TARGET` 或 `API_PROXY_TARGET` 覆盖）。
- 入口：前端 `frontend/config/config.ts`、`frontend/config/routes.ts`、`frontend/src/app.tsx`；Java `backend/src/main/java/com/ainativeerp/ErpApplication.java`。
- API 与文档：接口契约见 `docs/delivery/java-react-refactor/pilot-api.yaml`、`docs/delivery/java-react-refactor/p2-sales-order.yaml`、`docs/delivery/java-react-refactor/master-data-read.openapi.yaml` 及 `docs/delivery/java-react-refactor/dashboard-analysis.openapi.yaml`。来源优先级见 `.agents/docs/API.md`。

## 最小上下文

- 先读目标文件、直接调用处、关联样式或测试，以及下面路由到的规则。
- 跨模块、路由、接口、数据或架构变更前读 `.agents/repowiki.md`。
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

涉及意图路由、工具、RAG 或审批时，遵循当前项目 `backend/` 与 `.agents/` 规则。涉及模块边界、入口或启动配置时，同步维护 `.agents/repowiki.md`。验收记录说明实际运行的命令、环境、结果和未验证项。

## 交付与验证

- 审查本次差异的范围、逻辑、接口影响和回归风险。
- 只运行与改动直接相关的检查。前端在 `frontend/` 使用 `pnpm run tsc`、`pnpm test`，单文件加 `pnpm test -- <路径>`；路由或构建入口变化时再 `pnpm build`。Java 在本目录使用 `mvn -f backend/pom.xml verify`，或加 `-Dtest=类名`。
- 最终说明变更、实际执行的验证和未验证项。只改治理文件时，不把未运行的构建或测试写成已通过。
