# My AI ERP 架构索引

My AI ERP 是基于旧版架构完全重构的独立前后端项目，当前 Git 根即为本工程目录。前端由 Umi 4.7、内置 Vite、React 18、TypeScript、Ant Design 5 和 pnpm 组成；后端由 Java 21、Spring Boot 3.5、Maven、MyBatis-Plus 和 PostgreSQL（schema `erp`，Flyway 维护）组成，承载全部 ERP 业务、认证、看板、审批与 AI 能力。 [项目入口](../README.md) · [架构概览](docs/ARCHITECTURE.md)

## 按任务定位

| 任务 | 入口与职责 |
| --- | --- |
| 前端运行与路由 | [Umi 配置](../frontend/config/config.ts) 管构建和开发代理，[路由表](../frontend/config/routes.ts) 派生菜单和访问规则，[运行时](../frontend/src/app.tsx) 与 [访问判断](../frontend/src/access.ts) 处理会话入口。 |
| 后台页面 | [公共布局](../frontend/src/layout/index.tsx) 组装导航和页面。[业务页面](../frontend/src/pages/) 调用 [领域服务](../frontend/src/services/)。通用组件放在 [components](../frontend/src/components/)。 |
| AI 助手与审批 | [AI 全页](../frontend/src/pages/AIAssistant/)和[助手侧栏](../frontend/src/features/assistant/)共用聊天会话逻辑和 [SSE 解析](../frontend/src/services/streaming/sse.ts)。[命令面板](../frontend/src/features/command-palette/)使用普通 JSON。[审批面板](../frontend/src/features/tool-approval/)通过 [审批服务](../frontend/src/services/approval/) 调用现有接口。 |
| 知识检索 | [Java 运行配置](../backend/README.md#s6-只读知识检索)：经只读工具运行时查询独立 Qdrant 文档集合；默认关闭。 |
| Java 销售试点 | [应用入口](../backend/src/main/java/com/ainativeerp/ErpApplication.java)、[安全配置](../backend/src/main/java/com/ainativeerp/security/)、[销售控制器](../backend/src/main/java/com/ainativeerp/controller/sales/)、[销售服务](../backend/src/main/java/com/ainativeerp/service/sales/)和[查询层](../backend/src/main/java/com/ainativeerp/mapper/sales/)。查询行实体与 API 响应分别放入 [entity](../backend/src/main/java/com/ainativeerp/model/sales/entity/) 和 [vo](../backend/src/main/java/com/ainativeerp/model/sales/vo/)。 |
| Java 销售草稿 | 聊天生成提案，审批面板确认和决策；[服务](../backend/src/main/java/com/ainativeerp/service/approval/SalesDraftService.java) 唯一执行销售草稿，写入与审批回执共享 PostgreSQL 事务。启用 `sales-draft-pilot`。 |
| 验收与回切 | [交付文档](../docs/delivery/java-react-refactor/README.md)、[快照试点](../docs/delivery/java-react-refactor/p1-verification/README.md)、[订单与履约试点](../docs/delivery/java-react-refactor/p2-verification/README.md)。 |

前端调用方向为页面与功能组件 → 领域服务 → 共享 JSON 请求或 SSE 解析。浏览器访问同源 `/api`。开发代理将全部 `/api` 请求统一转发到 Java 后端（默认 `127.0.0.1:8080`，可用 `JAVA_PROXY_TARGET` 或 `API_PROXY_TARGET` 覆盖）。生产托管负责 History 回退与 `/api` 转发。。

Java 使用 Controller → Service → Mapper 的查询路径。默认 profile 不创建数据源，拒绝 HTTP 请求。只有同时启用 `postgres` 和 `sales-pilot` 才开放销售快照、订单列表和履约详情。再启用 `master-data-pilot` 才开放客户、产品、供应商、仓库、部门，以及库存流水、员工、考勤、采购订单、生产订单、BOM、发票、费用、付款的精确列表 GET。页面列表在 `controller/domain`、`service/domain`、`mapper/domain`。财务、人力、生产、采购和库存的详情与写入分别在对应包，不占用这些精确列表 GET。审计查询和统计、导入导出、履约确认也在各自的包。试点保留精确的身份允许名单。销售订单的创建、提交、审批和驳回与销售只读一起注册。四块看板的按日读取和刷新，以及 `POST /api/Dashboard/refresh-all`，与 `master-data-pilot` 一起注册。`POST /api/Customer` 和 `POST /api/Supplier` 也在这组 profile 下注册。`POST /api/Product` 也已注册。`approval` 和 `aialert` 包注册工具审批与 AI 预警，批准只改状态、不执行原工具。S0 的 `chat` 包在 `postgres` 与 `sales-pilot` 同组下注册 `GET /api/chat/health`，只报 provider/model/endpoint 和配置是否可用，缺密钥返回 503，不调用模型、不含密钥；模型配置由 `config/AiProperties` 在所有 profile 下绑定，沿用 `CHAT_*` / `EMBEDDING_*` 等标准环境变量，非法 provider 启动失败。S1/S5 的 `controller/toolgateway` 与 `service/tool` 在同一组 profile 下注册 `GET /api/tool-gateway/tools` 与 `POST /api/tool-gateway/execute`，只列 5 个只读工具，需 JWT 与允许名单。S2 的 `controller/chat` 与 `service/chat` 在同一组 profile 下注册 `POST /api/chat/send`、`GET/DELETE /api/chat/history/{id}` 和 conversations 六类路由，用 Spring AI OpenAI 兼容客户端做非流式 function calling，5 个只读工具由 `service/tool/handler` 执行；会话与历史读写 `erp."ConversationSessions"`/`"ConversationMessages"`，按 JWT 用户与租户隔离；`erp.chat.allow-anonymous-dev` 默认关闭。S3 的 `POST /api/chat/stream` 也在同一组 profile 下注册：工具轮次不推事件，最终回答逐 token，事件顺序是 `meta`、`content`、`done`，异常是 `error`；开流先写 user，取消或异常不写 assistant。`POST /api/chat/analyze-dashboard` 同组注册，强制 JWT 与允许名单，复用聊天模型配置，但只分析前端摘要，不调工具、不读写会话。见 [看板分析契约](../docs/delivery/java-react-refactor/dashboard-analysis.openapi.yaml)。S4 的 `controller/agent` 与 `service/agent` 在同一组 profile 下注册 `GET/POST /api/agent/AgentEvent*` 和 `GET /api/agent/AgentTrace*`（大小写均接受），强制 JWT 与允许名单，内存有界（事件 100 条、追踪 200 条），并在聊天与工具执行处埋点记录步骤与耗时。员工列表不返回证件号和工资。`sqlserver` 不建表、不迁移，也不再开放这些接口。`postgres` 与 `sqlserver` 互斥，用 Flyway 维护共享 PostgreSQL 里的 schema `erp`。主数据和页面列表不按租户过滤。契约见 [快照 OpenAPI](../docs/delivery/java-react-refactor/pilot-api.yaml)、[订单 OpenAPI](../docs/delivery/java-react-refactor/p2-sales-order.yaml) 与 [主数据只读 OpenAPI](../docs/delivery/java-react-refactor/master-data-read.openapi.yaml)。页面列表还没有单独的 OpenAPI。

销售订单取消由 `POST /api/SalesOrder/{id}/cancel` 提供，开发代理转发到 Java，管理员可取消草稿、待审批和已审批订单。V8 记录订单级库存预留；历史订单预留归属未知时须人工核对，不能自动取消或重新确认履约。取消不会自动取消缺货时生成或复用的生产草稿。

## 启动与验证

| 范围 | 命令与入口 |
| --- | --- |
| 前端 | 在 `frontend/` 按 [前端 README](../frontend/README.md) 安装、生成路由类型和启动。常规检查为 `pnpm run tsc`、`pnpm test`、`pnpm build`。 |
| Java 后端 | 从本子项目根目录运行 `mvn -f backend/pom.xml verify`，定向测试可加 `-Dtest=类名`。环境和试点启动见 [后端 README](../backend/README.md)。 |
| 前后端联调 | 按 [接口规则](rules/api-contract.mdc) 核对鉴权、响应形状、金额精度和流式状态，记录上游及数据来源。真实服务验证单独标明。 |

概览文档在 [docs](docs/)，详细需求、契约和验收仍在 [交付目录](../docs/delivery/)。目录任务见 [tasks](tasks/)；进行中的交接仍以 [handoff.md](handoff.md) 为准。
