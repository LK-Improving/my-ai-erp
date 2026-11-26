# My AI ERP 架构索引

My AI ERP 位于 AiNativeERP 主 Git 仓库下。新前端由 Umi 4.7、内置 Vite、React 18、TypeScript、Ant Design 5 和 pnpm 组成。日常业务 API 由主仓库的 .NET Web API 提供。Java 21、Spring Boot 3.5、Maven 和 MyBatis-Plus 承载独立的 SQL Server 销售只读试点。父目录的旧前端供行为对照。 [项目入口](../README.md) · [主仓库架构](../../repowiki.md)

## 按任务定位

| 任务 | 入口与职责 |
| --- | --- |
| 前端运行与路由 | [Umi 配置](../frontend/config/config.ts) 管构建和开发代理，[路由表](../frontend/config/routes.ts) 派生菜单和访问规则，[运行时](../frontend/src/app.tsx) 与 [访问判断](../frontend/src/access.ts) 处理会话入口。 |
| 后台页面 | [公共布局](../frontend/src/layout/index.tsx) 组装导航和页面。[业务页面](../frontend/src/pages/) 调用 [领域服务](../frontend/src/services/)。通用组件放在 [components](../frontend/src/components/)。 |
| AI 助手与审批 | [AI 全页](../frontend/src/pages/AIAssistant/)和[助手侧栏](../frontend/src/features/assistant/)共用聊天会话逻辑和 [SSE 解析](../frontend/src/services/streaming/sse.ts)。[命令面板](../frontend/src/features/command-palette/)使用普通 JSON。[审批面板](../frontend/src/features/tool-approval/)通过 [审批服务](../frontend/src/services/approval/) 调用现有接口。 |
| Java 销售试点 | [应用入口](../backend/src/main/java/com/ainativeerp/ErpApplication.java)、[安全配置](../backend/src/main/java/com/ainativeerp/security/)、[销售控制器](../backend/src/main/java/com/ainativeerp/controller/sales/)、[销售服务](../backend/src/main/java/com/ainativeerp/service/sales/)和[查询层](../backend/src/main/java/com/ainativeerp/mapper/sales/)。查询行实体与 API 响应分别放入 [entity](../backend/src/main/java/com/ainativeerp/model/sales/entity/) 和 [vo](../backend/src/main/java/com/ainativeerp/model/sales/vo/)。 |
| 验收与回切 | [交付文档](../docs/delivery/java-react-refactor/README.md)、[快照试点](../docs/delivery/java-react-refactor/p1-verification/README.md)、[订单与履约试点](../docs/delivery/java-react-refactor/p2-verification/README.md)。 |

前端调用方向为页面与功能组件 → 领域服务 → 共享 JSON 请求或 SSE 解析。浏览器访问同源 `/api`，开发代理默认指向 `127.0.0.1:5000` 的 .NET Web API，可用 `API_PROXY_TARGET` 指定其他获准上游。生产托管负责 History 回退与转发。

Java 使用 Controller → Service → Mapper 的查询路径。默认 profile 不创建数据源，拒绝 HTTP 请求。只有同时启用 `sqlserver` 和 `sales-pilot` 才开放销售快照、订单列表和履约详情。试点保留精确的身份允许名单及适用的租户查询边界，未注册写接口、建表或迁移。三条读接口的契约见 [快照 OpenAPI](../docs/delivery/java-react-refactor/pilot-api.yaml) 与 [订单 OpenAPI](../docs/delivery/java-react-refactor/p2-sales-order.yaml)。

## 启动与验证

| 范围 | 命令与入口 |
| --- | --- |
| 前端 | 在 `frontend/` 按 [前端 README](../frontend/README.md) 安装、生成路由类型和启动。常规检查为 `pnpm run tsc`、`pnpm test`、`pnpm build`。 |
| Java 后端 | 从本子项目根目录运行 `mvn -f backend/pom.xml verify`，定向测试可加 `-Dtest=类名`。环境和试点启动见 [后端 README](../backend/README.md)。 |
| 前后端联调 | 按 [接口规则](rules/api-contract.mdc) 核对鉴权、响应形状、金额精度和流式状态，记录上游及数据来源。真实服务验证单独标明。 |
