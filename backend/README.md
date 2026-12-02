# AiNativeERP 后端骨架

Java 21、Maven 单模块。Spring Boot 3.5.16，MyBatis-Plus Boot 3 starter 3.5.16，SQL Server JDBC 版本由 Spring Boot 管理。启动类是 `com.ainativeerp.ErpApplication`。

默认模式没有业务接口、JWT、数据库迁移或种子数据。销售快照、订单列表、履约详情、`POST /api/auth/login` 和 `GET /api/auth/me` 只在同时启用 `postgres` 和 `sales-pilot` 时注册。主数据，以及库存流水、员工、考勤、采购订单、生产订单、BOM、发票、费用、付款的精确列表 GET，还要再加 `master-data-pilot`。同一组 profile 下还注册财务、人力、生产、采购和库存里已确认的详情和写入，以及审计查询和统计、导入导出、履约确认。销售订单的创建、提交、审批和驳回与 `sales-pilot` 一起注册。四块看板的按日读取和刷新，以及 `POST /api/Dashboard/refresh-all`，与 `master-data-pilot` 一起注册。`POST /api/Customer` 和 `POST /api/Supplier` 也在这组 profile 下注册。`POST /api/Product` 也已注册。.NET 产品控制器仍然只有列表 GET。同一组 profile 下还注册工具审批的待办、详情、通过和驳回，以及 AI 预警的检查、列表、确认和解决；批准只改状态，不执行原工具。对话不注册。

## 验证

在仓库根目录执行：

```powershell
mvn -f my-ai-erp/backend/pom.xml verify
```

通过后会完成测试并打出可执行包 `my-ai-erp/backend/target/ainativeerp-backend-0.0.1-SNAPSHOT.jar`。

## 默认启动

```powershell
mvn -f my-ai-erp/backend/pom.xml spring-boot:run
```

默认监听 `8080`。此模式：

- 不创建数据源，不连接 SQL Server，不执行 SQL 脚本，不建表
- 不生成默认用户，不提供登录页
- 全部 HTTP 请求拒绝，响应 `403`，没有跳转到登录页

## sqlserver profile

只有显式启用 `sqlserver` 时，才导入 Spring Boot 标准数据源、JDBC 事务管理器和 `JdbcTemplate` 自动配置。SQL 初始化和 Flyway 仍然排除，并且 `spring.sql.init.mode=never`。这个 profile 没有迁移脚本。

三个变量缺一不可，仓库里没有默认值：

| 变量 | 作用 |
| --- | --- |
| `ERP_SQLSERVER_URL` | JDBC URL，例如 `jdbc:sqlserver://<host>:1433;databaseName=<db>;encrypt=true` |
| `ERP_SQLSERVER_USERNAME` | 登录名 |
| `ERP_SQLSERVER_PASSWORD` | 口令 |

```powershell
$env:ERP_SQLSERVER_URL = "jdbc:sqlserver://<host>:1433;databaseName=<db>;encrypt=true"
$env:ERP_SQLSERVER_USERNAME = "<user>"
$env:ERP_SQLSERVER_PASSWORD = "<password>"
mvn -f my-ai-erp/backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=sqlserver"
```

使用边界：

- 不要把现有 .NET 的 `ConnectionStrings__DefaultConnection`、compose 口令或生产库地址写进本工程
- 最终生效的地址、用户名和口令算上 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD` 的覆盖。三者任一缺失、空白，或仍是未解析的 `${...}`，启动失败
- 三者都是非空且已解析的值时才装配数据源。启动阶段不打开连接，只指向本机关闭端口的完整配置也可以启动
- 启用 profile 前先确认覆盖变量没有指向生产库
- `sqlserver` 不建表、不跑迁移、不执行 DDL/DML。单独启用时仍不开放业务接口

## postgres profile

与 `sqlserver` 互斥。只导入 JDBC 和 Flyway，在已有的 PostgreSQL 里创建 schema `erp`，不碰 `public`，也不注册业务接口。三个变量没有默认值：

| 变量 | 作用 |
| --- | --- |
| `ERP_POSTGRES_URL` | JDBC URL，例如 `jdbc:postgresql://<host>:5432/<db>` |
| `ERP_POSTGRES_USERNAME` | 登录名 |
| `ERP_POSTGRES_PASSWORD` | 口令 |

