# task-12 第 2 次独立复验摘要

## 结论：hand_back

一次五负载并发复验中，ERP 浏览器 21/21、原浏览器 17/17、销售浏览器 11/11、真实 Vite 构建均 exit 0；**Vitest exit 1，90/91**，未满足五项全 0 的验收条件。失败为 `src/pages/hr/hrApi.test.jsx:19:3`，`人力 page > loads and displays the existing domain mappings`，`Error: Test timed out in 5000ms.` 本轮未再重跑，也未修改测试或业务源码；不推断已证明根因。

**hand_back_reason：** `my-ai-erp/frontend/src/pages/hr/hrApi.test.jsx` 在与四项验收负载并发时超出默认 5000ms，需原开发在获准边界内处理并再次交由独立测试。

## 静态检查

- `finance/financeApi.test.jsx:19-29`、`production/productionApi.test.jsx:19-27`、`__tests__/PurchasePage.test.jsx:53-58` 对指定三项分别设置 `15000` 毫秒；目标 `vite.config.js` 的 `test` 配置没有 `testTimeout`，且 `config/`、`src/test/` 未发现全局超时设置。
- 采购缺 ID 用例 `PurchasePage.test.jsx:176-189` 保留合成 `{success:true,data:{}}`、精确 `message.warning('订单已创建，但未提交审批')`、无误报成功/错误、所有 POST 路径仅 `/api/PurchaseOrder`（即一次创建、零提交）及重读断言。
- 本轮浏览器 ERP job 仍实际渲染旧版误报与新版准确警告，两个缺 ID 场景均通过；未调用真实后端。

## 同等五负载及结果

五个独立后台 bash job 在约 230ms 内启动，stdout/stderr 自启动重定向至各自临时完整日志，逐项收集真实退出码。与前次不同之处仅为 ERP、销售浏览器脚本复制到本人临时目录，修改 ROOT 和截图输出位置，避免覆盖历史截图；测试条件、fixtures、视口、主题和 API 拦截未改变。全部在 Windows、Node 24.22.2、Vite 5.4.21、Vitest 4.1.9、Python 3.13.14、Playwright 1.64.1、Chromium 156.0.8078.4 下运行。

| 工作负载 | 实际入口/工作目录 | 结果 |
| --- | --- | --- |
| ERP | `PYTHONUTF8=1 python <临时副本>/erp_parity.py` / 仓库根 | exit 0，21/21 |
| 工作台 | `PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py` / 仓库根 | exit 0，17/17 |
| 销售 | `PYTHONUTF8=1 python <临时副本>/sales_parity.py` / 仓库根 | exit 0，11/11 |
| 单测 | `PYTHONUTF8=1 npm test` / `my-ai-erp/frontend` | exit 1，90/91；HR 5000ms 超时 |
| 默认构建 | `node node_modules/vite/bin/vite.js build --outDir <临时绝对目录> --emptyOutDir` / 目标前端 | 子进程和 wrapper 均 exit 0，临时输出已删除 |

完整日志曾位于 `C:\Users\LK\AppData\Local\Temp\dsh-win-bash-68580-74bdf808\qa-task12-retest-ze0wf6vq`（unit/erp/dashboard/sales/build 五个 log），后续复查时宿主临时目录已不存在；本摘要保存关键退出码和失败原文，**不称其为完整原始日志**。历史第一次并发 90/91 具体正文不可恢复，第二次 87/91 的明确错误见 [上一轮报告](qa-report.md)。

## 截图与资源

- 历史 7 组页面与采购缺 ID Before/After 仍见 [上一轮报告](qa-report.md#截图证据)，均未覆盖。ERP 本轮 16 张临时复捕图中 15 张与历史字节相同、1 张不同；临时目录随后消失，未能进一步定位该图，不将所有复捕图声明为逐字节一致。销售 2/2 与历史一致；本轮浏览器断言的页面 body 和缺 ID 提示均通过。
- ERP 端口 62494/57211、工作台 49911/49912、销售 51892/54866 的服务线程均报告退出，junction/临时构建移除；事后这些端口无 LISTEN、未发现本轮 wrapper 测试进程。未触达真实 API、模型、数据库或生产部署。
