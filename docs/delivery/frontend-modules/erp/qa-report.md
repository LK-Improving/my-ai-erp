# ERP 与门户模块独立验收报告

## 状态：ready（第 3/3 次独立复验）

**最终复验：** 同等五负载一次并发，ERP 21/21、工作台 17/17、销售 11/11、默认 Vitest 91/91 和真实默认构建均 exit 0。详细命令、日志摘要、截图差异与清理见 [第 3 次复验](retest-3.md)。前两次失败仍保留下文及 [第 2 次复验](retest-2.md)，不能推断全部根因已被证明。

**第 2/3 次独立复验仍未通过：**五项并发中浏览器 21/21、17/17、11/11 与真实构建均 exit 0，但 Vitest 90/91，`src/pages/hr/hrApi.test.jsx:19:3` 超时 5000ms。详见 [第 2 次复验摘要](retest-2.md)；该失败已在 task-17 返工后按第 3 次复验。

以下为返工前历史记录：功能与视觉模拟检查已完成，但当时**并发全量单测失败可复现，未达到稳定验收**。串行全量 Vitest **91/91 通过**；第一次并发 **90/91**，第二次在相同五类工作负载下 **87/91**，其中三个测试超时、一个等待提示失败。请原开发成员在测试边界排查并返工；本测试人员未改业务或测试 fixture。不能把串行通过当作并发稳定通过。

**hand_back_reason：** `my-ai-erp/frontend/src/pages/finance/financeApi.test.jsx`、`production/productionApi.test.jsx` 和 `__tests__/PurchasePage.test.jsx` 的并发超时/等待行为需由原开发成员在当前测试边界修复或明确稳定执行条件。

## 环境和实际命令

Windows；Node 24.22.2、Vite 5.4.21、Vitest 4.1.9、Python 3.13.14、Playwright 1.64.1、Chromium 156.0.8078.4 headless；zh-CN、light、1440×1000。旧版只复制 45 个受控文件到临时目录，使用目标已安装依赖；所有浏览器 API 和外联均导航前拦截，静态服务器只在 127.0.0.1、无 API 代理。

仓库根目录：

```bash
PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-modules/erp/erp_parity.py
PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py
PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-modules/sales/sales_parity.py
```

目标前端目录 `my-ai-erp/frontend`：

```bash
PYTHONUTF8=1 npm test
node --input-type=module -e 'import {mkdtempSync,rmSync} from "node:fs";import {tmpdir} from "node:os";import {join} from "node:path";import {spawnSync} from "node:child_process";const d=mkdtempSync(join(tmpdir(),"qa-erp-build-"));try{let r=spawnSync(process.execPath,["node_modules/vite/bin/vite.js","build","--outDir",d,"--emptyOutDir"],{stdio:"inherit"});console.log("REAL_BUILD_EXIT",r.status);process.exitCode=r.status??1}finally{rmSync(d,{recursive:true,force:true});console.log("CLEANUP",d)}'
```

- ERP 浏览器 **21/21、exit 0**；旧/新临时构建均通过。采购、库存、生产、人力、财务、登录和首页各有同场景 Before/After。
- 原全局回归 **17/17、exit 0**；销售 **11/11、exit 0**。共享脚本仅加入七个授权 ERP 页面差异，保留原有检查；45 文件映射中 27 相同、18 个授权差异、0 缺失。
- 真实默认 `vite.config.js` 生产构建 **exit 0**，输出至临时目录后删除。
- 串行 `npm test`：**12 文件、91/91、exit 0**。存在 React key spread 警告，未改测试或生产代码。

## 返工缺陷 QA-ERP-01：并发测试不稳定

- **严重度：P2（测试可靠性/验收阻断）**；不认定已证明生产业务缺陷。状态：返工后第 3 次五负载独立复验通过；旧失败仍保留下列。
- **首次并发**：同时启动 ERP 浏览器、原浏览器、销售浏览器、全量 Vitest 和真实 Vite 构建；全量 Vitest exit 1，**90 通过、1 失败**，失败用例为 `src/pages/finance/financeApi.test.jsx > 财务 page > loads and displays the existing domain mappings`。首次任务输出被增量读取时仅保留汇总，**具体断言/超时正文不可恢复**，不能推断首次具体原因。
- **一次有上限的并发复验**：相同五个工作负载、从启动起 stdout/stderr 分别保存到本人创建的临时日志；差异是 ERP 脚本已修正 UI 选择器并新增采购缺 ID 截图，且日志重定向到文件。四个浏览器/构建进程 exit 0（ERP 21/21、原回归 17/17、销售 11/11、真实构建 exit 0）；Vitest exit 1，**87 通过、4 失败**：
  1. `src/pages/finance/financeApi.test.jsx:19:3`：`Error: Test timed out in 5000ms.`
  2. `src/pages/production/productionApi.test.jsx:19:3`：`Error: Test timed out in 5000ms.`
  3. `src/pages/__tests__/PurchasePage.test.jsx:48:3`：`Error: Test timed out in 5000ms.`
  4. `src/pages/__tests__/PurchasePage.test.jsx:179:25`：`TestingLibraryElementError: Unable to find an element with the text: 订单已创建，但未提交审批.`
