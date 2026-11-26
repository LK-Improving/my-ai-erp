# REQ-01 / REQ-05 独立测试与代码审查报告

## 结论与范围

- **任务状态：测试交付 ready；不等于整体发布通过。** REQ-01 的受控文件复制及入口可达性、REQ-05 的工作台原有行为和本次新增生命周期/键盘行为，在下述**隔离模拟范围**内通过。实际浏览器用例 **14/14**；工作台相关 Vitest **21/21**。
- **全量前端单测未通过：52 通过、10 失败（62 项）。** 10 项与已报告的旧版 fixture 基线一致，是否修订 fixture 的授权由 Lead 向用户确认中；不能将全量回归报告为通过。本次无新发现阻断性业务缺陷，未修改业务代码或 fixture。
- **真实联调未验证。** 不连接 Java、.NET、数据库、模型或生产；overview 冷读可能写库，故连真实后端 GET 也禁止。脚本所有 API 均在浏览器导航前拦截/模拟，POST 未实际发出；模拟结果不能证明服务端契约、权限或副作用。

## 环境、版本和隔离

- Windows；仓库 HEAD `a6bc7aae3a2f4cb9ee17f395c9f640404471015b`（基线 HEAD，目标目录是未跟踪工作树，以下哈希才标识实际受测文件）。Node 24.22.2，Vite 5.4.21，Vitest 4.1.9；Python 3.13.14、Python Playwright 1.64.1、Chromium 156.0.8078.4（headless）；语言 zh-CN，light 主题，1440×1000 视口，截图为 full-page 1440×1021。
- 逐个读取 `git ls-files frontend` 的 45 个受控文件（读取当前旧工作树字节而非凭 HEAD 假定）：43 与目标 SHA-256 完全一致；仅授权差异 `frontend/package-lock.json`、`frontend/src/pages/DashboardPage.jsx`；缺失 0。目标额外增加的 dashboard hooks 与生命周期测试不计作旧文件丢失。
- 受测目标内容 SHA-256：
  - `src/App.jsx`：`78581f36df63664b24418fc2de22ffb7d6fc22e35c60c71e270e3982fb7adda9`
  - `src/pages/DashboardPage.jsx`：`27a3bc3a02e6d8917915c5333c9ae498424d7ca607dec1cafe6ff2a01f9b2ff8`
  - `src/pages/dashboard/useDashboardData.js`：`45161e471861697f9935c81e69333aa91fb27ed214c497af5b00b1bbb811ed05`
  - `src/pages/dashboard/useDashboardAnalysis.js`：`67cb1c7346eddd3448b3c238438e256f6d71b3e9de3267917d5cab5dc0c7d0c6`
- 统一模拟数据由脚本 `DATA` 定义，规范 JSON SHA-256 `dd7482ac30441ed4801d21ef054890bf800d19a059e4970259b54256c1cd8010`；两版使用完全相同的用户、令牌及返回体。金额、数量和增长率为合成值。
- 旧版只复制受控文件到新建系统临时目录，并通过临时 junction 使用**已安装的目标依赖**；新旧各自在临时目录构建。由本 Python 进程启动仅绑定 `127.0.0.1` 的两个静态 SPA 服务器，未知页面回退 `index.html`，`/api/` 和全部 POST 服务器端拒绝，绝无代理。Playwright context 在任何导航之前注册全路由拦截，仅允许该次临时服务的静态资源、API 只用本地合成响应；其他来源拒绝。Chromium 禁用后台网络并限制主机解析。
- 末次运行服务端口 64496/64497；脚本输出两服务线程退出、junction 移除、临时目录移除；浏览器显式 close，事后 `netstat` 无上述端口 LISTEN。测试初期遗留的本人临时目录已单独移除；未停止其他人的进程。

## 实际执行命令与结果

从仓库根目录，Windows bash：

```bash
PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py --keep-screens
(cd my-ai-erp/frontend && PYTHONUTF8=1 npm test -- --run src/pages/dashboard/DashboardLifecycle.test.jsx src/pages/__tests__/DashboardPage.test.jsx)
(cd my-ai-erp/frontend && PYTHONUTF8=1 npm test)
```

- 浏览器脚本末次执行 exit 0：**14 passed, 0 failed**；内部旧、新构建分别 exit 0。脚本实际构建命令是 `node <目标 node_modules/vite/bin/vite.js> build <旧临时副本或新 frontend> --config <临时 config.mjs> --outDir <对应临时绝对目录> --emptyOutDir`；新旧两次均使用临时 cache 和目标依赖。
- 仅工作台 Vitest exit 0：**2 个文件、21 项通过**（生命周期 12，旧有 DashboardPage 9）；存在 React `act(...)` 和 Vite 配置弃用警告，测试通过不代表警告已修复。
- 目标全量 Vitest：**7 文件中 4 通过、3 失败；62 项中 52 通过、10 失败**。为限制日志，实际执行 `PYTHONUTF8=1 npm test 2>&1 | grep -E 'Test Files|Tests |FAIL |Error:|TypeError:|text is not a function' | tail -90`；shell 管道最后 exit 0 是 `tail` 状态，**不是测试通过**。根据 Vitest 汇总，此项记失败。旧版相同 10 失败为 Lead 已提供的背景，本次没有再执行旧版全量套件。

## REQ → 用例 → 实际结果

