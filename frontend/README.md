# My AI ERP 前端

Umi 4.7 管理应用入口和 History 路由，使用 Umi 内置 Vite 构建；React 18、Ant Design 5、TypeScript。根目录 `frontend/` 是只读行为参考，.NET API、Bearer 和 SSE 契约不变。

## 本地启动

在本目录执行（已验证 Node 24.22.2、pnpm 12.4.1）：

```bash
pnpm install --frozen-lockfile --ignore-scripts
pnpm run setup
PORT=3000 pnpm dev
```

PowerShell 启动命令：`$env:PORT = '3000'; pnpm dev`。访问 `/`：未登录进入 `/login`，已有会话进入 `/dashboard`。

开发服务器把已迁移的业务、登录、聊天、看板分析、审批、预警及 Agent 接口转发到 Java（默认 `http://127.0.0.1:8080`，`JAVA_PROXY_TARGET` 可改）。本地完整业务配置使用 Java `postgres,sales-pilot,master-data-pilot` profiles。看板分析和聊天仍需要可用的 `CHAT_ENDPOINT`；使用外部模型时，看板摘要（可能含订单号、客户名或产品名）会发给该服务。

未匹配的旧 `/api` 路径保留 .NET 兼容回退（默认 `http://127.0.0.1:5000`，`API_PROXY_TARGET` 可改）。代理配置变更后重启 `pnpm dev`；这不改变生产流量。

安装不运行依赖生命周期脚本，由 `pnpm run setup` 显式生成 Umi 类型与路由；不要提交生成文件。生产部署只使用 `dist/`，宿主负责 History 回退与 API/SSE 转发；本仓库不新增生产代理配置。

## 维护入口

| 职责 | 入口 |
| --- | --- |
| 框架、构建、开发代理 | [config/config.ts](config/config.ts) |
| URL、菜单及保护规则的唯一来源 | [config/routes.ts](config/routes.ts) |
| 运行时、访问判定和本地会话 | [src/app.tsx](src/app.tsx)、[src/access.ts](src/access.ts)、[src/session/](src/session/) |
| 唯一后台布局及导航派生 | [src/layout/index.tsx](src/layout/index.tsx)、[src/layout/routeMeta.ts](src/layout/routeMeta.ts) |
| 页面、共享组件、JSON/SSE | [src/pages/](src/pages/)、[src/components/](src/components/)、[src/services/](src/services/) |

## 验证与边界

`pnpm run tsc`、`pnpm test`、`pnpm build`。骨架验收包括干净冻结安装、Vite 生产构建、同视口截图、匿名守卫、登录跳转、退出和深链刷新。浏览器使用合成夹具，不代表真实 .NET、模型、权限或生产托管验证。ERP 页面和 AI 入口均由新前端承载。AI 全页、侧栏、命令面板和工具审批的维护入口见[仓库索引](../../repowiki.md#按任务定位代码)。
