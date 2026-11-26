# 轻量前端目录整改：独立验收报告

## 结论

**task-5 测试交付 ready（第 1/3 次）**。在隔离模拟范围内，目录迁移、原断言、构建和浏览器回归通过；全量 Vitest **63/63**，原浏览器 14 用例及新增 AI 助手同场景对照 **15/15**，旧版及新版临时构建均 exit 0。未发现本次新增阻断性业务缺陷。**真实库存预警、真实联调和生产发布均未验证，不能由模拟结果推断通过。**

## 实际版本、命令与结果

- Windows，仓库 HEAD `a6bc7aae3a2f4cb9ee17f395c9f640404471015b`；目标目录为未跟踪工作树，以下内容哈希标识受测状态。Node 24.22.2、Vite 5.4.21、Vitest 4.1.9、Python 3.13.14、Python Playwright 1.64.1、Chromium 156.0.8078.4。
- 在仓库根目录实际执行：

```bash
set -o pipefail; PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py --keep-screens 2>&1 | tail -80
# 另一个 shell，工作目录 my-ai-erp/frontend：
set -o pipefail; PYTHONUTF8=1 npm test 2>&1 | grep -E 'Test Files|Tests |FAIL |Error:|TypeError:|failed|passed' | tail -60
```

- 第一条 exit **0**：旧与新构建分别成功，**15 passed / 0 failed**（保留原 14 项并增加 AI 布局项）。脚本内构建命令为 `node <目标 node_modules/vite/bin/vite.js> build <旧临时副本或新 frontend> --config <临时配置> --outDir <临时绝对目录> --emptyOutDir`。第二条 exit **0**，Vitest 输出 **7 文件通过、63 项通过**。
- QA-BASE-01 前一轮目标全量测试 52/62、10 失败；本轮实际目标全量复验 63/63，三个原测试文件 mock 已补 `text()` 和场景数据。新增一条无阈值库存测试。**结论：测试夹具基线已复验通过；不证明真实服务库存预警正确。**
- 脚本 SHA-256 `5441c636ba7a9ac95dd3bdb54209596c0ad55d9f70649ffd6cbea2dd3d541872`。

## 需求与核查结果

| 需求 / 检查 | 结果与证据 |
| --- | --- |
| REQ-01：旧布局迁移 | **通过**：45 个旧受控文件映射核对；39 项字节相同（含 `frontend/src/components/ErpLayout.jsx → my-ai-erp/frontend/src/layouts/ErpLayout.jsx`），缺失 0。旧/新布局 SHA-256 均为 `8063f5e75c6c138909b4f60e2e05bb83ef27cac8ab9fd7c1b3d18bbcfa66650a`，目标旧路径不存在。 |
| REQ-01：AI 助手 import | **通过**：将旧文件唯一 `../components/ErpLayout` 字节替换为 `../layouts/ErpLayout` 后与目标文件逐字节相同；目标源码无旧路径引用，整个目标前端（排除依赖和产物）搜索亦无匹配。目标 AI 文件 SHA-256 `9b5a7026624ded9e00580ef3ded41745dacc62511264c96dbb6a95de5cfe4eea`。 |
| REQ-01：允许差异 | **通过**：其余 6 项为 `package-lock.json`、`src/pages/DashboardPage.jsx`、`src/pages/AIAssistantPage.jsx`、`src/pages/__tests__/{Sales,Purchase,Inventory}Page.test.jsx`；新增 dashboard hooks / test 和目标布局不算旧文件丢失。 |
| REQ-01：原 fixture 断言 | **通过**：逐行比较旧/新三个测试文件中包含 `expect(` 的行；Sales 17/17，Purchase 16/16，Inventory 原 20/20 均保留，新版共 27 条断言行；库存原低库存用例明确改用合成阈值。此统计是断言行数，不是测试项数。 |
| REQ-01：无阈值库存组件 | **通过（组件模拟）**：`InventoryPage.test.jsx` 中模拟与 ProductDto 字段对应、无 `safetyStockLevel` 的产品与合成库存交易；数量 100/30/80/10 均显示正常，预警表不包含 B/D。后端静态 `src/AiNativeERP.WebApi/Controllers/SalesControllers.cs:205` 的 ProductDto 无阈值字段，页面 `InventoryPage.jsx:43-46,199,211` 缺省为 0。 |
| REQ-01：合成阈值库存组件 | **通过（组件模拟）**：原低库存断言保留；人工注入阈值数组 20/50/40/30 与数量 100/30/80/10，存在低库存标签。此用例只断言至少一个标签，不能声称独立精确验证 B/D 明细。 |
| REQ-05：原浏览器回归 | **通过（模拟）**：原 14 项全部保留并通过，覆盖八指标/侧栏、刷新 GET/POST 顺序、读失败回补、AI 四标签及主按钮、键盘/快速交互、离页中止、未登录重定向、业务入口和审批空列表。详见上一轮 [qa-report.md](../frontend-first/qa-report.md) 和本轮命令输出，所有 API 均拦截。 |
| REQ-01：AI 助手布局截图 | **通过（模拟）**：本轮新增同版本 Chromium、同 1440×1000 视口、light 主题、相同空历史/欢迎语/用户场景 Before 与 After 截图；侧栏菜单和 body 文本一致，PNG 字节相同。 |
| 真库存预警 / JWT 权限 / 真实联调 | **未验证**：未连接实际 API、数据库、模型或生产环境；ProductDto 静态形状与合成组件测试不能证明真实库存阈值、数据一致性或授权。 |

## 视觉证据

- AI 助手：[Before](screens/assistant-before.png) / [After](screens/assistant-after.png)，本轮重新捕获，1440×1000，均 35,743 B；SHA-256 均为 `fdfa4a292c9f1aaa267119f78a08130862ac2fc3c42215ae1d717f19469df65f`。两图已实际查看、哈希一致。
- 工作台：[历史 Before](../frontend-first/screens/dashboard-before.png) / [历史 After](../frontend-first/screens/dashboard-after.png)。本轮同场景在内存重新捕获并核对，重新捕获前后两张与上述历史两张 SHA-256 均为 `72bcf09a33c4d2a8fd49afdfac92f92c96de5999464010bcbb30cb7201b51355`；复用历史文件、不覆盖历史截图/报告，且最终脚本不写工作台重复截图。该证据仅覆盖指定尺寸和空闲场景。

## 隔离、清理与未覆盖

- 只复制旧版受控文件至本次系统临时目录；新旧构建复用已安装的目标依赖、分别输出至临时目录，缓存也在临时目录。Python 仅绑定两个 `127.0.0.1` 静态 SPA 服务，未知页面回退 `index.html`；服务器拒绝 `/api/` 和 POST、无代理。Playwright 在导航前全路由拦截所有 API 和非测试来源；本次没有真实写请求。
- 最终复验实际端口 60998/60999，脚本报告两个服务线程均退出、临时依赖 junction 和副本移除，浏览器关闭；事后检查端口无 LISTEN、测试临时目录为空。历史报告未改动，实际交付 4 个文件：更新后的浏览器脚本、本报告、AI Before 和 After。
- 未验证真实前后端契约、SQL 写入及真实库存阈值、授权/越权、模型/SSE、审批执行、跨浏览器和移动视口；其他业务 CRUD 未做真实端到端验证。模拟 POST 顺序仅表示前端尝试发出的请求被本地拦截。
