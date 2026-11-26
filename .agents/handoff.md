# My AI ERP 任务交接

## 当前目标

补齐客户、产品、供应商、仓库、部门的 Java 只读接口。用户要求跳过 QA、测试和联调，由 Lead 做简要代码审查。

- 产品成员已完成现有 .NET 接口及 React 调用方的只读核对。客户和产品使用裸数组，其他三个模块列表使用分页包。旧演示令牌使用 `demo-tenant`，Java 试点需与数据匹配的租户 GUID。看板 `0a01c440-1cfe-4f63-a05b-69f65ebd9084` 已完成。
- 后端成员第 1 次执行因 Grok `HTTP 402`（`QUOTA`）结束，工作区没有落盘的主数据 Java 实现。按用户要求暂停，保留复核结果，无模型切换。看板 `8ba77300-3c1a-4ff1-8d3e-b8a3e7fc09ba`。没有可供代码审查的本轮实现，未执行构建、测试或服务。
- 恢复时从五类只读接口实现继续。沿用已确定的独立试点开关及明确允许名单，客户和产品按租户 GUID 过滤。此前重构路线复核见看板 `0d9bf7be-dcc1-49d2-a957-0afa708c0b6f`。

## 已确认的决定

- 根目录规则见 [AGENTS.md](../AGENTS.md)。需求、接口、原型与验收继续归档在 [现有交付目录](../docs/delivery/java-react-refactor/README.md)。
- 日常业务 API 继续走 .NET。Java 销售试点按已确认的三条只读接口和现有 profile 运行。 [架构索引](repowiki.md)

## 已核对的基线与证据

- `git status --short --branch`、`git rev-parse --short HEAD`、`git ls-files -- .` 显示父仓库在 `master` / `a6bc7aa`，子项目尚未纳入 Git 跟踪，父仓库另有工作区改动。进入实施前应保留现有变更，并记录可回退的源码和验收基线。
- Java 销售只读试点 G1/G2 已签认。历史隔离环境中，P1 149 组成对请求、P2 15 组均通过，React 试点联调验证了开关与金额精度。产品目录 fixture 可见性断言仍失败，订单行产品名为空。 [重构计划](../docs/delivery/java-react-refactor/refactor-plan.md) · [React 联调记录](../docs/delivery/java-react-refactor/p2-verification/react-java-integration.md)
- Umi 前端独立验收有历史通过记录。后续经营台账视觉改版记录仍开放，完整测试有 5 项采购用例超时。完整业务的真实上游、生产网关等仍待验收。本轮只核对既有证据和版本，未重跑构建、测试或服务。 [前端验收](../../docs/delivery/umi4-frontend/qa-report.md) · [视觉改版验收](../../docs/delivery/umi4-frontend/visual-alignment.md)

## 未完成与下一步

- 基础 ERP 的首项任务是盘点在用页面、API、调用方、后台作业和写入方，冻结客户、产品、供应商、仓库、部门的读取契约。明确签认方、可复跑的隔离基线、身份权限、分页与响应、标识关联和软删除口径。外部消费者、部署作业和存量库元数据仍待核对。写入口先登记。 [主数据范围](../docs/delivery/java-react-refactor/refactor-plan.md#基础-erp-迁移批次) · [相对排期](../docs/delivery/java-react-refactor/schedule.md#基础-erp-相对顺序)
- 冻结后，建议将客户和产品作为 Java 首个实现切片，用隔离 SQL Server 做 .NET/Java 对照及 React 联调。订单行产品名在主数据批次确认来源和历史显示口径。实施及签认尚未开始。
- 基础 ERP 验收后启动 AI 只读与检索，然后做审批及 MCP。正式流量切换、写入归属变更和旧服务退役需各自签认。旧 .NET 保栈搬迁规划的 G0 未通过，其目标目录与当前 Java 后端重叠。后续实施按现行 Java 渐进计划推进。 [旧 .NET 决策记录](../../docs/delivery/backend-refactor/decisions.md)