```powershell
$env:ERP_POSTGRES_URL = "jdbc:postgresql://<host>:5432/<db>"
$env:ERP_POSTGRES_USERNAME = "<user>"
$env:ERP_POSTGRES_PASSWORD = "<password>"
mvn -f my-ai-erp/backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=postgres" "-Dspring-boot.run.arguments=--spring.main.web-application-type=none --erp.postgres.exit-after-migrate=true"
```

迁移脚本在 `backend/src/main/resources/db/migration/`。不要把地址或口令写进本工程。

## sales-pilot profile

`GET /api/SalesDashboard/latest` 只在 `postgres` 和 `sales-pilot` 同时启用时注册。只按 `StatDate` 倒序读取 `SalesDashboards` 一行，不刷新、不回填。批准清单没有默认账号，角色和通配符不能放行。

四个变量没有默认值，缺一或密钥不足 32 个 UTF-8 字节时启动失败：

| 变量 | 作用 |
| --- | --- |
| `ERP_SALES_PILOT_JWT_SECRET` | 原始 UTF-8 字节的 HS256 密钥，至少 32 字节 |
| `ERP_SALES_PILOT_JWT_ISSUER` | 与旧 Web API 相同的签发方 |
| `ERP_SALES_PILOT_JWT_AUDIENCE` | 与旧 Web API 相同的受众 |
| `ERP_SALES_PILOT_ALLOWED_IDENTITIES` | CSV。每项是精确的 `用户名@TenantId`，至少一项 |

用户名只取已校验令牌中的长 URI Name 声明 `http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name`，再与 `TenantId` 做精确匹配。`unique_name`、角色和通配符都不放行。过期校验保留旧接口 5 分钟时钟偏差，没有 `exp` 的令牌拒绝。401 只有 `WWW-Authenticate: Bearer`，没有响应体。403、404、500 返回 JSON。媒体类型是 `application/json`，字符集 UTF-8。内嵌容器写出的头是 `application/json;charset=utf-8`，与旧采样里带空格的写法是同一类型。

同一对 profile 还注册 `GET /api/SalesOrder`、`GET /api/SalesOrder/{id}/fulfillment`、`POST /api/auth/login` 和 `GET /api/auth/me`。登录读 `erp."LoginAccounts"`，口令只存 bcrypt。成功令牌的 `TenantId` 是 UUID，允许名单必须写成同一个 `用户名@TenantId`。错误口令返回 401，`errorCode` 为 `AUTH_FAILED`，响应不含口令哈希。批准清单是销售订单读取权限的试点等价点。清单未命中、主体缺失，或 `TenantId` 不是订单表 `uniqueidentifier` 的标准文本时，返回 403，并且不查询。列表只返回该租户未删除订单，可选 `startDate`、`endDate` 按 `OrderDate` 闭区间过滤，按日期倒序，数组没有包装。明细的 `productName` 读取 `ProductNameAtOrder`，不连接产品表；已迁移的行目前仍是空。日期无法解析时返回 400，媒体类型是 `application/problem+json`，标题是 `One or more validation errors occurred.`，其余错误字段不变。开始晚于结束时返回 200 空数组。履约成功响应是 `success`、`message`、`data`，成功时 `success` 为 true，`data` 是履约状态。不属于当前租户、不存在或已删除时，先按当前 `TenantId` 查询，再返回 500，标题仍是「服务器内部错误」，说明是「订单不存在: {id}」，不返回对方单号，也不写入。订单标识不是 `uniqueidentifier` 时返回 404，并且不查询。查询显式带 `TenantId` 和 `"IsDeleted" = FALSE`。可选日期参数使用 `CAST(... AS timestamp)`。`GET /api/SalesDashboard/latest` 与 `GET /api/SalesOrder` 的金额字段（`totalOrderAmount`、`growthRate`、`totalAmount`、`discountAmount`、`taxAmount`、`netAmount`、`grossMargin`、`unitPrice`、`discount`、`lineTotal`）以 JSON 字符串传输，定点两位小数，例如 `"12500.25"`、`"-2.50"`、`"0.00"`，空值仍是 JSON `null`。Java 侧保持 `BigDecimal`，序列化不用 `double` 或 `float`，也不丢掉刻度。改成字符串是因为浏览器按双精度解析 JSON 数字，`9999999999999999.99` 会被截成错误整数。前端必须按十进制解析这些字符串，不能用 `Number` 或 `parseFloat`。数量、标识、状态、时间和布尔保持原类型。时间仍保留到秒，不附加时区。快照的 `topProducts`、`salesTrend` 仍是字符串，内容不展开成 JSON 数组或对象。其它 500 只返回通用错误说明。

