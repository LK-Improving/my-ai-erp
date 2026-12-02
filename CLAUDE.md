# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

@AGENTS.md
@../AGENTS.md

有本文件后，Claude Code 默认不再单独加载 `AGENTS.md`。上面两行把本目录和父仓库的共享规范引进来。父仓库那条在工作区之外，首次会话需要批准外部引用。

## 这个仓库是什么

`my-ai-erp/` 是 AiNativeERP 里的新前端和 Java 试点。日常业务读写和 AI 请求仍走父仓库的 ASP.NET Core Web API（`../src/AiNativeERP.WebApi`）。开发代理的登录和当前用户走 Java，读共享 PostgreSQL 的 `erp."LoginAccounts"`。`../frontend/` 是旧 React，只做行为对照，不是视觉标准。

| 路径 | 职责 |
| --- | --- |
| `frontend/` | Umi 4.7（内置 Vite）、React 18、TypeScript、Ant Design 5、pnpm。页面和领域服务在这里。 |
| `backend/` | Java 21、Spring Boot 3.5.16、MyBatis-Plus、Maven。默认不连库、不开放接口。 |
| `docs/delivery/java-react-refactor/` | 试点契约、验收和回切。 |
| `.agents/` | 架构索引、交接、规则和技能。概览在 `.agents/docs/`，目录任务在 `.agents/tasks/`。接手时先读 `.agents/handoff.md`。 |

改模块边界、主要入口或启动配置时，同步更新 `.agents/repowiki.md`，并核对父仓库 `../repowiki.md`。

## 常用命令

前端已用 Node.js 24.22.2、pnpm 12.4.1 验证。`package.json` 要求 Node `^20.19.0 || >=22.12.0`。命令在 `frontend/` 下执行：

```bash
pnpm install --frozen-lockfile --ignore-scripts
pnpm run setup
PORT=3000 pnpm dev
```

PowerShell：`$env:PORT = '3000'; pnpm dev`。开发服务器把 `POST /api/auth/login`、`GET /api/auth/me`、Java 已实现的只读 GET，以及财务、人力、生产、采购、库存的详情和写入，审计查询和统计，导入导出，履约确认，以及销售订单的创建、提交、审批和驳回，以及四块看板的按日读取和刷新，以及客户、产品和供应商的新增，代理到 `http://127.0.0.1:8080`。其余写入和 `/api` 代理到 `http://127.0.0.1:5000`。本机 `dotnet run` 的 Web API 在 `5195` 时，先设 `API_PROXY_TARGET=http://localhost:5195`（PowerShell：`$env:API_PROXY_TARGET = 'http://localhost:5195'`）。Java 不在 `8080` 时设 `JAVA_PROXY_TARGET`。改完重启 `pnpm dev`。打开 `http://localhost:3000`：无会话进 `/login`，有会话进 `/dashboard`。

```bash
pnpm run tsc
pnpm test
pnpm test -- src/pages/Login/index.test.tsx
pnpm build
```

`pnpm test` 是 `vitest run`。单个文件或 `-t` 名称写在 `--` 后面。`pnpm run setup` 生成 Umi 类型和路由，不要提交生成文件。生产只用 `dist/`；宿主负责 History 回退，以及 API 和 SSE 转发。本仓库不新增生产代理。

Java 在本目录执行。默认监听 `8080`，根路径预期 `403`，不需要数据库。父仓库 Compose 若占用 `8080`，启动前设 `SERVER_PORT`（例如 `8081`）。

```bash
mvn -f backend/pom.xml verify
mvn -f backend/pom.xml -Dtest=SalesOrderEndpointTest test
mvn -f backend/pom.xml spring-boot:run
mvn -f backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=postgres,sales-pilot"
```

父仓库 API（可选）：在父仓库根目录 `docker compose up -d --build webapi`（对外 `5000`），或安装 .NET 10 SDK 后 `dotnet run --project src/AiNativeERP.WebApi --launch-profile http`（Swagger `http://localhost:5195/swagger`）。后者会初始化开发库，不要指向生产库。

