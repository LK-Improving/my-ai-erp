# My AI ERP

My AI ERP 是基于旧的 .NET 老架构项目重构而来的独立前后端项目。前端采用 Umi 4 + React 18 + Ant Design 5，后端采用 Java 21 + Spring Boot 3.5 + MyBatis-Plus + PostgreSQL（schema `erp`，由 Flyway 维护），覆盖仪表盘、销售、库存、采购、生产、人力、财务、审计以及 AI 助手、看板分析、工具审批、AI 预警、Agent 事件/追踪与知识库等功能。

| 目录 | 用途 |
| --- | --- |
| [frontend/](frontend/) | Umi 4.7（内置 Vite）、React 18、TypeScript 和 Ant Design 5 前端工程。 |
| [backend/](backend/) | Java 21、Spring Boot 3.5、MyBatis-Plus 后端工程，使用 PostgreSQL schema `erp`。 |
| [docs/delivery/java-react-refactor/](docs/delivery/java-react-refactor/) | 重构计划、接口契约与验收记录。 |

## 环境要求

- **前端**：Node.js `^20.19.0 || >=22.12.0`（已验证 `24.22.2`）、pnpm `12.4.1`
- **后端**：JDK 21、Maven 3.9+
- **数据库**：PostgreSQL（启用 `postgres` profile 时会通过 Flyway 自动创建并迁移 schema `erp`）
- **可选依赖**：
  - AI 聊天与看板分析：DeepSeek 或 OpenAI 兼容模型接口（`CHAT_*` / `DEEPSEEK_API_KEY`）
  - 知识库检索与导入：Qdrant 与 Embedding 服务（`ERP_KNOWLEDGE_COLLECTION` / `QDRANT_*` / `EMBEDDING_*`）

## 启动前后端项目

以下所有命令默认在项目根目录执行。建议打开两个终端，先启动后端，再启动前端。

### 一、启动 Java 后端

#### 1. 准备 `.env` 配置文件（首次启动）

后端通过 `spring.config.import` 自动读取项目根目录的 `.env` 文件（已被 [.gitignore](.gitignore) 忽略，不会提交到仓库）。首次拉取代码后，复制模板并填写本地配置：

```powershell
# PowerShell
Copy-Item .env.example .env
```

```bash
# Bash / macOS / Linux
cp .env.example .env
```

打开 `.env` 修改以下必填项（注意：值不要加引号）：
- `ERP_POSTGRES_URL`、`ERP_POSTGRES_USERNAME`、`ERP_POSTGRES_PASSWORD`：本地 PostgreSQL 连接信息
- `ERP_SALES_PILOT_JWT_SECRET`：HS256 密钥（至少 32 个 UTF-8 字节）
- `ERP_SALES_PILOT_ALLOWED_IDENTITIES`：允许登录访问的账号白名单，按 `用户名@TenantId` 精确匹配（多个用英文逗号分隔，需与 `erp."LoginAccounts"` 中的 `TenantId` UUID 一致）
- 可选：`DEEPSEEK_API_KEY`（AI 聊天/看板分析）、`ERP_KNOWLEDGE_COLLECTION` / `QDRANT_ENDPOINT` / `EMBEDDING_*`（知识库检索）、`SERVER_PORT`（默认 `8080`）

#### 2. 启动后端服务（推荐，配合前端联调）

启用 `postgres,sales-pilot,master-data-pilot` 三个 profile 可开启登录、ERP 核心业务读写、看板、审批、AI 聊天与 Agent 等全部接口：

```powershell
# PowerShell
mvn -f backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=postgres,sales-pilot,master-data-pilot"
```

```bash
# Bash / macOS / Linux
mvn -f backend/pom.xml spring-boot:run -Dspring-boot.run.profiles=postgres,sales-pilot,master-data-pilot
```

> **提示**
> - 默认监听 `8080`。如果端口被占用，可在 `.env` 中修改 `SERVER_PORT=8081`，并在启动前端时同步设置 `JAVA_PROXY_TARGET`。
> - 终端中设置的同名系统环境变量优先级高于 `.env`，可随时临时覆盖。更多后端配置细节见 [Java 后端说明](backend/README.md)。

#### 3. 无数据库骨架模式（仅验证应用启动）

如果暂未准备 PostgreSQL，可直接运行默认模式（不连库、不注册业务接口）：

```powershell
mvn -f backend/pom.xml spring-boot:run
```

启动后可用 `curl.exe -i http://localhost:8080/` 检查，预期返回 `403`。

### 二、启动前端（Umi + React）

在项目根目录打开新终端，安装依赖、生成 Umi 类型与路由并启动开发服务器：

**PowerShell：**

```powershell
Set-Location frontend
pnpm install --frozen-lockfile --ignore-scripts
pnpm run setup
$env:PORT = '3000'
pnpm dev
```

**Bash / macOS / Linux：**

```bash
cd frontend
pnpm install --frozen-lockfile --ignore-scripts
pnpm run setup
PORT=3000 pnpm dev
```

启动完成后打开 [http://localhost:3000](http://localhost:3000)：未登录会自动进入 `/login`，已有会话会进入 `/dashboard`。

#### 开发代理配置

前端开发服务器默认将 `/api` 请求转发至本地 Java 后端 `http://127.0.0.1:8080`（详见 [frontend/config/config.ts](frontend/config/config.ts) 和 [前端开发说明](frontend/README.md)）：

- 如果 Java 后端改用了 `8081` 端口，在运行 `pnpm dev` 前先执行：
  - PowerShell：`$env:JAVA_PROXY_TARGET = 'http://127.0.0.1:8081'`
  - Bash：`export JAVA_PROXY_TARGET='http://127.0.0.1:8081'`
- 修改代理环境变量后需重启前端开发服务器。

## 常用开发命令

| 工作目录 | 命令 |
| --- | --- |
| `frontend/` | `pnpm run tsc` 检查类型，`pnpm test` 执行单测，`pnpm build` 生成 `dist/`。静态宿主需要支持页面路径回退到 `index.html`，并转发同源 API 和流式响应。 |
| 项目根目录 | `mvn -f backend/pom.xml verify` 构建并运行 Java 测试。 |

接手开发可从 [架构索引](.agents/repowiki.md) 定位路由、页面、服务和后端模块，按 [项目指引](AGENTS.md) 了解修改约定，详细重构路线见 [重构计划](docs/delivery/java-react-refactor/refactor-plan.md)。
