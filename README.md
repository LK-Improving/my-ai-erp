# My AI ERP

My AI ERP 是 AiNativeERP 的新前端和 Java 迁移项目。前端覆盖仪表盘、销售、库存、采购、生产、人力、财务，以及 AI 助手、浮动侧栏、命令面板和工具审批。日常业务读写和 AI 请求由父仓库的 ASP.NET Core Web API 提供。Java 目前承载销售快照、订单列表、履约详情，以及开发代理上的登录和当前用户。登录读共享 PostgreSQL。

| 目录 | 用途 |
| --- | --- |
| [frontend/](frontend/) | Umi 4.7、内置 Vite、React 18、TypeScript 和 Ant Design 5。新页面和业务服务从这里维护。 |
| [backend/](backend/) | Java 21、Spring Boot 3.5、MyBatis-Plus。销售和主数据只读走共享 PostgreSQL 的 schema `erp`。`postgres` profile 用 Flyway 维护这个 schema。 |
| [../src/AiNativeERP.WebApi/](../src/AiNativeERP.WebApi/) | .NET 10 Web API，提供当前业务、登录和 AI 接口。 |
| [../frontend/](../frontend/) | 旧 React 前端，供功能对照。 |
| [docs/delivery/java-react-refactor/](docs/delivery/java-react-refactor/) | 重构计划、试点契约、验收和回切记录。 |

## 启动新前端

下文的起始目录为本 README 所在的 `my-ai-erp/`。前端已使用 Node.js 24.22.2 和 pnpm 12.4.1 验证。

### 1. 准备 .NET API

已有开发 Web API 时可以直接复用。前端默认把同源 `/api` 转发到 `http://127.0.0.1:5000`。如果本地还没有 API，可选以下方式。

- **Docker**：根据父仓库的环境变量示例准备开发配置，在父仓库根目录执行 `docker compose up -d --build webapi`。API 对外监听 `5000`，Compose 会启动其声明的依赖。 [环境变量示例](../.env.example) · [Compose 配置](../docker-compose.yml)
- **本机 .NET**：安装 .NET 10 SDK，准备开发 SQL Server，并设置 `ConnectionStrings__DefaultConnection`、`Jwt__SecretKey` 及需要的 AI 服务配置。Web API 启动会初始化数据库、填充演示数据并刷新工作台，请使用开发库。在父仓库根目录执行 `dotnet run --project src/AiNativeERP.WebApi --launch-profile http`，Swagger 位于 `http://localhost:5195/swagger`。 [启动与配置索引](../repowiki.md#启动与验证)

### 2. 安装并启动

在 `my-ai-erp/` 打开 PowerShell，运行下面的命令。

```powershell
Set-Location frontend
pnpm install --frozen-lockfile --ignore-scripts
pnpm run setup
$env:PORT = '3000'
pnpm dev
```

打开 [http://localhost:3000](http://localhost:3000)。未登录会进入 `/login`，有会话会进入 `/dashboard`。登录需要上游 API 的开发账号。

使用本机 .NET 的 `5195` 端口时，在运行 `pnpm dev` 的终端先执行 `$env:API_PROXY_TARGET = 'http://localhost:5195'`。改上游地址后重启前端开发服务器。页面能打开但登录或数据请求失败时，先检查前端代理指向的 API 是否可达。 [前端开发说明](frontend/README.md)

## 启动 Java

安装 JDK 21 和 Maven，在 `my-ai-erp/` 运行下面的命令。

```powershell
mvn -f backend/pom.xml spring-boot:run
```

默认监听 `8080`，可用 `curl.exe -i http://localhost:8080/` 做启动检查，预期返回 `403`。此模式无需数据库。如果父仓库的 Compose 旧前端已占用 `8080`，可在启动 Java 前设置 `$env:SERVER_PORT = '8081'`，并用该端口检查。 [Java 后端说明](backend/README.md)

要试用销售接口，准备共享 PostgreSQL 的 schema `erp` 和只读账号，按后端说明设置 `ERP_POSTGRES_*`、`ERP_SALES_PILOT_*`。启动时同时启用两个 profile。

```powershell
mvn -f backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=postgres,sales-pilot"
```

| 试点接口 | 用途 |
| --- | --- |
| `GET /api/SalesDashboard/latest` | 读取最新销售快照。 |
| `GET /api/SalesOrder` | 读取当前租户的销售订单列表。 |
| `GET /api/SalesOrder/{id}/fulfillment` | 读取当前租户的订单履约详情。 |

API 请求需要获准的 Bearer 令牌，允许名单按 `用户名@TenantId` 精确匹配，订单接口要求租户标识为 GUID。上面三行是已签的销售试点。开发代理另外把主数据和九条页面列表的精确 GET，以及 `POST /api/auth/login`、`GET /api/auth/me`，转到 Java。登录签发的租户是销售订单里的 UUID，允许名单必须用同一个值。正式入口和隔离网关没改，写入仍走 .NET。 [身份与配置](backend/README.md#sales-pilot-profile) · [前端试点开关与分流](docs/delivery/java-react-refactor/p2-verification/frontend-integration.md)

## 已验证的功能

| 范围 | 验收记录 |
| --- | --- |
| 新前端功能与架构 | Umi 独立验收通过。合成 API 覆盖登录守卫、退出、业务页面、流式聊天的中止和会话切换、审批防重复及回执。该轮有 210 项单测和 11 项产物浏览器场景通过。 [前端验收](../docs/delivery/umi4-frontend/qa-report.md) |
| 经营台账视觉改版 | 类型检查和生产构建通过，合成浏览器回归已核对。后续整套测试仍有 5 项采购用例超时，验收记录保持开放。 [视觉改版验收](../docs/delivery/umi4-frontend/visual-alignment.md) |
| Java 销售只读试点 | G1 销售快照 149 组、G2 订单列表及履约 15 组成对请求通过。隔离 SQL Server 记录了零写入，G1 验证了读路由回切。 [G1 记录](docs/delivery/java-react-refactor/p1-verification/qa-report.md) · [G2 记录](docs/delivery/java-react-refactor/p2-verification/p2-qa-report.md) |
| React 与 Java 销售联调 | 使用隔离环境的真实服务和合成数据，验证了工作台销售额、订单、履约、权限拒绝、空态和大额金额精度。产品目录可见性断言仍失败，订单行产品名仍为空。 [联调记录](docs/delivery/java-react-refactor/p2-verification/react-java-integration.md) |

完整 ERP 和 AI 链路的真实环境联调、模型与知识检索、生产权限和网关仍待验收。客户、产品、供应商、仓库、部门的接口当前仍由 .NET 提供。ERP 表已经复制到共享 PostgreSQL 的 schema `erp`，Java 读取还没有切过去。 [交接记录](.agents/handoff.md) · [重构计划](docs/delivery/java-react-refactor/refactor-plan.md)

## 常用开发命令

| 工作目录 | 命令 |
| --- | --- |
| `frontend/` | `pnpm run tsc` 检查类型，`pnpm test` 执行单测，`pnpm build` 生成 `dist/`。静态宿主需要支持页面路径回退到 `index.html`，并转发同源 API 和流式响应。 |
| `my-ai-erp/` | `mvn -f backend/pom.xml verify` 构建并运行 Java 测试。 |

接手开发可从 [架构索引](.agents/repowiki.md) 定位路由、页面、服务和试点代码，按 [项目指引](AGENTS.md) 了解修改约定。