| REQ | 用例 | 实际结果与证据 |
| --- | --- | --- |
| REQ-01 | 45 旧受控文件逐一 SHA-256 对比 | **通过**：43 完全相同；两个授权差异；无缺失。 |
| REQ-05 | 同数据初始工作台、侧栏和截图 | **通过**：逐一核对 8 个指标值和单位、增长率、库存/生产/财务概览、8 个菜单项与 body 文本；下方两张实际 PNG 哈希完全相同。 |
| REQ-05 | 初始读取和手动刷新顺序，新旧各 1 | **通过**：初始 `GET overview`；点击后 `POST refresh-all → GET overview`；检查 Bearer 头，调用均为拦截请求。 |
| REQ-05 | 初始 overview 返回 503，新旧各 1 | **通过**：`GET overview(503) → POST refresh-all → GET overview(200)`，显示合成指标；未发真实写请求。 |
| REQ-05 | 主 AI 按钮及四个标签，新旧各 1 | **通过**：5 次模拟 POST 均带既有 body（销售额、订单、库存预警、客户、recentOrders、tenantId）与 Bearer；对应分析前缀和模拟结论显示。 |
| REQ-05 | 新键盘 Enter/Space、快速交互 | **通过**：Enter 与 Space 各触发；模拟分析请求悬挂时后续点击/Enter 不多发 POST，导航后浏览器观察到请求取消且无重试。 |
| REQ-05 | 离开工作台时读请求清理 | **通过**：悬挂 overview 后切换销售页面，浏览器观察该请求取消，未出现补写或重新读取。工作台 Vitest 的 12 项还覆盖 StrictMode、快速刷新、身份变化、错误及卸载场景。 |
| REQ-01 | 未登录及业务/AI 页面原入口，新旧各 1 | **通过（模拟）**：无 token 访问 dashboard 重定向 login，且不请求 dashboard；新旧菜单可到销售、库存、采购、生产、人力、财务、AI 助手共 7 个路由并显示页面标题。未验证完整业务读写功能。 |
| REQ-01 | 审批原入口，新旧各 1 | **通过（模拟）**：浮动 AI 侧栏 → 审批面板 → 模拟待审批空列表；未点击批准/拒绝，未验证权限或写操作。 |
| REQ-01 / 05 | 全量 Vitest | **失败（已知旧基线）**：销售 3、采购 3、库存 4；其余 52 项通过，详见下节。 |
| REQ-01 / 05 | 真后端、真实 JWT 与角色、AI 模型/审批执行 | **未验证**：未获准真实环境，不以合成响应代替联调。 |

## Before / After 实图

- Before：[dashboard-before.png](screens/dashboard-before.png)
- After：[dashboard-after.png](screens/dashboard-after.png)
- 两图均由实际 Chromium 同一版本、同一合成数据、初始 dashboard 场景、1440×1000 视口、light、full-page/关闭动画捕获；均为 1440×1021，大小 74,749 B，SHA-256 均为 `72bcf09a33c4d2a8fd49afdfac92f92c96de5999464010bcbb30cb7201b51355`。已目视比对且文件字节相同；此证据仅覆盖本场景，不推断所有尺寸和状态均一致。

## 缺陷、基线及复验

### QA-BASE-01 — P2：旧有单测响应 mock 缺少 `text()`，全量套件红灯

- **状态**：未修复、未复验修复；已由 Lead 请用户决定是否授权修改 fixture；本次没有越权更改，也没有将其宣称通过。P2 表示测试基础设施影响，不认定是新引入的生产业务缺陷。
- **复现**：在 `my-ai-erp/frontend` 执行 `npm test`。实际 10 失败：`SalesPage.test.jsx` 3，`PurchasePage.test.jsx` 3，`InventoryPage.test.jsx` 4；错误 `TypeError: res.text is not a function`，调用点 `src/utils/api.js:9-10`；缺失 `text()` 的 mock 位于 `src/pages/__tests__/SalesPage.test.jsx:28-32`、`PurchasePage.test.jsx:29-48`、`InventoryPage.test.jsx:28-32`。
- **预期**：模拟 HTTP Response 提供应用调用的 `text()`，列表与 AI 入口用例能继续执行；**实际**：mock 仅提供不完整响应，列表读取报错，导致相关断言失败。
- **基线证据**：三个测试文件及 `utils/api.js` 与旧版逐字节一致；Lead 已报告旧版相同 10 失败，本次只独立重跑了目标版。是否修改由授权决定；修复后应重新运行新旧对应测试及全量套件。

### QA-HARNESS-01 — 测试环境/脚本缺陷，非产品缺陷，已解决

- 首次隔离 Vite dev 配置使用过宽 alias，错误绕过 `unist-util-visit-parents/do-not-use-color` 包 exports，导致新旧 Vite 均退出；首轮仅文件检查有效，浏览器 13 项不能计通过。排障过程另有终端 GBK 输出和测试选择器对图标 accessible name 的假设失误；均为 QA 脚本问题。
- 已通知 Lead，按建议改为正常包解析的临时双构建与无代理静态 SPA 服务；改正选择器、清理悬挂路由后复跑 **14/14 通过**。临时资源清理结果见环境章节。

## 审查及未覆盖项

- 已只读审查旧、新 DashboardPage、两个新 hook、App 路由、API helper、审批原入口及相关生命周期测试；核对原样保留概览/刷新/分析路径、body 和展示，新增请求中止及快速交互保护。无发现新的 P0/P1 缺陷。
- 旧实现与新实现在初始 overview 非 2xx 时均会自动模拟发起 refresh POST；overview 本身也可能写库，这属于既有行为和已知环境风险，并非本次被测代码新增；本次没有将请求发往真实服务。生产是否允许隐式刷新和真实服务写权限不在本轮验证范围。
- 未覆盖：真实后端/Java/.NET、真实认证授权/越权、数据库一致性、模型与 SSE、审批批准/拒绝及副作用、网络断连后的服务端完成情况、移动端/多主题/跨浏览器、用户身份在已完成请求后变化的完整安全行为、其他业务页面的完整 CRUD 和全量端到端套件。仅执行了明确列出的断言；没有跑过的不标通过。
