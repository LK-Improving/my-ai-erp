# S3 聊天 SSE

- 状态：completed
- 前置：S2
- 归属：已实现，待复核
- 决策依据：2026-11-30 拆解轮 Q3 / Q5。实施时确认三件事：`stream` 与历史、会话一起转到 Java；工具轮次静默，最终回答逐 token；开流写入 user，取消或异常不写 assistant。

## 目标

在不改变现前端契约的前提下提供流式输出、异常与取消。

## 范围

- `POST /api/chat/stream`：事件顺序 `meta → content* → done`；异常发 `error`；客户端取消即停。
- 复用 S2 编排与持久化；流正常结束后写完整 assistant 消息。
- 前端代理覆盖 stream，以及 history、conversations。`/api/chat/analyze-dashboard` 仍走 .NET。
- 代理对 stream 去掉 `Content-Length`，并设置 `Cache-Control: no-cache` 与 `X-Accel-Buffering: no`。

## 实现路径

- `controller/chat/ChatStreamController.java`
- `service/chat/ChatStreamService.java`
- `ChatAssistant.streamAnswer`：`SpringAiChatAssistant` 用 `ChatModel.stream` 逐 token 推最终回答
- `frontend/config/config.ts`：`isJavaChat` 覆盖 stream、history、conversations
- 测试：`ChatStreamEndpointTest`、`SpringAiChatAssistantTest`；前端 `src/services/streaming/sse.test.ts`

## 本轮复核：已关闭（completed，2026-12-02）

1. **取消传播与有限超时**：`SpringAiChatAssistant.readRound` 改用 `Flux.subscribe` + 有界轮询队列消费，客户端取消或超过单轮有限超时（沿用 `erp.ai.chat.timeout-seconds`）时主动 `dispose()` 上游订阅，不再因 `flux.toStream()` 永久阻塞；`ChatStreamController` 将 `AsyncContext` 超时由 `0` 改为有限上限。
2. **提交点前后验证**：`SpringAiChatAssistantTest` 补齐阻塞流主动取消传播与超时 `dispose` 测试；新增 `ChatStreamServiceTest` 验证提交点前取消（不写 `assistant`、不发 `done`、trace 失败）与提交点后断连（保留已落库 `assistant` 与完成态 trace）。
3. **验证**：同 S2/S5 后端回归集 135 项运行、0 失败、0 错误（1 项既有跳过），BUILD SUCCESS。未在本轮经 `pnpm dev` 对真实模型做逐包计时。

## 验收

1. 事件顺序与字段正确，`Content-Type` 为 `text/event-stream`。`ChatStreamEndpointTest` 看到 `meta`、两段 `content`、`done`，且 `Cache-Control` 含 `no-cache`。
2. 无令牌是 401，响应不是事件流，也不写会话。允许名单外是 403，发生在任何事件之前。
3. 取消后只有 user 消息，没有 assistant。模型异常发 `error`，同样不写 assistant。开流前的历史不含刚写入的这条 user，避免把当前问题传两遍。
4. 工具轮次不推 `content`。某一轮先出现正文、随后才出现工具调用时，整轮结束确认有工具调用后丢弃这段正文，不推送、也不写入最终 assistant。`SpringAiChatAssistantTest` 在一次 `query_inventory` 之后收到 `库存`、`共有`、`10`；带前言的工具轮只收到最终的 `库存`、`10`。
5. `pnpm test -- src/services/streaming/sse.test.ts` 7 项通过，其中一项在流关闭前就回调第一段 content。`pnpm run tsc` 通过。
6. 未经 `pnpm dev` 对真实模型做逐包计时。改完要重启 `pnpm dev`。这不是正式切流。

## 验证

`mvn -f backend/pom.xml -Dtest=ChatStreamEndpointTest,SpringAiChatAssistantTest,ConversationHistorySqlTest,ChatEndpointTest -DargLine=-Djdk.attach.allowAttachSelf=true test`：20 项，BUILD SUCCESS。审查修复后重跑 `ChatStreamEndpointTest,SpringAiChatAssistantTest,ChatEndpointTest`：18 项，BUILD SUCCESS。本机 JDK 21.0.12。未连真实 PostgreSQL 或模型。

## 不在范围

`agent_progress` / `tool` / `approval` 等扩展事件。`POST /api/chat/analyze-dashboard`。

## 已知差异

- 最终回答仍按 token 分帧写出，但要等这一轮确认没有工具调用之后才开始推。工具轮次里的前言不会到达客户端。
- 客户端断开由异步监听标记。下一次读模型流、执行工具或写 assistant 之前会停。已经在跑的只读 SQL 不会被中断。
- assistant 在确认客户端仍连接、且正文已全部推出之后写入，然后发 `done`。取消或断开不写 assistant。
- `query_data` 调用 `salesOrders` 时补了状态和日期三个空参数。S2 扩大了 mapper 签名，这个调用点没跟上，模块原先无法编译。空参数表示这条泛查询不加过滤。
