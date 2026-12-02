# S0 模型配置对齐与冒烟

- 状态：completed
- 前置：无
- 归属：Claude Code（2026-11-30 实现并复核通过）
- 决策依据：2026-11-30 拆解轮 Q1 / Q7 / Q8 / Q11

## 目标

证明 Java 读到的模型配置与父仓库 .NET 等价，且不改 .NET 代码与 appsettings。

## 范围

- 在 `backend/src/main/resources/application.yml` 增加 `chat`、`embedding`、`ollama`、`qdrant` 配置段，默认值与 .NET `appsettings.json` 一致。
- 环境变量沿用现有名字：
  - `CHAT_PROVIDER`、`CHAT_ENDPOINT`、`CHAT_MODEL`、`DEEPSEEK_API_KEY`
  - `EMBEDDING_PROVIDER`、`EMBEDDING_ENDPOINT`、`EMBEDDING_API_KEY`、`EMBEDDING_MODEL`、`EMBEDDING_BATCH_SIZE`、`EMBEDDING_DIMENSIONS`
  - `OLLAMA_*`、`QDRANT_*` 按需可选
- 配置绑定与启动校验：非法 provider 启动失败；缺 key 不崩，健康检查返回 503 和可读原因。
- `GET /api/chat/health`：需 JWT；返回 provider、model、endpoint、configOk；不返回密钥。
- 不接聊天业务、不实际调用模型、不连 Qdrant。

## 实现路径

- 配置：`backend/src/main/resources/application.yml`
- 绑定：`backend/src/main/java/com/ainativeerp/config/AiProperties.java`（或 `model/ai`）
- 控制器：`backend/src/main/java/com/ainativeerp/controller/chat/ChatHealthController.java`
- 安全：复用 `security/` 的 Bearer 校验，新增该路径的鉴权规则
- 测试：`AiPropertiesTest`、`ChatHealthEndpointTest`

## 验收

1. 同一组环境变量下，Java 解析的 provider/model/endpoint/timeout/temperature/maxTokens 与 .NET 一致。
2. 缺 `DEEPSEEK_API_KEY` 时启动成功，health 返回 503 且消息可读。
3. 未知 provider 启动失败，错误信息指出 provider 值。
4. 无 token 访问 health 返回 401；有效 token 返回 200。
5. 日志与响应不含任何密钥。
6. `mvn -f backend/pom.xml -Dtest=AiPropertiesTest,ChatHealthEndpointTest test` 通过。

## 不在范围

模型调用、聊天、Embedding 实调、Qdrant、前端代理。

## 实现与验证（2026-11-30）

- 配置：`backend/src/main/resources/application.yml` 新增 `erp.ai.chat|embedding|ollama|qdrant`，沿用 `CHAT_*`、`DEEPSEEK_API_KEY`、`EMBEDDING_*`、`OLLAMA_*`、`QDRANT_*` 环境变量。Chat/Ollama/Qdrant 默认值取 .NET `appsettings.json`；Embedding 在 appsettings 里没有独立节，默认取 .NET 代码与 Compose 编译期缺省（Ollama，dimensions 768，batchSize 32）。
- 绑定与校验：`config/AiProperties`（`@ConfigurationProperties("erp.ai")`，`InitializingBean`）在所有 profile 下绑定；空白 provider 回退 .NET 缺省，未知 provider 启动失败并回报原始值；缺 key 不阻断启动。`config/AiConfiguration` 注册属性。
- 健康检查：`controller/chat/ChatHealthController` + `security/ChatSecurityConfiguration`（`postgres & sales-pilot`，复用 `salesPilotJwtDecoder` 与允许名单）。`GET /api/chat/health` 需 JWT；允许名单外 403；缺密钥 503 且 `configOk=false`，原因含 `DEEPSEEK_API_KEY`；Ollama 不需要密钥；成功体只含 provider/model/endpoint/configOk，不含任何密钥。
- 测试：`AiPropertiesTest`（7）覆盖默认值、覆盖绑定、空白 provider 回退、未知 chat/embedding provider 启动失败、空 model/endpoint 回退（对齐 .NET `ResolveModel`/`ResolveBaseUri`），以及直接以 .NET 同名环境变量（`CHAT_PROVIDER`/`CHAT_MODEL`/`DEEPSEEK_API_KEY`/`EMBEDDING_*`）经 `application.yml` 占位符解析的端到端映射；`ChatHealthEndpointTest`（5）覆盖 401、403、缺 key 503、有效 token 200、Ollama 免 key。
- 结果：`mvn -f backend/pom.xml -Dtest=AiPropertiesTest,ChatHealthEndpointTest test` 为 `Tests run: 12, Failures: 0, Errors: 0`，BUILD SUCCESS。回归 `mvn -f backend/pom.xml -Dtest=ErpApplicationStartupTest test` 为 4 个测试通过。
- 复核后修复：F1 补环境变量名经 `application.yml` 的端到端绑定测试；F2 对空 `CHAT_MODEL`/`CHAT_ENDPOINT` 做 .NET 同款回退（空 model 回 `deepseek-chat`，空 endpoint 按 provider 落地基址）。
- 复核结论：F1、F2 已修复并复测通过；F3（`EMBEDDING_PROVIDER` 非法值时 Java 启动失败，.NET 回退 Ollama）不在 S0 验收范围，保留严格校验，记为已知差异。
- 环境备注：本机 JDK 21.0.12 的 Mockito 内联 mock maker 需要 `-Djdk.attach.allowAttachSelf=true` 才能加载（Spring Boot `ResetMocksTestExecutionListener` 会触发 Mockito 初始化），否则所有 `@SpringBootTest` 都会因 self-attach 失败。该参数只影响本机测试运行，不是代码依赖。
- 未验证：没有连真实 .NET 或模型服务做逐字段运行时对照，只按配置默认值与 .NET `appsettings.json`/代码一致；没有实际调用模型、Embedding 或 Qdrant。
