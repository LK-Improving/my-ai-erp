# Java 重构 P0 基线核对

旧系统试点接口的 HTTP 基线已在隔离环境采集。G0 已明确 P1 隔离试点范围。正式环境的消费者、作业和存量库归属需在切换前核对。Java 工程目录和分层已确定，骨架验证与业务试点验收分别记录。

## 试点契约实测

用 `git archive HEAD src` 导出 `a6bc7aa` 的已提交源码，再用仓库 Dockerfile 构建 `ainativeerp-p0-baseline:a6bc7aa`。镜像 ID 为 `sha256:c8326c03296a5e2d203848125cb8e165b6ef2dd15315b71ea7f1baed3e644a20`。工作区中 `Program.cs` 等文件存在既有改动，本报告中的运行证据对应已提交版本。

在独立 Docker 内部网络运行 Web API、SQL Server 2022、Qdrant 和 HTTP 采样器。SQL Server 只装载应用启动生成的合成数据，认证使用临时合成 JWT。采样针对 `GET /api/SalesDashboard/latest`。空表和表缺失由独立库管理员准备，完成后清除了临时容器和网络。

| 场景 | 实测状态 | 响应与数据证据 |
| --- | --- | --- |
| 缺令牌、签名不匹配、令牌过期 | 每项 `401` | 有 Bearer challenge，无响应体、无 Content-Type |
| 有效合成 JWT，存在快照 | `200` | `application/json; charset=utf-8`。裸对象，16 个字段。`totalOrderAmount` 是 JSON 数字，`topProducts` 和 `salesTrend` 是 JSON 字符串，`statDate` 样例没有时区后缀。请求前后快照行数均为 1，内容散列一致 |
| 有效合成 JWT，快照空表 | `404` | `application/json; charset=utf-8`。响应字段 `title/status/detail/instance/traceId/timestamp`，标题为“资源不存在”。请求前后均为 0 行，快照内容散列一致 |
| 有效合成 JWT，快照表缺失 | `500` | `application/json; charset=utf-8`。错误字段集合与 `404` 相同，标题为“服务器内部错误” |

采样前移除了应用身份用于初始化的 `db_owner` 权限。SQL Server 实测 `SELECT=1`，`INSERT/UPDATE/DELETE/CREATE TABLE/ALTER=0`。两个快照用例的行数和内容散列均未变化。空快照请求期间，SQL Server Extended Events 按应用名捕获到 2 条查询相关的语句事件，包含快照 SELECT，DDL/DML 事件为 0。这是隔离环境单次空快照请求的证据。

旧 API 文档对 `404/500` 同时列有 `application/json`、`application/problem+json`。本次旧版本实测两者均返回 `application/json; charset=utf-8`，应在契约冻结时记录该结果。有效合成 JWT 的 `200` 只证明旧接口的认证行为。试点新增的全局读取人群及其拒绝响应仍待确认，不计入旧接口已验证行为。

