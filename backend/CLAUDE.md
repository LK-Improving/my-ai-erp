# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

@../.agents/rules/spring-layer.mdc
@../.agents/rules/api-contract.mdc

Java 21、Maven 单模块，启动类 `com.ainativeerp.ErpApplication`。Spring Boot 3.5.16，MyBatis-Plus 3.5.16。日常业务 API 仍是父仓库 .NET。这里注册销售只读、登录、主数据和页面列表只读，以及已确认的财务、人力、生产、采购、库存详情与写入，审计查询和统计，导入导出，履约确认，以及销售订单的创建、提交、审批和驳回，以及四块看板的按日读取和刷新，以及客户、产品和供应商的新增。

## 命令

在本目录：

```bash
mvn verify
mvn -Dtest=SalesOrderEndpointTest test
mvn -Dtest=SalesSnapshotEndpointTest,SalesOrderServiceTest test
mvn spring-boot:run
mvn spring-boot:run "-Dspring-boot.run.profiles=postgres,sales-pilot"
```

从 `my-ai-erp/` 时加上 `-f backend/pom.xml`。默认端口 `8080`（`SERVER_PORT` 可改）。`curl -i http://localhost:8080/` 在默认模式下应是 `403`。定向测试不连接真实 SQL Server。库上的只读对照和回切走 `../docs/delivery/java-react-refactor/` 的隔离验收，不要在单元测试里连开发库或生产库。

## 运行边界

`ErpApplication` 排除数据源、JDBC 事务、`JdbcTemplate`、SQL 初始化、Flyway 和 `UserDetailsService`。默认配置不创建数据源，全部 HTTP 拒绝。

`sqlserver` profile 才导入 JDBC 自动配置，并且不导入 Flyway。`ERP_SQLSERVER_URL`、`ERP_SQLSERVER_USERNAME`、`ERP_SQLSERVER_PASSWORD` 缺一不可，仓库没有默认值。`SPRING_DATASOURCE_*` 覆盖同样算数；三者任一空白或仍含未解析的 `${...}`，启动失败。`spring.sql.init.mode=never`。`sqlserver` 不建表、不跑迁移、不执行 DDL/DML。只开 `sqlserver` 仍然没有业务接口。

`postgres` 与 `sqlserver` 互斥。它导入 JDBC 和 Flyway，把 `classpath:db/migration` 应用到 schema `erp`。地址、用户名和口令是 `ERP_POSTGRES_URL`、`ERP_POSTGRES_USERNAME`、`ERP_POSTGRES_PASSWORD`，仓库没有默认值。只开 `postgres` 不注册业务接口。一次性迁移可再加 `--spring.main.web-application-type=none --erp.postgres.exit-after-migrate=true`。

`sales-pilot` 必须和 `postgres` 一起开，才注册：

- `GET /api/SalesDashboard/latest`
- `GET /api/SalesOrder`
- `GET /api/SalesOrder/{id}/fulfillment`
- `POST /api/auth/login`
- `GET /api/auth/me`

登录读 Flyway V3 的 `erp."LoginAccounts"`。口令只存 bcrypt。签发的 `TenantId` 是 UUID，允许名单必须使用这个 `用户名@TenantId`。响应不返回 `PasswordHash`。

同一组 `postgres` 与 `sales-pilot` 下还注册 `GET /api/chat/health`（`controller/chat`，复用销售 JWT 与允许名单）。它只返回 provider/model/endpoint 和 `configOk`，缺对话密钥时返回 503 与可读原因，不含密钥，不调用模型。模型配置由 `config/AiProperties` 在所有 profile 下绑定，沿用 .NET 同名环境变量（`CHAT_*`、`DEEPSEEK_API_KEY`、`EMBEDDING_*`、`OLLAMA_*`、`QDRANT_*`），缺 key 不阻断启动，非法 provider 启动失败。同一组 profile 下 `controller/toolgateway` 注册 `GET /api/tool-gateway/tools`：需销售 JWT 与允许名单，返回 `success/data/count`，先按 `category` 再按 `name`，只列 `query_data`、`query_customer`、`query_sales_order`、`query_inventory`、`query_purchase_order` 这 5 个只读工具。`service/tool` 的 `ToolRegistry` 定义目录，`ToolPermissionGuard` 复用 `service/auth/RolePermissions`，`ToolExecutionRuntime` 只接受 `ReadOnlyToolHandler`，不写库、不回调 .NET。S1 不提供 execute；S2 在 `service/tool/handler` 实现了 5 个只读处理器，只由聊天编排内部调用，工具网关仍无 execute。同一组 profile 下 `controller/chat` 注册 `POST /api/chat/send`、`GET/DELETE /api/chat/history/{id}` 和 conversations 六类路由：身份取 JWT Name/TenantId，允许名单外 403，`erp.chat.allow-anonymous-dev=true` 时才回退 demo 身份；编排用 Spring AI 1.1.5 OpenAI 兼容客户端，工具内部执行关闭，手动最多 4 轮、单工具最多 2 次；会话与历史读写 `erp."ConversationSessions"`/`"ConversationMessages"`，标题截断 50，所有语句带 `UserId` + `TenantId`。同一组 profile 下 `POST /api/chat/stream` 复用这套编排：工具轮次不推事件，最终回答逐 token 写成 `text/event-stream`，顺序是 `meta`、`content`、`done`，异常是 `error`。开流先写 user，取消或异常不写 assistant。