```powershell
$env:ERP_POSTGRES_URL = "jdbc:postgresql://<host>:<port>/<db>"
$env:ERP_POSTGRES_USERNAME = "<user>"
$env:ERP_POSTGRES_PASSWORD = "<password>"
$env:ERP_SALES_PILOT_JWT_SECRET = "<at-least-32-byte-utf8-secret>"
$env:ERP_SALES_PILOT_JWT_ISSUER = "<issuer>"
$env:ERP_SALES_PILOT_JWT_AUDIENCE = "<audience>"
$env:ERP_SALES_PILOT_ALLOWED_IDENTITIES = "<username>@<TenantId>"
mvn -f my-ai-erp/backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=postgres,sales-pilot"
```

本地运行新前端全部已迁移的业务接口时，再加 `master-data-pilot`：`postgres,sales-pilot,master-data-pilot`。看板分析接口随 `sales-pilot` 启用，强制 JWT 与允许名单，通过 `CHAT_ENDPOINT` 使用现有对话模型配置。请求只分析前端提交的摘要，不查库、不调工具、不写会话。见[看板分析契约](../docs/delivery/java-react-refactor/dashboard-analysis.openapi.yaml)。

### S6 知识检索、状态与导入

`ERP_KNOWLEDGE_COLLECTION` 默认留空，`query_knowledge` 工具不会注册，知识库状态/导入接口返回 `503`。显式指定独立文档集合后：

- `query_knowledge` 可经聊天和工具网关调用，要求 JWT 明确授予 `Knowledge.Read`。
- `GET /api/knowledge/status` 返回当前租户在独立集合内的文档数 `{ totalDocuments, collection }`，要求 JWT + 允许名单 + 显式 `Knowledge.Read`。
- `POST /api/knowledge/import?clearFirst=false` 自动确保 Cosine 集合存在（维度对齐 `EMBEDDING_DIMENSIONS`），可选按当前租户清理旧文章，再批量向量化写入传入的 `{ documents: [{ title, content }] }`（缺省时写入内置 6 篇 ERP 制度/手册示例文档），返回 `{ success, imported, failed, totalInDatabase, elapsedSeconds, message }`；要求 JWT + 允许名单 + 显式 `Knowledge.Write`。

集合使用与 `EMBEDDING_DIMENSIONS` 对应的无名 Cosine 向量；文档 payload 包含规范 UUID 字符串 `tenantId`、`documentType: knowledge_article`、`title`、`content`。不要复用 .NET 意图/训练样本集合（`erp_intent_knowledge`），`clearFirst=true` 仅按当前 `tenantId + knowledge_article` 过滤清理，不会影响其他租户数据。

`EMBEDDING_ENDPOINT` 接收文本，Qdrant 接收向量和筛选条件，聊天模型接收有限的命中片段与标题；三者上线前需分别确认数据边界。Ollama 使用 `/api/embeddings`，OpenAI 兼容提供方须配置 `EMBEDDING_API_KEY`。

真实 Qdrant 联调步骤（Docker 启动 Qdrant，配合 SiliconFlow / OpenAI 兼容或 Ollama Embedding）：

```powershell
# 1) 启动隔离 Qdrant v1.13.2
docker run -d --rm --name s6-qdrant-verify -p 127.0.0.1:16333:6333 qdrant/qdrant:v1.13.2

# 2) 使用 SiliconFlow / OpenAI 兼容（无需 Ollama）设置 EMBEDDING_PROVIDER/ENDPOINT/MODEL/API_KEY/DIMENSIONS 后运行：
mvn -B -f backend/pom.xml "-Dtest=RealQdrantKnowledgeIntegrationTest" "-DargLine=-Djdk.attach.allowAttachSelf=true -Ds6.real.qdrant.url=http://127.0.0.1:16333" test

# 3) 测后清理
docker rm -f s6-qdrant-verify
```

定向测试不连接真实 SQL Server。库上的只读对照和回切由验收单独执行。