证据文件位于本机临时目录 `ainativeerp-p0-a6bc7aa-20261125`，包含 `sample-isolated.ps1`、`sample.py`、`http-final.jsonl` 和补采语句事件的 `sample-audit.ps1`。目录外的服务未用于采样。参考 [兼容草案](pilot-api.yaml#L15)、[查询实现](../../../../src/AiNativeERP.Application/Services/DataAnalyticsServices.cs#L42) 和 [异常映射](../../../../src/AiNativeERP.WebApi/Middleware/GlobalExceptionHandler.cs#L37)。

## 消费者和所有权

| 能力 | 当前消费者或入口 | 当前写入方及试点边界 |
| --- | --- | --- |
| 单独的销售快照 `GET /api/SalesDashboard/latest` | 仓库内未找到现行前端直接调用。P1 用独立 API 对照请求 | 旧服务从 `SalesDashboards` 按 `StatDate` 倒序取一行。Java 试点只读该表，快照生成继续由旧服务承担。表无租户列 |
| 工作台 `GET /api/Dashboard/overview`、`POST /api/Dashboard/refresh-all` | `my-ai-erp/frontend` 工作台 | 旧聚合读取可触发刷新，前端读取失败也可触发刷新。聚合接口、销售快照的手动刷新和应用启动刷新均保留旧写入方 |
| 登录、订单及各业务页 | 新前端 `services/auth`、`services/sales`、采购、库存、财务、人力和生产服务 | 旧 Web API 签发 JWT 并承接现有业务写入。销售履约的库存、采购和生产写集合在移交前仍归旧业务流程 |
| Chat、会话、SSE、工具审批和 MCP | 新前端 `services/chat`、`services/streaming`、`services/approval`，以及 MCP 的 Tool Gateway 客户端 | 旧服务维持会话、工具、审批和审计。Java 试点不接入这些路由和业务写入 |
| 初始化与数据结构 | Web API 启动、EF 迁移、会话与审批补建、种子和看板刷新 | P1 Java 使用只读身份，关闭自动建表和迁移。旧初始化继续持有写入。存量库表结构和部署侧作业清单待核对 |

当前前端以 [维护入口](../../../README.md#L3) 为准。工作台实际请求见 [工作台服务](../../../frontend/src/services/dashboard/index.ts#L87) 和 [失败处理](../../../frontend/src/pages/Dashboard/index.tsx#L80)。旧系统的读写入口和运行时初始化见 [控制器](../../../../src/AiNativeERP.WebApi/Controllers/DataAnalyticsControllers.cs#L20)、[读写服务](../../../../src/AiNativeERP.Application/Services/DataAnalyticsServices.cs#L42)、[启动流程](../../../../src/AiNativeERP.WebApi/Program.cs#L684)。仓库外的调用方及部署队列、定时任务、人工写入尚未完成盘点。

## 后端目录建议

Java 后端位于 `my-ai-erp/backend/`。沿用公司平台先分层再分业务的组织方式，采用新版分层约定 `controller`、`service`、`mapper`、`model`。下面的 `sales` 文件是 P1 试点设计。首期只迁移销售快照查询。未来迁移工作台聚合时，由工作台调用各业务模块公开的查询接口。各业务包使用同一个构建和部署单元，按实际迁移范围扩展。

```text
my-ai-erp/
  frontend/
  backend/
    pom.xml
    src/main/java/com/ainativeerp/
      ErpApplication.java
      controller/sales/SalesSnapshotController.java  # 保留 GET /api/SalesDashboard/latest
      service/sales/SalesSnapshotService.java        # 全局数据授权、读取用例、只读事务
      mapper/sales/SalesSnapshotMapper.java           # MyBatis-Plus 快照查询
      model/sales/entity/SalesSnapshot.java           # SQL 快照映射
      model/sales/vo/SalesSnapshotVO.java             # 对外响应 record
      security/                                      # JWT 验证与主体映射
      exception/ApiExceptionHandler.java              # 兼容已实测的错误响应
    src/main/resources/
      application.yml                   # 配置项和无密钥默认值
    src/test/java/com/ainativeerp/
      controller/sales/                 # HTTP 契约与鉴权
      service/sales/                    # 全局数据授权
      mapper/sales/                     # SQL Server 只读集成测试
```

依赖方向为 `Controller → Service → Mapper`，通过构造器注入。Controller 将查询结果适配成 `SalesSnapshotVO`，Service 执行已确认的全局数据授权并持有只读事务。试点 Mapper 由 MyBatis-Plus 集成，按 `StatDate` 倒序读取一条快照并映射成 `SalesSnapshot`。固定查询放在 Mapper 中，动态 SQL 有独立复杂度时再用 SQL Provider 或 Mapper XML。SQL Server 账号仅授予试点查询所需的 `SELECT` 权限。统一异常处理保留已实测的状态码、字段和 `application/json` 响应类型。

后续编写或评审 Java/Spring Boot 架构时，先加载 `java-springboot`，按任务参考 `references/rest-api.md` 和 `references/data.md`。已有工程时先从构建文件和现有代码核对版本、数据访问方式与包约定。新工程同时遵循 `springboot-layered-architecture`，按实际用例创建各层的业务子包。需要 Java 动态 SQL 时，Provider 放在对应 Mapper 的 `provider` 子包。Spring Boot 技能用于校对构造器注入、事务、响应类型和异常边界。

阶段 P1 采用 MyBatis-Plus 访问 SQL Server。骨架使用 Java 21、Spring Boot 和 Maven 单模块，依赖版本见工程 `pom.xml`。P1 的数据库接入与运行环境仍需在隔离环境验证。

## G0 签认范围

- P1 在隔离合成环境只验证 API，候选入口为 `GET /api/SalesDashboard/latest`。继续使用旧 Web API 签发者、受众与签名规则。Java 只允许服务端明确批准的 `用户名 + TenantId` 组合读取全局快照，未批准的已认证主体返回 `403` JSON。批准清单无默认账号。隔离旧 Web API 登录实测，HS256 令牌的用户名取自 `http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name`，并包含 `TenantId`。验证使用本轮临时密钥，`unique_name` 未承载该用户名。P1 实测旧资源接口另会接受 HS384。用户确认试点和回切入口保持仅接受 HS256，HS384 返回空 `401` 和 `WWW-Authenticate: Bearer`，列入成对差异验收。
- 基线版本是 `a6bc7aa` 的已提交旧 Web API 和 P0 隔离镜像。Java 以 SQL Server 专用只读账号读取 `SalesDashboards`。合成数据由隔离库管理员准备，旧 Web API 仍负责旧快照的生成和写入。
- P1 路由与回切验证限定在自建测试入口，只按 HTTP 方法和准确路径切换。旧服务仅作为隔离环境的回切目标，试点入口的访问边界在回切时也需保持。正式运行配置与外部调用方调查留在放量前验收。
- P2 只读切片沿用同一身份规则：继续使用旧 JWT 的长 URI `Name` 与 `TenantId`。订单和履约数据按 `TenantId` 过滤，服务端只读该租户的行，跨租户返回 `404` 而非 `403`，避免泄露他人单据是否存在。写入口（创建、提交、审批、驳回、确认履约）不迁入 Java。
- 本次签认允许开发和验证 P1。G1 的成对请求、性能和回切证据由 P1 交付。P2 代码实施以 G1 为前置。

## G0 核对

| 验收项 | 本轮结论 |
| --- | --- |
| 旧接口 `200/401/404/500` 的隔离实测 | 已取得提交版样例。待核对计划接管的运行版本及其鉴权、媒体类型差异 |
| 空快照零 DML | 隔离环境验证通过。SQL 语句审计捕获快照 SELECT，DDL/DML 为 0，空表前后数据一致 |
| 表、路由、作业所有者及消费者 | 已盘点仓库可见的试点链路与主要消费者。外部消费者、部署作业和存量数据库元数据待核对 |
| REQ-01～06 的设计追溯 | 已有原型检查及设计映射，参见 [独立设计验收报告](qa-report.md#L29) |
| 目录、全局报表授权、运行与回切 | Java 骨架已验收。隔离验证的试点授权和拒绝格式已确认，接入和回切由 P1 实测 |

项目经理前两次运行因 Grok 回复流提前结束，第三次提交了独立的只读复核。该复核依据原设计包，确认需求可追溯、试点范围清晰和 G0 未通过。其回执列为待测的旧接口四类响应和空快照零写入，已由本报告的隔离实测补齐。后续确定以公司平台分层习惯和个人分层技能为依据，用各层的 `sales` 子包承载销售快照，未来工作台聚合调用各域查询接口。Java 对照请求、React 真联调以及回切演练属于 P1。冻结与签认条件见 [执行计划](refactor-plan.md#L9)。
