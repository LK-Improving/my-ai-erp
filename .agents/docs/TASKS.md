# 任务索引

进行中的工作以 [交接记录](../handoff.md) 为准。本文件只指向来源，不复制一份会过期的状态。

用 `.agents/tasks/` 新建跟踪时，任务文件一次只放在一个目录：

| 目录 | 含义 |
| --- | --- |
| `pending/` | 已记录，未开始 |
| `in-progress/` | 正在做 |
| `review/` | 等待复核 |
| `rejected/` | 验收未过，待返工 |
| `completed/` | 验收通过 |

流转由主代理或指定的一名协调者更新，并同时改本文件和 [PROGRESS.md](PROGRESS.md)。`pending/`、`review/` 当前为空；S0、S1、S2、S3、S4、S5 均已完成。S6/S7 以表中链接和交接为准。

## AI 迁移切片（2026-11-30 确认）

模型配置沿用 `CHAT_*` / `EMBEDDING_*` 等标准环境变量；审批支持只改状态及 `sales-draft-pilot` 草稿执行；新 AI 接口强制 JWT；事件/追踪已持久化到 PostgreSQL（V6）。

| 切片 | 文件 | 状态 | 说明 |
| --- | --- | --- | --- |
| S0 模型配置对齐与冒烟 | [S0](../tasks/completed/S0-ai-config-parity.md) | completed | 配置等价、health 冒烟，不接业务；`AiPropertiesTest`、`ChatHealthEndpointTest` 12 项通过 |
| S1 只读工具运行时骨架 | [S1](../tasks/completed/S1-tool-runtime-readonly.md) | completed | 目录与运行时骨架 22 项通过，业务查询权限由 S2/S5 补齐 |
| S2 聊天最小闭环 | [S2](../tasks/completed/S2-chat-minimal.md) | completed | send / history / conversations + function calling；匿名身份收敛、非流式单事务原子落库、分支权限已关闭 |
| S3 聊天 SSE | [S3](../tasks/completed/S3-chat-sse.md) | completed | stream 与历史一起转 Java；阻塞流取消传播、有限超时与提交点前后验证已关闭 |
| S4 Agent 事件与追踪 | [S4](../tasks/completed/S4-agent-events-trace.md) | completed | Agent API + Flyway V6 PostgreSQL 持久化（重启不丢、租户/用户隔离）已验证 |
| S5 工具网关 execute | [S5](../tasks/completed/S5-tool-gateway-execute.md) | completed | 仅只读工具，按分支授权、非法参数不放宽查询、关联表租户过滤与共享口径已关闭 |
| S6 知识库 | [运行配置](../../backend/README.md#s6-知识检索状态与导入) | completed | 默认关闭；独立 Qdrant 集合，已通过真实 Qdrant v1.13.2 + SiliconFlow `BAAI/bge-m3` 端到端联调 |
| S7 写工具 + 审批执行 | [试点](../../docs/delivery/java-react-refactor/README.md#s7-销售订单草稿试点) · [放行清单](../../docs/delivery/java-react-refactor/s7-pilot-rollout-checklist.md) | 已完成真机与扩展验证，待业务放行 | 默认关闭；已覆盖 `create_sales_order`（含真机 Chrome + DeepSeek 双账号联调）与 `create_purchase_order`（V7）双人审批草稿 |

## 已有跟踪

| 事项 | 状态来源 | 说明 |
| --- | --- | --- |
| 客户、产品、供应商、仓库、部门的只读契约 | [P0 冻结稿](../../docs/delivery/java-react-refactor/master-data-p0-read-contract.md)、[OpenAPI](../../docs/delivery/java-react-refactor/master-data-read.openapi.yaml) | Java 只读代码已落地。隔离对照、回切和四个页面核对已通过。正式入口未切。 |
| Java 销售只读试点 G1/G2 | [重构计划](../../docs/delivery/java-react-refactor/refactor-plan.md)、[P1](../../docs/delivery/java-react-refactor/p1-verification/README.md)、[P2](../../docs/delivery/java-react-refactor/p2-verification/README.md) | 历史隔离验收已有记录。订单行产品名仍为空。 |
| 前端与视觉改版 | 父仓库 `docs/delivery/umi4-frontend/` | 历史验收记录。视觉改版后续测试仍有未关闭项，见交接记录。 |

本项目没有 OpenSpec。不要把上表改写成 OpenSpec 变更。
