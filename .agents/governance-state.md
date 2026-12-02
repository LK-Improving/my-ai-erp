# My AI ERP 治理初始化状态

## 发现结果

- 初始化时间：2026-11-26 首次建立规则和技能；2026-11-27 按项目治理技能补齐文档、任务目录，并合并入口规则。
- 工作区：`D:/Study/重点项目/AI/AiNativeERP/my-ai-erp`
- Git 状态：当前 Git 根是本目录，分支 `master`，HEAD `44b983a`，跟踪 `origin/master`。2026-11-26 的记录曾写父仓库 `a6bc7aa` 且子项目未跟踪；以本次 `git rev-parse --show-toplevel` 为准。源码仍放在 AiNativeERP 目录树内。本仓库没有 `.gitignore`。空任务目录用 `.gitkeep`，`git check-ignore` 未忽略它们。
- 已识别技术栈：Umi 4.7、内置 Vite、React 18、TypeScript、Ant Design 5、pnpm；Java 21、Spring Boot 3.5.16、Maven、MyBatis-Plus、SQL Server JDBC。日常 API 和 SSE 在父目录 ASP.NET Core。
- 待确认技术栈或边界：已入库的 .NET OpenAPI 路径；具名用户角色。没有 OpenSpec。2026-11-27 起，`postgres` profile 使用 Flyway，只维护共享 PostgreSQL 的 schema `erp`。`sqlserver` 仍不迁移。2026-11-28 起，销售和主数据只读也只在 `postgres` profile 下注册。当时没有因此补 `database-migration.mdc`。

## 五阶段

- [x] 1. 项目发现与初始状态
- [x] 2. AGENTS 与架构 Wiki
- [x] 3. 技术栈规则
- [x] 4. 需求、接口、UI 与实现技能
- [x] 5. 后端交付、产物交接与联调验收

## 生成的文件

| 文件 | 阶段 | 说明 |
| --- | --- | --- |
| `AGENTS.md` | 2 | 2026-11-27 合并项目事实、文档任务、多代理职责和验证命令。保留原有交接和按任务读取表。 |
| `CLAUDE.md` | 2 | 保留 Claude 专用命令和架构，并保留有效的 `@AGENTS.md`。另有 `@../AGENTS.md`，指向工作区外的父仓库规则。 |
| `frontend/CLAUDE.md`、`backend/CLAUDE.md` | 2 | 上一轮已写的子项目说明。本次未改写。它们用 `@` 引入对应规则。 |
| `.agents/repowiki.md` | 2 | 保留原索引。更正 Git 根表述，并链到 `.agents/docs/`。 |
| `.agents/docs/PRD.md` | 2 | 需求导航，链到 `docs/delivery/java-react-refactor/`。 |
| `.agents/docs/ARCHITECTURE.md` | 2 | 边界概览，权威细节仍在 repowiki。 |
| `.agents/docs/API.md` | 2 | 契约优先级和 Java OpenAPI 路径。 |
| `.agents/docs/DATABASE.md` | 2 | Java 仍读 SQL Server。2026-11-27 补上 PostgreSQL `erp` 和 Flyway。 |
| `.agents/docs/TASKS.md` | 2 | 索引。现有工作仍以 `handoff.md` 为准。 |
| `.agents/docs/PROGRESS.md` | 2 | 历史里程碑和阻塞。本次未跑构建或测试。 |
| `.agents/tasks/{pending,in-progress,review,rejected,completed}/.gitkeep` | 2 | 空状态目录，可被 Git 跟踪。 |
| `.agents/rules/react-frontend.mdc` | 3 | 已存在。未用通用模板覆盖。`alwaysApply: false`。 |
| `.agents/rules/spring-layer.mdc` | 3 | 已存在。未用通用模板覆盖。 |
| `.agents/rules/api-contract.mdc` | 3 | 已存在。覆盖 HTTP、Bearer 和 SSE。 |
| `.agents/rules/artifact-handoff.mdc` | 5 | 已存在。本次把 globs 扩到 `.agents/docs/**/*` 和 `.agents/tasks/**/*`。 |
| `.agents/skills/prd-to-design` | 4 | 已存在，继续复用。 |
| `.agents/skills/api-docs-to-contract` | 4 | 已存在，继续复用。 |
| `.agents/skills/prototype-to-ui` | 4 | 已存在，继续复用。 |
| `.agents/skills/react-page-implementation` | 4 | 已存在，继续复用。 |
| `.agents/skills/api-backend-delivery` | 5 | 已存在，继续复用。 |
| `.agents/skills/integration-acceptance` | 5 | 已存在，继续复用。 |

## 2026-11-28 复核

用户询问是否需要再初始化前后端规范。没有重跑模板，也没有改运行时代码。核对结果：根 `AGENTS.md` 和 `CLAUDE.md` 已存在，`CLAUDE.md` 有有效的 `@AGENTS.md`；`frontend/CLAUDE.md`、`backend/CLAUDE.md` 分别引入前端和后端规则；六份 `.agents/docs/`、五级 `.agents/tasks/`、四条规则和六项技能都在。规则有 `description`、`globs`、`alwaysApply: false`。技能有 `name` 和 `description`。没有未替换的模板标记，也没有 OpenSpec。本次只把 Spring 规则的分层说明、后端交付技能的描述，以及两处仍写着「只做销售只读」的入口句，改成与当前财务包一致。

## 合并与待确认事项

- 详细需求、契约、原型和验收仍在 `docs/delivery/`。没有把文件搬进 `.agents/Documents/`，因为项目原先不用这个目录。
- 项目技能留在 `.agents/skills/`，由 `AGENTS.md` 按任务路由。没有复制到 `.claude/skills/`，因此不会自动变成 Claude Code 斜杠命令。
- `CLAUDE.md` 里的 `@../AGENTS.md` 指向工作区之外。新会话首次加载时，Claude Code 可能要求批准外部引用。
- 父仓库 `ARCHITECTURE.md`、.NET OpenAPI 入库路径、数据库迁移入口仍待确认。
