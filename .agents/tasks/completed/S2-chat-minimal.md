# S2 聊天最小闭环（非流式）

- 状态：completed
- 前置：S0、S1
- 归属：后端子代理实现，主代理复核
- 决策依据：2026-11-30 拆解轮 Q1 / Q5 / Q6 / Q9 / Q10；实现轮补充：Spring AI OpenAI 兼容客户端、5 个只读处理器全部实现、会话/历史按 JWT 用户+租户收紧隔离

## 目标

打通「输入 → function calling → 只读工具 → 回答 → 持久化」，覆盖非流式聊天与会话管理。

## 范围

- `POST /api/chat/send`
- `GET/DELETE /api/chat/history/{conversationId}`
- `GET/POST /api/chat/conversations`、`GET/PUT/DELETE /api/chat/conversations/{conversationId}`
- 身份以 JWT `Name` 与 `TenantId` 为准；认证请求忽略 body/query 身份；未认证仅在 `erp.chat.allow-anonymous-dev=true` 时回退 `demo-user`/`demo-tenant`。
- 编排：把 5 个工具 schema 作为 `tools` 交给模型，执行只读工具后回填并生成回答。
- 持久化：`erp.ConversationSessions`、`erp.ConversationMessages`；标题截断 50；首条用户消息补会话。
- 前端代理：chat JSON 路径转到 Java。

## 实现

- `controller/chat/ChatController.java`、`ChatPaths.java`：send、history、conversations 六类路由；错误体沿用 .NET 的 `{success,message}`。
- `service/chat/ChatService.java`：历史 → `ChatAssistant` → 持久化；失败返回 `success=false` 且不写历史。
- `service/chat/SpringAiChatAssistant.java`：Spring AI 1.1.5 OpenAI 兼容客户端；关闭内部工具执行，手动循环最多 4 轮、单工具最多 2 次；工具经 `ToolExecutionRuntime` 执行后回填。
- `service/chat/ChatToolCatalog.java`：5 个工具的 OpenAI function schema。
- `service/chat/ChatIdentityResolver.java`、`ResolvedChatIdentity.java`：JWT 身份、允许名单、匿名开发回退。
- `service/chat/ConversationHistoryStore.java`、`DatabaseConversationHistoryStore.java`：会话与历史读写，标题截断 50 + `…`，首条用户消息补会话，`sidebar-` 前缀来源为 sidebar。
- `service/tool/handler/*`：`query_data`、`query_customer`、`query_sales_order`、`query_inventory`、`query_purchase_order` 五个只读处理器。
- `mapper/chat/ConversationSessionMapper.java`、`ConversationMessageMapper.java`、`ToolQueryMapper.java`。
- `model/chat/entity`、`model/chat/vo`。
- `security/ChatSecurityConfiguration.java`：覆盖 health、send、history、conversations；`@MapperScan("com.ainativeerp.mapper.chat")`；`erp.chat.allow-anonymous-dev` 控制是否放开匿名。
- `config/ChatSettings.java`：`erp.chat.allow-anonymous-dev`，默认 false。
- `backend/pom.xml`：引入 `spring-ai-bom:1.1.5` 与 `spring-ai-openai`。
- `frontend/config/config.ts`：`isJavaChat` 只覆盖 send 和 health。历史和会话留在 .NET，直到 S3 的 stream 与 Java 共用同一库。

## 本轮复核：已关闭（completed，2026-12-02）

1. **匿名开发身份收敛**：`ChatIdentityResolver.resolve` 彻底移除未使用的外部 `requestedUserId`/`requestedTenantId` 参数，匿名模式固定落回 `demo-user` / `demo-tenant`（无角色、无权限）；`ChatAnonymousEndpointTest` 新增用例确认匿名会话列表与删除无法越权读写外部用户会话。
2. **非流式原子落库**：`ConversationHistoryStore` 新增 `addExchange`，`DatabaseConversationHistoryStore.addExchange` 在单一 `@Transactional` 事务内完成会话创建/更新与 `user`、`assistant` 两条消息写入，`ChatService.send` 改调 `addExchange`，避免失败时部分落库；`ChatServiceTest` 补齐原子写入与失败回归断言。
3. **通用查询分支权限**：`QueryDataToolHandler` 按分支校验细粒度数据权限（见 S5）。
4. **验证**：`mvn -B -f backend/pom.xml "-Dtest=Chat*Test,SpringAiChatAssistantTest,ConversationHistory*Test,Tool*Test,Agent*Test,Approval*Test,SalesDraft*Test,DashboardAnalysis*Test,ErpApplicationStartupTest" "-DargLine=-Djdk.attach.allowAttachSelf=true" test` 共 135 项运行、0 失败、0 错误（1 项既有跳过），BUILD SUCCESS。未在本轮连接真实 PostgreSQL 或外部模型重跑。

## 验收

1. send 返回 `success/conversationId/message`。已覆盖：`ChatEndpointTest`、`ChatServiceTest`。
2. 同一 conversationId 能读历史；服务重启后历史仍在。历史读写走 `erp."ConversationMessages"`，SQL 结构由 `ConversationHistorySqlTest` 核对；未连真实 PostgreSQL 验证重启。
3. conversations CRUD 形状与 .NET 一致；空 userId/tenantId 400；不存在 404。已覆盖：`ChatEndpointTest`、`ChatAnonymousEndpointTest`。
4. 两个租户令牌数据隔离。已覆盖：`ChatEndpointTest.conversationsAreIsolatedBetweenTenants`；所有会话/历史 SQL 都带 `UserId` + `TenantId`。
5. 一次「查库存」走通工具调用并返回结果。已覆盖：`SpringAiChatAssistantTest`（假模型发起 `query_inventory`，真实 `ToolExecutionRuntime` + 只读处理器接口被执行并回填）；真实处理器 SQL 由 `ToolQuerySqlTest` 核对，未连库跑数据。
6. 无 token 401。已覆盖：`ChatEndpointTest.missingTokenIsRejected`。
7. `mvn -f backend/pom.xml -Dtest=ChatServiceTest,ChatEndpointTest,ConversationHistorySqlTest,SpringAiChatAssistantTest,ChatAnonymousEndpointTest,ErpApplicationStartupTest -DargLine="-Djdk.attach.allowAttachSelf=true" test` 通过（24 项 + 启动 4 项）；`pnpm run tsc` 通过。

## 与 .NET 的差异 / 未验证

- 租户隔离收紧：.NET 只在列表按 `userId+tenantId` 过滤，按 conversationId 读取历史和会话不校验归属；Java 所有会话与历史读写都带 `UserId` + `TenantId`，跨租户按不存在或空历史处理。需负责人确认是否保留。
- `send` 收到空字符串 conversationId 时生成新 UUID；.NET 只在 null 时生成。
- 模型缺失密钥时返回 HTTP 200 + `success=false` + 可读 `errorMessage`（对齐 ChatResponse 形状），不返回 503。
- Spring AI 端点归一：完整 `CHAT_ENDPOINT`（含 `/chat/completions` 与 Azure 查询串）拆成 baseUrl + completionsPath；只给基址时补 `/chat/completions`。只做了结构测试，未用真实 DeepSeek/Azure 密钥调用。
- `backend:package` 的 repackage 在本机被文件锁阻塞（`Unable to rename ...jar`），未确认是否为外部进程占用；`compile`、定向 `test` 均通过。
- 未连真实 PostgreSQL、未在浏览器经 `pnpm dev` 做 send/history 对照；开发代理需重启 `pnpm dev` 才生效。

## 不在范围

SSE、知识库、写工具、多 Agent、analyze-dashboard。