## 架构

浏览器走 Umi History 路由。`frontend/config/routes.ts` 是 URL、菜单、标题和 `requiresAuth` 的唯一来源；新增页面只改这里。`src/access.ts` 只判断界面能否进入，授权由上游 API 决定。`src/layout/` 是唯一后台布局。页面在 `src/pages/`，跨入口的助手、命令面板和审批在 `src/features/`。

调用链是页面或功能组件 → `src/services/<领域>/` → `src/services/request/` 的 JSON，或 `src/services/streaming/` 的 SSE。会话在 `src/session/`。开发代理只在 `frontend/config/config.ts`。

Java 不是默认上游。`localStorage['erp.javaPilot'] === 'on'` 只切换工作台要不要改读销售快照（`frontend/src/services/request/pilot.ts`），默认关闭。开发代理不看这个开关：`frontend/config/config.ts` 按方法和路径把已实现的只读 GET、登录、当前用户，以及财务、人力、生产、采购、库存的详情和写入，审计查询和统计，导入导出，履约确认，以及销售订单的创建、提交、审批和驳回，以及四块看板的按日读取和刷新，以及客户、产品和供应商的新增，以及工具审批和 AI 预警，以及聊天的发送、流式、健康检查、历史和会话，转到 Java。`POST /api/chat/analyze-dashboard` 也转到 Java：强制 JWT 与允许名单，只把提交的看板指标和摘要交给配置的模型，不调用工具、不写聊天历史。正式入口和隔离网关没改。登录签发的 `TenantId` 是销售订单里的 UUID；允许名单必须使用同一个 `用户名@TenantId`。nil UUID 租户的订单不在这个登录结果里。

Java 包根是 `com.ainativeerp`。`ErpApplication` 排除数据源、JDBC、SQL 初始化、Flyway 和默认用户。`sqlserver` 才装配 SQL Server 数据源，且 `spring.sql.init.mode=never`，不建表、不迁移。`postgres` 与 `sqlserver` 互斥。`postgres` 对共享 PostgreSQL 的 schema `erp` 跑 Flyway，并在同时启用 `sales-pilot` 时注册三条销售只读接口：`GET /api/SalesDashboard/latest`、`GET /api/SalesOrder`、`GET /api/SalesOrder/{id}/fulfillment`。再启用 `master-data-pilot` 才注册客户、产品、供应商、仓库、部门，以及库存流水、员工、考勤、采购订单、生产订单、BOM、发票、费用、付款这些精确 GET。这些列表的子路径和 POST 不由 domain 注册。财务详情、状态命令和应收应付在 `finance` 包注册。人力写入、请假和工资在 `hr` 包注册。生产详情、状态命令、工单和领料在 `production` 包注册。采购的供应商新增、修改和删除、订单状态命令和采购入库在 `purchase` 包注册。客户新增 `POST /api/Customer` 在主数据链注册。`POST /api/Product` 也已注册。.NET 产品控制器仍然只有列表 GET。库存的仓库写入、流水详情、库存移动和盘点在 `inventory` 包注册。审计查询和统计、导入导出、履约确认分别在 `audit`、`exchange`、`fulfillment` 包注册。工具审批和 AI 预警在 `approval`、`aialert` 包注册；批准只改状态，不执行原工具。销售订单的创建、提交、审批和驳回与销售只读一起注册。`chat` 包注册 `POST /api/chat/send`、`POST /api/chat/stream`、历史和会话管理。见 `backend/CLAUDE.md`。`sqlserver` 不跑 Flyway，也不再注册这些接口。允许名单是精确的 `用户名@TenantId`。销售订单还要求 `TenantId` 是 UUID。员工列表不返回证件号和工资。分层、销售金额字符串和错误形状见 `backend/CLAUDE.md`。

试点金额（`totalOrderAmount`、`growthRate`、订单与行上的金额字段）是两位小数字符串，空值是 JSON `null`。服务端用 `BigDecimal`。前端按十进制解析，不能用 `Number` 或 `parseFloat`。