- **预期**：被批准的执行条件下全量用例稳定完成，缺 ID 用例能观察到正确提示；**实际**：并发条件下出现上述超时及等待失败。独立真实浏览器模拟的缺 ID 流程旧/新均通过，故尚不能断定该失败是业务逻辑问题，也不能仅凭一次复验断言根因。
- **建议返工条件（仅测试侧）**：由原开发确认是否应隔离资源/限制并发、调整合理的测试等待或定位实际竞态，不改生产语义；修复后保留原断言，重复串行与同条件并发全量 91 项及相关浏览器场景，记录完整日志与退出码。是否改变 CI 超时/并发配置须由 Lead 授权。

## REQ → 场景 → 结果

| 范围 | 实测结果 |
| --- | --- |
| REQ-02 采购 | **通过（模拟）**：有 ID 时创建一次并提交一次；无 ID 时 HTTP 200 `{success:true,data:{}}`，只创建一次、零提交，旧版错误提示已创建并提交，新版准确提示“订单已创建，但未提交审批”；提交 503 时不重试，旧/新各通过。请求 Bearer/body 经断言。 |
| REQ-02 库存 | **通过（模拟）**：交易 12.3 + (-2.8) 四舍五入 10、价值 50；无阈值显示正常，人工阈值 20 显示预警；出入库记录显示 2.8。真实库存阈值/预警未验证。 |
| REQ-02 生产/人力/财务 | **通过（模拟）**：生产订单/BOM、员工/部门/考勤、发票/费用/付款页签显示对应合成实体；各 GET 的路径、`pageSize=200` 与 Bearer 已断言。 |
| REQ-01 门户 | **通过（模拟）**：首页→登录，模拟登录成功→dashboard、失败留登录并提示；此前原回归覆盖 8 个受保护路由无 token 跳转。 |
| REQ-05 视觉 | **通过（指定场景）**：7 个页面同 fixture/视口/主题的初始 Before/After 文件字节相同；采购无 ID 的唯一授权提示变化为不同图。 |
| 真服务/认证/数据库/模型/部署 | **未验证**；不能用 mock 证明真实代理、权限、事务或库存预警。 |

## 截图证据

| 场景 | Before / After | SHA-256（相同则列一个） |
| --- | --- | --- |
| 采购 | [前](purchase-before.png) / [后](purchase-after.png) | `1d5e3213f12f0b64e801210180d52f329d7994c4302b44f9a30405abc688c9b8` |
| 库存 | [前](inventory-before.png) / [后](inventory-after.png) | `5235ad073e3ba30580c46321abe7afaafd26ca4088eb7ae55333fa722a23065e` |
| 生产 | [前](production-before.png) / [后](production-after.png) | `858f003087de849ea8c06e68ac50f49259107d7a8898de0d60dc7290c4d60af7` |
| 人力 | [前](hr-before.png) / [后](hr-after.png) | `8af445f5c5acfd327cdab2d1317293cd5cca7de82001576ce01fa848b02cacfd` |
| 财务 | [前](finance-before.png) / [后](finance-after.png) | `8b6aac6af199a0c72710775ba2bb6c5073aab6555ca5d9411c8c3da91016766b` |
| 登录 | [前](login-before.png) / [后](login-after.png) | `346303d47baaf7d5d886b56271c9123a452395c4bf649cd0c59e304732a05f16` |
| 首页 | [前](home-before.png) / [后](home-after.png) | `c896dee02a28a5a77b31dc6c1da7a7f0631f65da034ec5517e3bbb31d6aba55d` |
| 采购缺 ID | [旧误报](missing-id-before.png) / [新提示](missing-id-after.png) | 前 `e98cf7a9e22b02ad18e5c6e5d97efca7fe2ea9836add688f9cd480330d7051ed`；后 `76e102b4a3b5370016da18f620b071421794e49975c551ee3a4f6dbe3eedef14` |

## 清理及其他限制

- 初次一次性汇总调用超过 320 秒、未返回可用输出，不计通过；随后分独立 job 收集。最初 ERP job 11/21，因测试脚本采购下拉和登录按钮选择器不匹配；修正脚本后 21/21，未修改产品代码。
- 浏览器/构建脚本报告每个静态服务线程退出、浏览器关闭、临时 junction 和构建目录移除。并发完整日志曾位于临时目录 `C:\Users\LK\AppData\Local\Temp\dsh-win-bash-68580-35ccf137\qa-erp-concurrent-nbihkyg6`；原开发曾读取一次，随后复查目录已不存在（清理者未知），没有完整持久副本。已在 QA-ERP-01 保存关键失败行、用例位置及汇总，不能将其当作完整原始日志。未停止其他进程。
- 脚本 SHA-256：ERP `e2841fa8c90f90465a6c4105c9443262f7ff9d174a7f81a9db6304a7164f7096`；共享回归 `06841d7d26c3c31f0bf6d6bf99ead9bb28939d3ede411192942ba4101056cf17`。
