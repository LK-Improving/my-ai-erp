# 前端配置分层独立验收报告

## 结论

**task-7：ready（第 1/3 次）**。默认配置下 Vitest **63/63 通过**；实际 `vite.config.js` 生产构建成功；开发代理解析与旧值一致；Nginx 文件字节一致且容器内 `nginx -t` 成功；本地隔离浏览器 **17/17 通过**（原 15 场景保留，新增旧/新各一项未知路由及受保护路由检查）。未发现新增阻断性业务缺陷。

**范围限定：**所有浏览器 API 均为本地拦截模拟；Vite 和 Nginx 检查不构成真实后端代理联调。真实 JWT/角色权限、真实 API、模型、数据库及生产部署均未验证。库存阈值缺失的既有边界仍按 [上轮验收报告](../frontend-architecture/qa-report.md) 记录，真实库存预警未验证。

## 实测环境与版本

- Windows；仓库 HEAD `a6bc7aae3a2f4cb9ee17f395c9f640404471015b`。目标为未跟踪工作树，故以下受测文件哈希比 HEAD 更具识别性。
- Node 24.22.2，Vite 5.4.21，Vitest 4.1.9；Python 3.13.14，Python Playwright 1.64.1，Chromium 156.0.8078.4，headless、zh-CN、light、1440×1000。
- 本地已有 `nginx:1.27-alpine` 镜像 ID `sha256:65645c7bb6a0661892a8b03b89d0743208a18dd2f3f17a54ef4b76fb8e2f2a10`；Docker Client / Server 29.6.2。

## 实际命令与结果

以下为 Windows bash 实际命令；命令均未启动真实后端。输出经 `tail`/`grep` 限制，设置 `pipefail` 后的退出码保留被测程序结果。

### 1. 单测（工作目录 `my-ai-erp/frontend`）

```bash
set -o pipefail; PYTHONUTF8=1 npm test 2>&1 | grep -E 'Test Files|Tests |FAIL |Error:|TypeError:|failed|passed' | tail -60
```

exit 0：**7 test files passed、63 tests passed**。

### 2. 真实 Vite 配置生产构建（工作目录 `my-ai-erp/frontend`）

```bash
node --input-type=module -e 'import {mkdtempSync,rmSync} from "node:fs"; import {tmpdir} from "node:os"; import {join} from "node:path"; import {spawnSync} from "node:child_process"; const dir=mkdtempSync(join(tmpdir(),"qa-real-vite-build-")); try { const r=spawnSync(process.execPath,["node_modules/vite/bin/vite.js","build","--outDir",dir.replaceAll("\\\\","/"),"--emptyOutDir"],{stdio:"inherit"}); console.log("REAL_VITE_BUILD_EXIT",r.status,"OUTPUT",dir);process.exitCode=r.status??1; } finally {rmSync(dir,{recursive:true,force:true});console.log("CLEANUP_BUILD",dir)}' 2>&1 | tail -35
```

实际 `vite build` 未传 `--config`，使用目标真实默认 `vite.config.js`；构建 3311 模块，输出临时目录，`REAL_VITE_BUILD_EXIT 0`，临时目录已删。构建警告：压缩 JS 1,440.84 kB（gzip 448.81 kB），高于 Vite 500 kB 提示阈值；这不是构建失败或已证明的新回归，已告知 Lead，未做性能优化。该命令最外层未启用 pipefail，但程序自身打印了真实子进程 exit 0。

### 3. 实际解析开发代理（工作目录 `my-ai-erp/frontend`）

```bash
node --input-type=module -e 'import {resolveConfig} from "vite"; const c=await resolveConfig({configFile:"vite.config.js"},"serve"); const p=c.server.proxy?.["/api"]; console.log(JSON.stringify({configFile:c.configFile,port:c.server.port,api:p},null,2)); if(c.server.port!==3000||p?.target!=="http://localhost:5195"||p?.changeOrigin!==true) process.exitCode=1'
```

exit 0，实际解析的文件为目标 `vite.config.js`；结果 `port=3000`、`/api.target=http://localhost:5195`、`changeOrigin=true`。没有发起代理请求，因此不证明后端代理链路可用。

### 4. 无网络容器内 Nginx 配置语法（仓库根目录）

```bash
docker run --pull never --rm --network none --add-host webapi:127.0.0.1 --mount 'type=bind,source=D:/Study/重点项目/AI/AiNativeERP/my-ai-erp/frontend/config/proxy/nginx.conf,target=/etc/nginx/conf.d/default.conf,readonly' --entrypoint nginx nginx:1.27-alpine -t
```

exit 0：`syntax is ok`、`test is successful`。临时 hosts 仅使配置解析 `webapi`，不发起连接；使用既有镜像、不拉取，网络 none，只读挂载，容器 `--rm`。此结果只证明该镜像下配置语法和名称可解析，不代表部署或代理转发验证。

### 5. 原有浏览器回归、路由与截图复捕（仓库根目录）

```bash
set -o pipefail; PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py 2>&1 | tail -90
```

