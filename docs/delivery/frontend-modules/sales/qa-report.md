# 销售模块 REQ-02 / REQ-05 独立验收报告

## 结论

**task-9：ready（第 1/3 次）**。销售旧/新隔离浏览器 **11/11**，既有全局浏览器回归 **17/17**，目标全量 Vitest **73/73**，默认配置生产构建成功；销售列表同场景 Before/After PNG 字节相同。未发现本次新增阻断业务缺陷。

**不构成真实联调或生产写入验证**：全部 API 在浏览器导航前拦截，订单创建、提交、失败、401 和 AI 响应均为本地合成响应；未访问实际后端、数据库、模型或部署环境。

## 环境及实测命令

Windows，仓库 HEAD `a6bc7aae3a2f4cb9ee17f395c9f640404471015b`（目标未跟踪，以文末 SHA-256 标识受测文件）；Node 24.22.2、Vite 5.4.21、Vitest 4.1.9；Python 3.13.14、Python Playwright 1.64.1、Chromium 156.0.8078.4 headless；zh-CN、light、1440×1000 视口。旧应用使用仅含 45 个 Git 受控文件的临时副本和目标已安装依赖；新旧分别临时构建、静态 SPA 服务仅监听 127.0.0.1，无 API 代理。

```bash
# 仓库根目录：销售旧/新独立浏览器测试
set -o pipefail; PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-modules/sales/sales_parity.py 2>&1 | tail -75
# 仓库根目录：既有工作台、路由和 AI 入口回归
set -o pipefail; PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py 2>&1 | tail -50
# 工作目录 my-ai-erp/frontend：全量单测
set -o pipefail; PYTHONUTF8=1 npm test 2>&1 | grep -E 'Test Files|Tests |FAIL |Error:|TypeError:|failed|passed' | tail -70
# 工作目录 my-ai-erp/frontend：真实默认 Vite 配置、临时绝对输出目录
set -o pipefail; node --input-type=module -e 'import {mkdtempSync,rmSync} from "node:fs"; import {tmpdir} from "node:os"; import {join} from "node:path"; import {spawnSync} from "node:child_process"; const dir=mkdtempSync(join(tmpdir(),"qa-sales-build-")); try {const r=spawnSync(process.execPath,["node_modules/vite/bin/vite.js","build","--outDir",dir,"--emptyOutDir"],{stdio:"inherit"});console.log("REAL_BUILD_EXIT",r.status,"DIR",dir);process.exitCode=r.status??1;} finally {rmSync(dir,{recursive:true,force:true});console.log("BUILD_CLEANUP",dir)}' 2>&1 | tail -25
```

- 销售脚本最终 exit 0，**11 passed、0 failed**；旧/新临时构建各 exit 0。
- 既有浏览器脚本 exit 0，**17 passed、0 failed**；仅把授权的 `frontend/src/pages/SalesPage.jsx` 加入差异集合，既有检查未删除或放宽，45 文件中 34 一致、11 项授权差异，缺失 0。
- 全量 Vitest exit 0：**7 个文件、73 项通过**。React 输出既有表单 `key` spread 警告，未把警告当测试失败或声称已修复。
- 真实目标默认 Vite 配置生产构建 exit 0，3314 模块；临时输出已删。JS 压缩包 1,440.82 kB（gzip 448.99 kB）触发 >500 kB 构建提示；上一轮已有相近告警，不认定为此次新回归。

## REQ → 场景 → 实际证据