再启用 `master-data-pilot`，才注册主数据 GET，以及这些精确列表 GET：`/api/InventoryTransaction`、`/api/Employee`、`/api/Attendance`、`/api/PurchaseOrder`、`/api/ProductionOrder`、`/api/Bom`、`/api/Invoice`、`/api/Expense`、`/api/Payment`。这些列表的子路径和 POST 不由 domain 注册。员工查询不选 `IdCard` 和 `BaseSalary`。这些列表金额是 JSON 数字。

同一组 profile 下，`finance` 包另外注册发票、付款、费用的详情和创建，发票的开具与作废，费用的提交、审批、驳回和标记付款，以及 `/api/AccountReceivable`、`/api/AccountPayable` 的列表、详情、创建和 `/{id}/payment`。三个列表 GET 仍留在 domain。`hr` 包注册部门的新增和修改，员工的新增、修改、详情和离职，考勤的签到、签退和详情，以及请假、工资的列表、详情和状态命令。员工响应不返回 `IdCard` 和 `BaseSalary`。部门列表和详情、员工列表、考勤列表仍走原来的 GET。`production` 包注册 BOM 的创建、修改和详情，生产订单的创建、详情、下达、完工和取消，以及工单、领料的列表、详情、创建和状态命令。BOM 和生产订单的列表 GET 仍留在 domain。`purchase` 包注册供应商的新增、修改和删除，采购订单的创建、修改、详情、提交、审批、取消和按单号查询，以及采购入库的列表、详情、创建和完成。供应商 GET 和采购订单列表 GET 仍走原来的只读接口。主数据链另外注册 `POST /api/Customer`。`POST /api/Product` 也已注册。.NET 产品控制器仍然只有列表 GET。`inventory` 包注册仓库的新增、修改和删除，库存流水的新增和详情，以及库存移动、盘点的列表、详情、创建和状态命令。仓库 GET 和库存流水列表 GET 仍走原来的只读接口。调拨完成和盘点审批会改 `InventoryBalances` 并写流水；新余额行的 `TenantId` 用空 UUID，与现有余额一致。`audit` 包注册审计日志的查询、详情和统计，不注册写入。`exchange` 包注册导入、导出和模板；导出是空工作簿，导入不写库。`fulfillment` 包注册 `POST /api/OrderFulfillment/{id}/confirm`、`GET /api/OrderFulfillment/{id}/status` 和 `POST /api/SalesOrder/{id}/confirm-fulfillment`。`GET /api/SalesOrder/{id}/fulfillment` 仍走销售只读。确认会把允许的订单写成已审批，库存不足时新增草稿生产订单。销售订单的创建、提交、审批和驳回与销售只读同组 profile。创建把租户写成调用方 UUID。提交、审批和驳回不检查当前状态。`dashboard` 包在同一组 profile 下注册销售、库存、生产、财务看板的按日 GET 和 `refresh`，以及 `POST /api/Dashboard/refresh-all`。`GET /api/SalesDashboard/latest` 仍是销售快照，总览 GET 仍不在缺行时自动重算。看板刷新按 .NET 重算当月并按 `StatDate` 覆盖；总览金额仍是两位小数字符串，看板实体金额是 JSON 数字。`approval` 包注册工具审批的待办、详情、通过和驳回；批准只改状态，不执行原工具。`aialert` 包注册预警的检查、列表、确认和解决。`POST /api/chat/analyze-dashboard` 随 `postgres & sales-pilot` 注册，强制 JWT 与允许名单，复用 `CHAT_ENDPOINT`，不调工具、不读写会话。

试点 JWT 与允许名单没有默认值：`ERP_SALES_PILOT_JWT_SECRET`（至少 32 个 UTF-8 字节）、`ERP_SALES_PILOT_JWT_ISSUER`、`ERP_SALES_PILOT_JWT_AUDIENCE`、`ERP_SALES_PILOT_ALLOWED_IDENTITIES`（CSV，每项精确的 `用户名@TenantId`）。用户名只取已校验令牌里的长 URI Name 声明，再和 `TenantId` 精确匹配。角色、通配符、`unique_name` 都不放行。不要把 .NET 连接串、Compose 口令或生产库地址写进本工程。

## 代码怎么分

包根 `com.ainativeerp`。`controller/sales` 接 HTTP 和参数，`service/sales` 做只读查询，`mapper/sales` 写 SQL 和选列。表行在 `model/sales/entity`，响应在 `model/sales/vo`，不要混用。`security/` 校验令牌和批准清单，`exception/` 保持现有错误形状。

查询必须带契约里的租户条件和 `"IsDeleted" = FALSE`。标识符保持引号和原大小写。可选 timestamp 参数要 `CAST(... AS timestamp)`，否则空值会让 PostgreSQL 无法判断参数类型。快照只按 `StatDate` 倒序读 `SalesDashboards` 一行，不刷新、不回填。订单列表是裸数组，不是分页包；行上的 `productName` 来自 `ProductNameAtOrder`，不连接产品表。履约成功体是 `success`、`message`、`data`。金额字段用 `BigDecimal`，序列化成两位小数字符串，不用 `double` 或 `float`。契约以 `../docs/delivery/java-react-refactor/pilot-api.yaml` 和 `p2-sales-order.yaml` 为准。写入和切流要单独确认，不要顺手加上。
