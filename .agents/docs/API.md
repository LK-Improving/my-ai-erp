# 接口来源

核对接口时按这个顺序，不把截图或原型演示当成契约：

1. 已确认的 OpenAPI YAML。
2. Apifox 导出的 OpenAPI。当前仓库没有此类导出。
3. 带版本或日期的接口 Markdown。
4. 可访问的 Swagger 或 Apifox 分享页。
5. 截图，只辅助看可见字段。

契约和实现冲突时记下差异，交负责人确认，不由前端或 Java 单独改口径。

## 主数据只读

客户、产品、供应商、仓库、部门的现行 .NET 只读行为见 [P0 冻结稿](../../docs/delivery/java-react-refactor/master-data-p0-read-contract.md)。这是技术冻结稿，确认前不是 Java 实现契约。其中产品价格仍是 JSON 数字，不要套用下面销售试点的金额字符串。

## Java 销售试点

| 契约 | 路径 |
| --- | --- |
| 销售快照 | [pilot-api.yaml](../../docs/delivery/java-react-refactor/pilot-api.yaml) |
| 订单列表与履约 | [p2-sales-order.yaml](../../docs/delivery/java-react-refactor/p2-sales-order.yaml) |

三条 GET 见 [架构概览](ARCHITECTURE.md)。鉴权是 Bearer。允许名单是精确的 `用户名@TenantId`。试点金额是两位小数字符串，空值是 JSON `null`。

## 日常业务与 AI

业务读写、聊天 SSE 和工具审批的现行实现在父仓库 .NET Web API。开发代理的 `POST /api/auth/login` 和 `GET /api/auth/me` 走 Java，账号在 PostgreSQL schema `erp`。本子项目没有提交一份覆盖这些接口的 OpenAPI。本地 Swagger 在用 `dotnet run --launch-profile http` 时位于 `http://localhost:5195/swagger`。已入库的 .NET OpenAPI 文件路径待确认，查父仓库 [架构索引](../../../repowiki.md)。

前端消费者：

- JSON：`frontend/src/services/request/`
- SSE：`frontend/src/services/streaming/`
- 审批：`frontend/src/services/approval/`

开发代理默认 `http://127.0.0.1:5000`，可用 `API_PROXY_TARGET` 改指获准上游。