exit 0：**17 passed、0 failed**；脚本先将旧受控文件复制到临时目录，再用临时配置分别构建旧、新并由两个本地静态服务承载；这两次临时配置构建**不替代**第 2 节真实配置构建。原 15 个检查全部保留，新/旧各检查匿名与有令牌访问未知路径均跳 `/`、8 个受保护路径无令牌均跳 `/login`、匿名访问未产生 API 请求。其余行为包括 dashboard 8 指标、数据刷新/回补、AI 入口、导航、审批空态及离页取消，均只在模拟环境检查。

## 静态核查和文件映射

| 验收项 | 证据 / 结果 |
| --- | --- |
| REQ-01 / Nginx 迁移 | 旧 `frontend/nginx.conf` 和新 `my-ai-erp/frontend/config/proxy/nginx.conf` **字节一致**，两者 SHA-256 均 `4eb294992e8bc458056f53bb4f46764afa356b10dce53361ddc900c4028bd3e1`；目标旧路径不存在。 |
| REQ-01 / Dockerfile | 脚本逐字节校验：旧 `COPY nginx.conf /etc/nginx/conf.d/default.conf` 仅改为 `COPY config/proxy/nginx.conf /etc/nginx/conf.d/default.conf`，其他字节相同。没有执行镜像构建或部署。 |
| REQ-01 / 文件完整性 | 45 个旧受控文件按布局和 Nginx 新路径映射，35 项一致、10 项授权差异、缺失 0。差异为 `Dockerfile`、`package-lock.json`、`src/App.jsx`、`src/main.jsx`、`vite.config.js`、`src/pages/DashboardPage.jsx`、`src/pages/AIAssistantPage.jsx` 和三个销售/采购/库存测试文件。 |
| REQ-01 / 装配 | `config/react/AppProviders.jsx` 保留 StrictMode 和中文 Ant Design ConfigProvider；`config/router/routes.jsx` 保留旧 8 保护路由、公开页面及通配跳转；`ProtectedRoute.jsx` 保留 localStorage token 判断。旧/新路由分别经浏览器模拟检查。 |
| REQ-05 / 工作台回归 | 保留前轮 15 场景并通过；最新脚本 SHA-256 `20f5172f2c77fc80e8b6a3bb789e576852f1d161076073b94d28fded046ed912`。 |

受测目标配置 SHA-256：

- `src/App.jsx`：`881cc6d74023f7ff487a63fd783097e7584ce6b5ab87b19c7baa52e1349cf104`
- `src/main.jsx`：`dd094547813d704892dcf7e0f8be746c91be20d9314a971d56bae641853b7bf9`
- `vite.config.js`：`60ee0beef0fce8c60e8fe65fa590cfbd5b61c6e4070008b4931c12d813a69846`
- `config/proxy/vite.js`：`b311195f69f4816064a08a51b08a98f17f4d54bfdc4b01b2df42cc6741c9dc28`
- `config/router/routes.jsx`：`6524580a8b1dcb9b035d936242d4a701667533e1a2356d87cefc955d4abd180c`
- `config/router/ProtectedRoute.jsx`：`16bc53a5a263d9d8dc5ee089758ac9482af1be4530300f1009c5a4c963970b9b`
- `config/react/AppProviders.jsx`：`ad207358c32279342b534febcaa17af6585208eb9d400bcaeb84bab86db6504e`
- `Dockerfile`：`2b88500464ac4fdb07e5b7ebd1351f1dde1f68b7848eb5fb09a57cc03a3300d5`

## 本轮复捕的视觉证据

- 同版 Chromium、同模拟数据、同主题与视口：工作台本轮内存复捕 Before/After，分别与 [历史 Before](../frontend-first/screens/dashboard-before.png) / [历史 After](../frontend-first/screens/dashboard-after.png) 比对，四者 SHA-256 均 `72bcf09a33c4d2a8fd49afdfac92f92c96de5999464010bcbb30cb7201b51355`。
- AI 助手本轮内存复捕 Before/After，分别与 [历史 Before](../frontend-architecture/screens/assistant-before.png) / [历史 After](../frontend-architecture/screens/assistant-after.png) 比对，四者 SHA-256 均 `fdfa4a292c9f1aaa267119f78a08130862ac2fc3c42215ae1d717f19469df65f`。未覆盖历史截图或报告；只覆盖该场景和视口。

## 隔离、清理与剩余风险

- Playwright 在任何导航前注册全路由拦截、拒绝非本次本地静态来源；API 由模拟响应满足，测试 POST 未发送至后端。静态服务绑定 `127.0.0.1`、无代理、拒绝 API 和 POST；旧版仅复制受控文件并引用目标已安装依赖。
- 本轮浏览器静态端口 64267/64269，输出两服务线程均已退出、临时 junction 移除；浏览器关闭，事后端口无 LISTEN、临时构建及副本目录为空。Nginx 临时容器自动删除；未停止他人资源。
- 未运行真实业务写、真实认证和越权、真实模型/SSE、数据库读写、生产 Nginx 流量、Docker 镜像构建/发布、跨浏览器或移动设备。实际后端端口和 `webapi` 均未连接。
