# AiNativeERP 后端骨架

Java 21、Maven 单模块。Spring Boot 3.5.16，MyBatis-Plus Boot 3 starter 3.5.16，SQL Server JDBC 版本由 Spring Boot 管理。启动类是 `com.ainativeerp.ErpApplication`。

默认模式没有业务接口、JWT、数据库迁移或种子数据。销售快照、订单列表和履约详情只在同时启用 `sqlserver` 和 `sales-pilot` 时注册，其他模式仍全部拒绝。写入口不注册。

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

只有显式启用 `sqlserver` 时，才导入 Spring Boot 标准数据源、JDBC 事务管理器和 `JdbcTemplate` 自动配置。SQL 初始化自动配置仍然排除，并且 `spring.sql.init.mode=never`。本骨架没有迁移脚本。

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
- 本工程不建表、不跑迁移、不执行 DDL/DML。`sqlserver` 单独启用时仍不开放业务接口

## sales-pilot profile

`GET /api/SalesDashboard/latest` 只在 `sqlserver` 和 `sales-pilot` 同时启用时注册。只按 `StatDate` 倒序读取 `SalesDashboards` 一行，不刷新、不回填。批准清单没有默认账号，角色和通配符不能放行。

四个变量没有默认值，缺一或密钥不足 32 个 UTF-8 字节时启动失败：

| 变量 | 作用 |
| --- | --- |
| `ERP_SALES_PILOT_JWT_SECRET` | 原始 UTF-8 字节的 HS256 密钥，至少 32 字节 |
| `ERP_SALES_PILOT_JWT_ISSUER` | 与旧 Web API 相同的签发方 |
| `ERP_SALES_PILOT_JWT_AUDIENCE` | 与旧 Web API 相同的受众 |
| `ERP_SALES_PILOT_ALLOWED_IDENTITIES` | CSV。每项是精确的 `用户名@TenantId`，至少一项 |

用户名只取已校验令牌中的长 URI Name 声明 `http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name`，再与 `TenantId` 做精确匹配。`unique_name`、角色和通配符都不放行。过期校验保留旧接口 5 分钟时钟偏差，没有 `exp` 的令牌拒绝。401 只有 `WWW-Authenticate: Bearer`，没有响应体。403、404、500 返回 JSON。媒体类型是 `application/json`，字符集 UTF-8。内嵌容器写出的头是 `application/json;charset=utf-8`，与旧采样里带空格的写法是同一类型。

同一对 profile 还注册 `GET /api/SalesOrder` 和 `GET /api/SalesOrder/{id}/fulfillment`。批准清单是销售订单读取权限的试点等价点。清单未命中、主体缺失，或 `TenantId` 不是订单表 `uniqueidentifier` 的标准文本时，返回 403，并且不查询。列表只返回该租户未删除订单，可选 `startDate`、`endDate` 按 `OrderDate` 闭区间过滤，按日期倒序，数组没有包装。明细保留 `productName`，值为空，查询不连接产品表。日期无法解析时返回 400，媒体类型是 `application/problem+json`，标题是 `One or more validation errors occurred.`，其余错误字段不变。开始晚于结束时返回 200 空数组。履约成功响应是 `success`、`message`、`data`，成功时 `success` 为 true，`data` 是履约状态。不属于当前租户、不存在或已删除时，先按当前 `TenantId` 查询，再返回 500，标题仍是「服务器内部错误」，说明是「订单不存在: {id}」，不返回对方单号，也不写入。订单标识不是 `uniqueidentifier` 时返回 404，并且不查询。查询显式带 `TenantId` 和 `IsDeleted = 0`。`GET /api/SalesDashboard/latest` 与 `GET /api/SalesOrder` 的金额字段（`totalOrderAmount`、`growthRate`、`totalAmount`、`discountAmount`、`taxAmount`、`netAmount`、`grossMargin`、`unitPrice`、`discount`、`lineTotal`）以 JSON 字符串传输，定点两位小数，例如 `"12500.25"`、`"-2.50"`、`"0.00"`，空值仍是 JSON `null`。Java 侧保持 `BigDecimal`，序列化不用 `double` 或 `float`，也不丢掉刻度。改成字符串是因为浏览器按双精度解析 JSON 数字，`9999999999999999.99` 会被截成错误整数。前端必须按十进制解析这些字符串，不能用 `Number` 或 `parseFloat`。数量、标识、状态、时间和布尔保持原类型。时间仍保留到秒，不附加时区。快照的 `topProducts`、`salesTrend` 仍是字符串，内容不展开成 JSON 数组或对象。其它 500 只返回通用错误说明。

```powershell
$env:ERP_SQLSERVER_URL = "jdbc:sqlserver://<host>:1433;databaseName=<db>;encrypt=true"
$env:ERP_SQLSERVER_USERNAME = "<user>"
$env:ERP_SQLSERVER_PASSWORD = "<password>"
$env:ERP_SALES_PILOT_JWT_SECRET = "<at-least-32-byte-utf8-secret>"
$env:ERP_SALES_PILOT_JWT_ISSUER = "<issuer>"
$env:ERP_SALES_PILOT_JWT_AUDIENCE = "<audience>"
$env:ERP_SALES_PILOT_ALLOWED_IDENTITIES = "<username>@<TenantId>"
mvn -f my-ai-erp/backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=sqlserver,sales-pilot"
```

定向测试不连接真实 SQL Server。库上的只读对照和回切由验收单独执行。