| REQ | 场景 | 结果 |
| --- | --- | --- |
| REQ-02 | 旧/新同一订单、客户、产品合成 fixtures 列表 | **通过（模拟）**：两笔订单、汇总与同场景截图；读取 URL 分别为 `GET /api/SalesOrder`、`GET /api/Customer?pageSize=200`、`GET /api/Product`，均带相同 Bearer。 |
| REQ-02 | 客户关键字筛选、恢复、展开订单明细 | **通过（模拟）**：乙客户过滤后只见第二单；恢复后展开第一单，显示产品及 ¥75 明细。 |
| REQ-02 | 客户管理页签 | **通过（模拟）**：展示客户编码 C-A 和联系人；旧/新切换后 body 文本一致。 |
| REQ-02 | 空表单校验、创建成功 | **通过（模拟）**：空表单提示客户与产品且无 POST；选择客户/产品、数量 3、自动单价 25，拦截 1 次 `POST /api/SalesOrder`，Bearer 和 JSON body 与旧版一致；显示成功，关闭表单并重读一次列表。 |
| REQ-02 | 创建返回 400 | **通过（模拟）**：返回 `模拟订单拒绝` 后显示错误、保留对话框，POST 恰好一次且不重读列表。 |
| REQ-02 | 草稿提交 | **通过（模拟）**：`POST /api/SalesOrder/order-b/submit` 恰好一次并带 Bearer，显示成功；没有实际写入。 |
| REQ-02 | 读取 503 和 401 | **通过（模拟）**：503 显示加载错误且无订单；401 跳转登录，token 与 user 清除；旧/新均实测。 |
| REQ-05 | 原工作台与导航回归 | **通过（模拟）**：原 17 项全数复跑通过，dashboard 与 AI 助手复捕哈希匹配历史图。 |
| REQ-02 | 审批通过、履约与销售 AI 请求 | **通过（组件模拟）**：目标销售测试 `SalesPage.test.jsx:97-112,199-239` 中断言分析 body/Bearer、提交、审批、履约 URL、错误和重读；全量 73 项包含这些测试。未连接模型或真实审批系统。 |
| REQ-02 | 真实角色鉴权、订单持久化和业务事务 | **未验证**：测试只验证前端请求和模拟回执，不推断真实授权、审批或写库正确性。 |

## 代码审查：旧行为与新实现

- 旧 `frontend/src/pages/SalesPage.jsx:14-49,94-107,123-207,319-341` 与新 `src/pages/SalesPage.jsx:57-130,220-238`、`src/pages/sales/salesApi.js:1-54`、`salesLogic.js:1-28`、`SalesOrderForm.jsx:4-29` 对照：读取 URL、Bearer、创建 body、提交/审批/履约路径、销售 AI body、表单校验/默认值、筛选和列表列定义保持一致。旧内联与新复用 `src/utils/api.js:1-32` 的 JSON/错误、401 清凭据和重定向逻辑一致。
- 401 对有效 JSON 错误响应的跳转/清凭据已浏览器模拟；非 JSON 401 会先触发 JSON 解析错误、未走清凭据路径，是新旧相同的现有行为，本轮未改变或执行此变体。真实后端 401 响应格式和安全影响未验证。
- 初期 QA 脚本曾因金额显示 `25.00`、初始化脚本在登录页重复写 token、表格展开控件及金额定位而失败；均为测试脚本断言/选择器问题，非产品缺陷。修正后以上最终 11 项通过；失败轮不计通过。

## Before / After 实图

- [Before](sales-before.png) / [After](sales-after.png)：旧/新使用同一合成数据、初始销售订单页、1440×1000 视口、light、关闭动画、full-page；图片 1440×1021，均 56,074 B。
- 两图 SHA-256 均为 `09e839159f345efb08afa2b16a132248973db884b748f31c992b6eefeb478528`，实际目视比较未见差异；不推广到其他视口或交互状态。

## 审查快照与清理

- 新 `SalesPage.jsx`：`bd6cc831fbc36cfda2a5dc87397254aa4b57777346c32f1521483bdf3f99c837`
- `salesApi.js`：`e2e41e0bbcf5fc780e1997c9ae9a8aa145bd538883764bed936025add3b5a8d0`；`salesLogic.js`：`c880847dcc2af73a638d94002d99343680d23242a6a91bc2b668f2604043accf`；`SalesOrderForm.jsx`：`977356525ef70e6c15ed8a48b9cb1a3a4afd9c80f1aa3a83da0acd04493f48b7`。
- 销售复验脚本：`cd91641e1f16029b29cd58d7ee3494e9f43b7dcf552c46053cbde5e7e2d3528f`；更新后全局回归脚本：`51c40156e9ef52eaa499cc8c704e6bfed7e103852b28b2b2cf85e38bbbc5f4b2`。
- 最终销售测试端口 49284/57575，既有回归端口 56496/56497；脚本报告所有服务器线程退出、浏览器关闭、junction 和临时构建移除；事后端口无 LISTEN、测试临时目录为空。仅写本报告、销售复验脚本、两张截图和获准更新的全局脚本，共 5 个路径；未修改业务源码、旧目录或历史截图。
- 未覆盖真实 API 权限与跨租户、真实订单写入/回滚、模型/SSE、生产/部署、非 JSON 401、移动端及跨浏览器。
