# 接口来源

核对接口时按这个顺序，不把截图或原型演示当成契约：

1. 已确认的 OpenAPI YAML。
2. Apifox 导出的 OpenAPI。当前仓库没有此类导出。
3. 带版本或日期的接口 Markdown。
4. 可访问的 Swagger 或 Apifox 分享页。
5. 截图，只辅助看可见字段。

契约和实现冲突时记下差异，交负责人确认，不由前端或 Java 单独改口径。

## 主数据只读

客户、产品、供应商、仓库、部门的只读契约见 [主数据只读 OpenAPI](../../docs/delivery/java-react-refactor/master-data-read.openapi.yaml) 与 [P0 冻结稿](../../docs/delivery/java-react-refactor/master-data-p0-read-contract.md)。其中产品价格为 JSON 数字，不同于销售试点的金额字符串。

## Java 销售试点

| 契约 | 路径 |
| --- | --- |
| 销售快照 | [pilot-api.yaml](../../docs/delivery/java-react-refactor/pilot-api.yaml) |
| 订单列表与履约 | [p2-sales-order.yaml](../../docs/delivery/java-react-refactor/p2-sales-order.yaml) |

三条 GET 见 [架构概览](ARCHITECTURE.md)。鉴权是 Bearer。允许名单是精确的 `用户名@TenantId`。试点金额是两位小数字符串，空值是 JSON `null`。

## 日常业务与 AI

全部业务读写、认证、聊天 SSE、看板分析、工具网关、审批及 Agent 事件/追踪均由 `backend/` Java 后端提供，账号与业务数据位于 PostgreSQL schema `erp`。看板分析契约见 [dashboard-analysis.openapi.yaml](../../docs/delivery/java-react-refactor/dashboard-analysis.openapi.yaml)。

前端消费者：

- JSON：`frontend/src/services/request/`
- SSE：`frontend/src/services/streaming/`
- 审批：`frontend/src/services/approval/`

开发代理默认将 `/api` 转发至 `http://127.0.0.1:8080`，可用 `JAVA_PROXY_TARGET` 或 `API_PROXY_TARGET` 覆盖。
