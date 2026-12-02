# 产品需求概览

本文件只做导航。已确认的需求正文在交付目录，不在这里重写。

## 目标与用户

My AI ERP 提供经营台账式前端，覆盖仪表盘、销售、库存、采购、生产、人力、财务，以及 AI 助手、命令面板和工具审批。日常业务由父仓库 .NET API 提供。Java 当前只承担销售快照、订单列表和履约详情的只读试点。

具体使用者角色名称待确认。交付包里已登记的需求编号如下。

| 编号 | 范围 | 来源 |
| --- | --- | --- |
| REQ-01 | 工作台：经营指标、待办，以及进入订单、AI 助手和审批 | [交付入口](../../docs/delivery/java-react-refactor/README.md) |
| REQ-02 | 销售订单：筛选、单据和履约明细 | 同上 |
| REQ-03 | AI 助手：区分查询、澄清和写操作草稿；草稿不是已执行 | 同上 |
| REQ-04 | 审批：查看草稿、变更和风险；模拟批准或拒绝不触发真实写入 | 同上 |
| REQ-05 | 迁移兼容：保留 React；Java 与 .NET 共存，兼容现有 SQL Server、API、JWT 和 SSE | 同上 |
| REQ-06 | 治理与发布：权限、审计、幂等、切换和回滚是上线前门槛 | 同上 |

详细需求、计划和界面规格：

- [需求](../../docs/delivery/java-react-refactor/requirements.md)
- [重构计划](../../docs/delivery/java-react-refactor/refactor-plan.md)
- [界面规格](../../docs/delivery/java-react-refactor/ui-spec.md)
- [可点击原型](../../docs/delivery/java-react-refactor/prototype.html)

## 当前范围

- 前端页面和领域服务在 `frontend/`。视觉以已确认原型为准，业务以现有契约为准。
- Java 不替代日常 API。客户、产品、供应商、仓库、部门仍由 .NET 提供，Java 侧尚未实现。见 [交接记录](../handoff.md)。
- 原型中的模拟数据、占位图表和演示流程不直接进入正式页面。

## 待确认

- 具名用户角色和权限矩阵。
- 主数据只读接口的签认方、分页口径和软删除口径。交接记录里此项尚未冻结。
- 完整 ERP 与 AI 链路的真实环境、模型和知识检索、生产网关。
