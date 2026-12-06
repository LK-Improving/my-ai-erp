# 架构概览

权威索引是 [.agents/repowiki.md](../repowiki.md)。本文件只说明边界，避免和索引各写一套结构。

## 运行时

| 部分 | 位置 | 职责 |
| --- | --- | --- |
| 前端 | `frontend/` | Umi 4.7、内置 Vite、React 18、TypeScript、Ant Design 5。History 路由。开发时将同源 `/api` 代理到 Java 后端。 |
| Java 后端 | `backend/` | Java 21、Spring Boot 3.5.16、MyBatis-Plus、PostgreSQL（Flyway）。默认拒绝全部 HTTP，不建数据源；启用对应 profile 后提供全部业务与 AI 接口。 |

前端调用方向：页面或 `src/features/` → `src/services/<领域>/` → `src/services/request/` 的 JSON，或 `src/services/streaming/` 的 SSE。路由和菜单的唯一来源是 `frontend/config/routes.ts`。

Java 调用方向：`controller/*` → `service/*` → `mapper/*`。实体在 `model/*/entity`，响应在 `model/*/vo`。

## Profile 边界

只有 `postgres` 和 `sales-pilot` 同时启用，才注册登录与当前用户、销售快照、销售订单列表/履约/创建/提交/审批/驳回/取消、工具审批、AI 预警、聊天（health/send/stream/history/conversations/analyze-dashboard）、工具网关以及 Agent 事件与追踪。

再加上 `master-data-pilot`，才注册客户、产品、供应商、仓库、部门，以及库存流水、员工、考勤、采购订单、生产订单、BOM、发票、费用、付款的列表和对应业务模块的详情、状态命令、写入、审计查询/统计、导入导出、履约确认与四块看板的按日读取/刷新。员工列表不返回证件号和工资。

`localStorage['erp.javaPilot'] === 'on'` 控制工作台/销售前端是否走销售快照试点读取口径，见 `frontend/src/services/request/pilot.ts`。本地开发代理统一将 `/api` 转发到 Java 后端（默认 `127.0.0.1:8080`）。

`sqlserver` 为历史兼容只读 profile，不执行 SQL 初始化，不建表，不注册业务接口。`postgres` 与它互斥，用 Flyway 维护 PostgreSQL 的 schema `erp`。销售金额在 JSON 里是两位小数字符串。
