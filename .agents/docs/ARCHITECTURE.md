# 架构概览

权威索引是 [.agents/repowiki.md](../repowiki.md)。父仓库总体设计在 [../repowiki.md](../../../repowiki.md)。本文件只说明边界，避免和索引各写一套结构。

## 运行时

| 部分 | 位置 | 职责 |
| --- | --- | --- |
| 新前端 | `frontend/` | Umi 4.7、内置 Vite、React 18、TypeScript、Ant Design 5。History 路由。开发时代理同源 `/api`。 |
| Java 试点 | `backend/` | Java 21、Spring Boot 3.5.16、MyBatis-Plus。默认拒绝全部 HTTP，不建数据源。 |
| 日常 API | `../src/AiNativeERP.WebApi` | ASP.NET Core。业务读写、AI 和 SSE 的现行实现。开发代理的登录和当前用户走 Java。 |
| 旧前端 | `../frontend/` | 行为对照，不是视觉标准。 |

前端调用方向：页面或 `src/features/` → `src/services/<领域>/` → `src/services/request/` 的 JSON，或 `src/services/streaming/` 的 SSE。路由和菜单的唯一来源是 `frontend/config/routes.ts`。

Java 调用方向：`controller/sales` → `service/sales` → `mapper/sales`。实体在 `model/sales/entity`，响应在 `model/sales/vo`。

## 试点边界

只有 `postgres` 和 `sales-pilot` 同时启用，才注册：

- `GET /api/SalesDashboard/latest`
- `GET /api/SalesOrder`
- `GET /api/SalesOrder/{id}/fulfillment`

再加上 `master-data-pilot`，才注册客户、产品、供应商、仓库、部门，以及库存流水、员工、考勤、采购订单、生产订单、BOM、发票、费用、付款的精确列表 GET。这些列表的子路径和 POST 不由 domain 注册。财务详情、状态命令和应收应付由 `finance` 包注册。员工列表不返回证件号和工资。

`localStorage['erp.javaPilot'] === 'on'` 只影响工作台是否改读销售快照，见 `frontend/src/services/request/pilot.ts`，默认关闭。开发代理按方法和路径分流，不看这个开关。隔离路由器默认全部走 .NET，正式入口没改。`lists` 只把精确的 `GET /api/Customer`、`/api/Product`、`/api/Supplier`、`/api/Department` 转到 Java。`pilot` 再额外转发上面三条销售 GET。仓库详情、按主键或编码的详情，以及所有写请求仍走 .NET。

`sqlserver` 不执行 SQL 初始化，不建表，不注册写接口，也不再注册试点读取。`postgres` 与它互斥，用 Flyway 维护共享 PostgreSQL 的 schema `erp`，并在上面的 profile 组合下提供只读接口。销售金额在 JSON 里是两位小数字符串。

## 待确认

父仓库 `ARCHITECTURE.md` 是否仍是 .NET 与旧前端的权威总设。本子项目以 `.agents/repowiki.md` 和当前代码为准。
