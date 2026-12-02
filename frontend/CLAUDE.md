# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

@../.agents/rules/react-frontend.mdc
@../.agents/rules/api-contract.mdc

本目录是 Umi 4.7 管理端。Umi 独占 dev、build 和路由，使用内置 Vite。没有独立的 `vite.config`，也没有手写 HTML/JS 入口。旧前端在仓库的 `../frontend/`（相对 `my-ai-erp` 是 `../../frontend/`），只作行为对照。

## 命令

在本目录执行。已验证 Node.js 24.22.2、pnpm 12.4.1。

```bash
pnpm install --frozen-lockfile --ignore-scripts
pnpm run setup
PORT=3000 pnpm dev
pnpm run tsc
pnpm test
pnpm test -- src/pages/Sales/index.test.tsx
pnpm test -- src/services/sales/money.test.ts -t "金额"
pnpm build
```

PowerShell 设端口：`$env:PORT = '3000'; pnpm dev`。`POST /api/auth/login`、`GET /api/auth/me`、Java 已实现的只读 GET，以及财务、人力、生产、采购、库存的详情和写入，审计查询和统计，导入导出，履约确认，以及销售订单的创建、提交、审批和驳回，以及四块看板的按日读取和刷新，以及客户、产品和供应商的新增，以及工具审批和 AI 预警，以及聊天的发送、流式、健康检查、历史和会话，代理到 `http://127.0.0.1:8080`（`JAVA_PROXY_TARGET` 可改）。`POST /api/chat/analyze-dashboard` 同样走 Java；未匹配的旧路径保留 .NET 兼容回退（`API_PROXY_TARGET` 可改）。登录和销售只读由 `postgres` 与 `sales-pilot` 读取共享 PostgreSQL。改完重启 dev server。安装不跑依赖生命周期脚本；`pnpm run setup` 才生成 Umi 类型与路由。不要提交 `src/.umi/`、`src/.umi-production/` 或其他生成文件。

Vitest 不走 Umi 测试运行时。`vitest.config.ts` 把 `@umijs/max` 替成 `src/test/umijs-max-mock.tsx`（替身不含路由或权限数据），`@` 指向 `src/`。用例匹配 `src/**/*.test.{ts,tsx}`，环境 jsdom。

## 结构

`config/routes.ts` 是纯数据：Umi 路由、侧栏、标题、快捷入口和 `requiresAuth` 都从这里派生。不要在页面或布局里再写一套 URL 或权限字面量。`src/access.ts` 只做前端可达性。`src/app.tsx` 用 `getInitialState` 读本地会话，并用 Ant Design `ConfigProvider` 套经营台账主题（`ledger.less`）。

`src/layout/` 组装导航；菜单元数据在 `src/layout/routeMeta.ts`。业务页在 `src/pages/`（仪表盘、销售、库存、采购、生产、人力、财务、AI 全页、登录）。助手侧栏、命令面板、工具审批在 `src/features/`，不要塞进单个页面。共享组件只在真正复用时放进 `src/components/`。

领域服务按业务分目录，统一走 `src/services/request/`（JSON）和 `src/services/streaming/`（SSE）。会话读写在 `src/session/`。聊天要处理重复提交、切换会话和卸载取消。审批结果以服务端为准。

Java 试点开关在 `src/services/request/pilot.ts`：`localStorage['erp.javaPilot'] === 'on'` 只让工作台改读销售快照，默认关闭，且不使用构建期变量。开发代理不看这个开关，已实现的只读 GET 按路径转到 Java。销售金额解析在 `src/services/sales/`，试点金额是十进制字符串，禁止 `Number` / `parseFloat`。页面列表上的采购、财务金额仍是 JSON 数字。改 HTTP、Bearer、SSE 或试点行为前，以 `../docs/delivery/java-react-refactor/` 里已确认的 OpenAPI 和现有 .NET 消费者为准，不要改 URL、权限字和响应形状。
