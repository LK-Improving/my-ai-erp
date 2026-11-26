# AiNativeERP 重构概要设计

**业务试点设计评审稿，尚待冻结。** Java 工程骨架与业务试点分别验收。冻结需求来自同目录 [README.md](README.md)；四页原型覆盖工作台、销售订单、AI 助手与审批。目标为保留现有 React，Java/Spring Boot 模块化单体与 .NET 逐阶段共存，优先沿用 API 和 SQL Server。当前工程工作限于 Java 骨架。执行顺序见 [refactor-plan.md](refactor-plan.md)，规则见 [design-detail.md](design-detail.md)。

## 用户流程

| 页面 | 业务与交互 | 当前系统去向 / 本轮边界 |
| --- | --- | --- |
| 工作台（REQ-01） | 登录后看经营指标及待处理事项，进入订单、AI、审批 | 页面当前主读 `GET /api/Dashboard/overview`；该接口无快照会写库。原型模拟整页；P1 验证真实接口；选做 UI 联调时以默认关闭的独立开关接入既有 `GET /api/SalesDashboard/latest`，其他卡及待办不算已迁移，不杜撰待办端点 |
| 销售订单（REQ-02） | 筛选 → 选单 → 查看金额、明细及履约关联/阶段 | `SalesPage.jsx`、`SalesOrderController`、`SalesService`、`OrderFulfillmentService`；原型只使用虚构订单，不提交 |
| AI 助手（REQ-03） | 问实时业务 → 查询结果；缺信息 → 澄清后再问；写意图 → 展示待确认草稿 | 页面与侧栏 → Chat → 编排及工具 → 应用用例；知识与交易数据走不同来源。草稿表示未执行，不将模型自然语言当作确认或状态 |
| 审批（REQ-04） | 核对对象、变更、风险 → 模拟批准/拒绝 → 看模拟执行结果 | `ApprovalPanel.jsx` → `ApprovalController` → `ApprovalWorkflowService` 是现有入口；原型不访问这类写接口，批准与执行成功分开呈现 |

## 目标架构与取舍

现有 React/Vite/Ant Design 和 React Router 原位增量优化。保持同源 `/api`、导航与身份上下文；若 P1 选做 UI 联调，先独立拆出销售指标读取及失败状态，避免无关卡片请求串行阻塞，清理过期/已卸载请求；只在构建与瀑布实测表明确有收益时做路由懒加载，不换前端框架。跳转能力由现有导航/路由承接，隐藏按钮不能替代服务端鉴权。

Java 采用 **Spring Boot 模块化单体**，统一构建和部署，代码沿用公司平台先分层再分业务的习惯，使用 `controller`、`service`、`mapper`、`model`。首个销售快照试点只需读查询、兼容 VO 和测试；没有该切片的命令、领域写模型、发布订阅、外部 BFF 或新缓存，均不适用。后续业务模块用应用接口调用别域，不跨模块直接访问其写仓储；跨域流程在切换前由现有 .NET 负责。G2 后分批迁移各基础业务域，随后再推进 AI。范围和前置关系见 [基础 ERP 迁移批次](refactor-plan.md#基础-erp-迁移批次)。采用现有 SQL Server 及 Qdrant（向量仅派生数据），不换库、不引入新消息中间件。

| 组件/模块 | 职责与依赖 |
| --- | --- |
| 同源接入层（部署假设，非新业务服务） | 可进行 HTTP 方法+精确路径分流，保持请求和认证头、响应状态及取消语义；仅选中只读试点路由到 Java，其余 .NET；验证灰度和回切能力，不假定已配置 |
| Spring Boot 工作台查询 | 提取最新销售快照并序列化现有外部形状；只读 SQL 身份；不依赖 .NET 的业务 Service、模型或 Qdrant；故障回切同一只读路径 |
| 现有 .NET WebApi / Application | 仍是登录签发、未迁路由及全部现有业务写者；应用服务处理领域规则、跨域变更与审计；工作台数据由原有刷新机制生成 |
| .NET AI / Agent / MCP | 保留现有 Chat/流式及工具治理；MCP 独立宿主只转发工具网关，不直连库；模型、RAG 与审批继续使用现有边界。基础 ERP 验收后启动 P3，再按验证结果决定迁移范围 |
| SQL Server / Qdrant | SQL 为业务、审批、会话及审计权威存储；Qdrant 为向量索引，按集合/文档类别治理；不得用 RAG 代替实时 ERP 查询 |

**为何不一次替换**：订单确认会检查库存，缺货时可能创建生产草稿，并发布事件。审批涉及普通页面、AI 和 MCP；一次换栈无法低成本验证同一业务副作用和回滚。**为何不拆微服务**：当前可共享部署/事务边界，先把领域写集合和调用关系认清，暂不引入网络事务与额外运维。**为何不选择聚合 GET**：它会落库，破坏试点只读保证；单路由指标覆盖少，但能隔离验证并安全回切。**为何暂不重写 Agent**：业务可先迁而不牺牲原 JWT/SSE/工具入口的兼容；治理行为通过独立闸门后再决定。

## 架构目录（现状 / 拟建逻辑目录）

~~~text
frontend/src/
  App.jsx, components/ErpLayout.jsx     # 现有路由与导航
  pages/                               # DashboardPage、SalesPage、AIAssistantPage 等
  components/                          # AISidebar、ApprovalPanel 等
  utils/                               # getAuthHeaders、readJsonResponse 所在请求工具
src/
  AiNativeERP.WebApi/                   # 保留接口、业务 ToolHandlers 和 DI
  AiNativeERP.Application/Services/     # 现有用例与业务写入
  AiNativeERP.Domain/Entities/          # 当前实体
  AiNativeERP.Infrastructure/          # SQL 映射、迁移、补建等数据库基础设施
  AiNativeERP.Agent/, AiNativeERP.AI/   # 编排/审批/意图/RAG
  AiNativeERP.McpServer/               # 现有 MCP 宿主
  AiNativeERP.Tests/                   # 当前单元与集成测试
my-ai-erp/backend/                       # Java 单模块工程
  pom.xml                                # 依赖与构建
  src/main/java/com/ainativeerp/           # 应用启动入口
  src/main/resources/application.yml     # 应用与数据源配置
~~~

P1 在 `controller/sales`、`service/sales`、`mapper/sales` 与 `model/sales` 中实现销售快照，测试沿用被测类的包路径。订单、采购、库存、生产、财务和人力等能力在各自迁移时加入。完整目录与依赖方向见 [P0 目录建议](p0-baseline.md#后端目录建议)。Flyway 受管脚本目录仅在 DDL 权限移交计划通过后再定，P1 运行实例不启用自动迁移。

## 部署与验收假设

当前开发入口见 [repowiki.md](../../../../repowiki.md)、容器映射见根目录的 `docker-compose.yml`。工程使用 Java 21、Spring Boot、MyBatis-Plus 和 SQL Server JDBC 驱动，试点运行资源和入口分流由技术与运维在隔离环境验证；没有证据则不假设现网已有网关、健康检查、流式代理能力或真实多租户工作台。Identity 仍由 .NET 签发 JWT，Java 应从受控配置验证，不拿生产令牌或签名材料做评审；SQL 用隔离合成库，Java 测试账号仅 SELECT，关闭启动 DDL。数据层、接口、健康与异常行为由隔离环境核对后才冻结。支持灰度与回切，但不在本轮动部署。
