# My AI ERP 架构索引

My AI ERP 的源码放在 AiNativeERP 目录树里，当前 Git 根是本子项目目录。新前端由 Umi 4.7、内置 Vite、React 18、TypeScript、Ant Design 5 和 pnpm 组成。日常业务 API 由主仓库的 .NET Web API 提供。Java 21、Spring Boot 3.5、Maven 和 MyBatis-Plus 承载共享 PostgreSQL 上的销售、主数据、页面列表只读，以及登录和当前用户。父目录的旧前端供行为对照。 [项目入口](../README.md) · [架构概览](docs/ARCHITECTURE.md) · [主仓库架构](../../repowiki.md)

## 按任务定位

| 任务 | 入口与职责 |
| --- | --- |
| 前端运行与路由 | [Umi 配置](../frontend/config/config.ts) 管构建和开发代理，[路由表](../frontend/config/routes.ts) 派生菜单和访问规则，[运行时](../frontend/src/app.tsx) 与 [访问判断](../frontend/src/access.ts) 处理会话入口。 |
| 后台页面 | [公共布局](../frontend/src/layout/index.tsx) 组装导航和页面。[业务页面](../frontend/src/pages/) 调用 [领域服务](../frontend/src/services/)。通用组件放在 [components](../frontend/src/components/)。 |
| AI 助手与审批 | [AI 全页](../frontend/src/pages/AIAssistant/)和[助手侧栏](../frontend/src/features/assistant/)共用聊天会话逻辑和 [SSE 解析](../frontend/src/services/streaming/sse.ts)。[命令面板](../frontend/src/features/command-palette/)使用普通 JSON。[审批面板](../frontend/src/features/tool-approval/)通过 [审批服务](../frontend/src/services/approval/) 调用现有接口。 |
| 知识检索 | [Java 运行配置](../backend/README.md#s6-只读知识检索)：经只读工具运行时查询独立 Qdrant 文档集合；默认关闭。 |
| Java 销售试点 | [应用入口](../backend/src/main/java/com/ainativeerp/ErpApplication.java)、[安全配置](../backend/src/main/java/com/ainativeerp/security/)、[销售控制器](../backend/src/main/java/com/ainativeerp/controller/sales/)、[销售服务](../backend/src/main/java/com/ainativeerp/service/sales/)和[查询层](../backend/src/main/java/com/ainativeerp/mapper/sales/)。查询行实体与 API 响应分别放入 [entity](../backend/src/main/java/com/ainativeerp/model/sales/entity/) 和 [vo](../backend/src/main/java/com/ainativeerp/model/sales/vo/)。 |
| Java 销售草稿试点 | 聊天生成提案，审批面板确认和决策；[服务](../backend/src/main/java/com/ainativeerp/service/approval/SalesDraftService.java) 唯一执行销售草稿，写入与审批回执共享 PostgreSQL 事务。启用 `sales-draft-pilot`，不回调 .NET。 |
| 验收与回切 | [交付文档](../docs/delivery/java-react-refactor/README.md)、[快照试点](../docs/delivery/java-react-refactor/p1-verification/README.md)、[订单与履约试点](../docs/delivery/java-react-refactor/p2-verification/README.md)。 |

前端调用方向为页面与功能组件 → 领域服务 → 共享 JSON 请求或 SSE 解析。浏览器访问同源 `/api`。开发代理把已实现的只读 GET、`POST /api/auth/login`、`GET /api/auth/me`，以及财务、人力、生产、采购、库存里已实现的详情和写入，审计查询和统计，导入导出，履约确认，以及销售订单的创建、提交、审批和驳回，以及四块看板的按日读取和刷新，以及客户、产品和供应商的新增，以及聊天的发送、流式、健康检查、历史和会话，以及 Agent 事件与追踪，转到 Java（默认 `127.0.0.1:8080`，`JAVA_PROXY_TARGET` 可改）。`POST /api/chat/analyze-dashboard` 同样转到 Java；未匹配的请求保留 .NET 兼容回退（默认 `127.0.0.1:5000`，`API_PROXY_TARGET` 可改）。生产托管负责 History 回退与转发，正式入口没改。

Java 使用 Controller → Service → Mapper 的查询路径。默认 profile 不创建数据源，拒绝 HTTP 请求。只有同时启用 `postgres` 和 `sales-pilot` 才开放销售快照、订单列表和履约详情。再启用 `master-data-pilot` 才开放客户、产品、供应商、仓库、部门，以及库存流水、员工、考勤、采购订单、生产订单、BOM、发票、费用、付款的精确列表 GET。页面列表在 `controller/domain`、`service/domain`、`mapper/domain`。财务、人力、生产、采购和库存的详情与写入分别在对应包，不占用这些精确列表 GET。审计查询和统计、导入导出、履约确认也在各自的包。试点保留精确的身份允许名单。销售订单的创建、提交、审批和驳回与销售只读一起注册。四块看板的按日读取和刷新，以及 `POST /api/Dashboard/refresh-all`，与 `master-data-pilot` 一起注册。`POST /api/Customer` 和 `POST /api/Supplier` 也在这组 profile 下注册。`POST /api/Product` 也已注册。.NET 产品控制器仍然只有列表 GET。`approval` 和 `aialert` 包注册工具审批与 AI 预警，批准只改状态、不执行原工具。S0 的 `chat` 包在 `postgres` 与 `sales-pilot` 同组下注册 `GET /api/chat/health`，只报 provider/model/endpoint 和配置是否可用，缺密钥返回 503，不调用模型、不含密钥；模型配置由 `config/AiProperties` 在所有 profile 下绑定，沿用 .NET 同名环境变量，非法 provider 启动失败。S1 的 `controller/toolgateway` 与 `service/tool` 在同一组 profile 下注册 `GET /api/tool-gateway/tools`，只列 5 个只读工具，需 JWT 与允许名单，不提供 execute、不写库、不回调 .NET。S2 的 `controller/chat` 与 `service/chat` 在同一组 profile 下注册 `POST /api/chat/send`、`GET/DELETE /api/chat/history/{id}` 和 conversations 六类路由，用 Spring AI OpenAI 兼容客户端做非流式 function calling，5 个只读工具由 `service/tool/handler` 执行；会话与历史读写 `erp."ConversationSessions"`/`"ConversationMessages"`，按 JWT 用户与租户隔离；`erp.chat.allow-anonymous-dev` 默认关闭。S3 的 `POST /api/chat/stream` 也在同一组 profile 下注册：工具轮次不推事件，最终回答逐 token，事件顺序是 `meta`、`content`、`done`，异常是 `error`；开流先写 user，取消或异常不写 assistant。`POST /api/chat/analyze-dashboard` 同组注册，强制 JWT 与允许名单，复用聊天模型配置，但只分析前端摘要，不调工具、不读写会话。见 [看板分析契约](../docs/delivery/java-react-refactor/dashboard-analysis.openapi.yaml)。S4 的 `controller/agent` 与 `service/agent` 在同一组 profile 下注册 `GET/POST /api/agent/AgentEvent*` 和 `GET /api/agent/AgentTrace*`（大小写均接受），强制 JWT 与允许名单，内存有界（事件 100 条、追踪 200 条），并在聊天与工具执行处埋点记录步骤与耗时。员工列表不返回证件号和工资。`sqlserver` 不建表、不迁移，也不再开放这些接口。`postgres` 与 `sqlserver` 互斥，用 Flyway 维护共享 PostgreSQL 里的 schema `erp`。主数据和页面列表不按租户过滤。契约见 [快照 OpenAPI](../docs/delivery/java-react-refactor/pilot-api.yaml)、[订单 OpenAPI](../docs/delivery/java-react-refactor/p2-sales-order.yaml) 与 [主数据只读 OpenAPI](../docs/delivery/java-react-refactor/master-data-read.openapi.yaml)。页面列表还没有单独的 OpenAPI。

## 启动与验证

| 范围 | 命令与入口 |
| --- | --- |
| 前端 | 在 `frontend/` 按 [前端 README](../frontend/README.md) 安装、生成路由类型和启动。常规检查为 `pnpm run tsc`、`pnpm test`、`pnpm build`。 |
| Java 后端 | 从本子项目根目录运行 `mvn -f backend/pom.xml verify`，定向测试可加 `-Dtest=类名`。环境和试点启动见 [后端 README](../backend/README.md)。 |
| 前后端联调 | 按 [接口规则](rules/api-contract.mdc) 核对鉴权、响应形状、金额精度和流式状态，记录上游及数据来源。真实服务验证单独标明。 |

概览文档在 [docs](docs/)，详细需求、契约和验收仍在 [交付目录](../docs/delivery/)。目录任务见 [tasks](tasks/)；进行中的交接仍以 [handoff.md](handoff.md) 为准。
