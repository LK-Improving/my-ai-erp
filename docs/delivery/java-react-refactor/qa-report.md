# AiNativeERP 重构 · 独立设计验收报告

- 任务：task-5（初验）与 task-7（第 2 次独立复验）；日期：2026-11-20（UTC+08:00）；Git 基线：`a6bc7aa`（有既有工作区改动）。
- **设计交付验收：通过（status: ready）。** 初验发现 1 个 P1 和 1 个 P2，交原 UI 成员修复，独立复验均通过，未发现遗留阻断缺陷。**系统联调与上线门槛：未验证**，不据原型或拦截样例签署实施、发布或生产验收。
- 依据：[交付基线](README.md)、[REQ-01～06](requirements.md)、[详细设计测试表](design-detail.md)、[UI 规范](ui-spec.md)、[本地原型](prototype.html)、[仓库索引](../../../../repowiki.md)和 [AI 治理约束](../../../../docs/zh/ai-governance.md)。

## 环境与实际命令

Windows 11 build 26200、Python 3.13.14、Playwright 1.64.1、Playwright 自带 Chromium 156.0.8078.4（headless）、PyYAML 6.0.3、Pillow。仅通过 `file://` 打开仓库原型，桌面 1440×900、窄屏 390×844/320×844；主套件为浅色、减少动效、offline、禁用 service worker，并拦截 HTTP(S) 尝试。所有样例为原型合成数据。未启动 ERP/.NET/Java/Vite，未连接 DB、LLM、生产或远程测试系统，未部署、提交、推送。

在仓库根目录执行（脚本仅在本机临时目录，不入仓）：

~~~bash
python --version
python -m pip show playwright PyYAML openapi-spec-validator
PYTHONIOENCODING=utf-8 python C:/Users/LK/AppData/Local/Temp/erp-qa-task5/check.py
PYTHONIOENCODING=utf-8 python C:/Users/LK/AppData/Local/Temp/erp-qa-task5/edges.py
PYTHONIOENCODING=utf-8 python C:/Users/LK/AppData/Local/Temp/erp-qa-task5/retest.py
PYTHONIOENCODING=utf-8 python C:/Users/LK/AppData/Local/Temp/erp-qa-task5/audit.py
git status --short --untracked-files=all
git log -1 --format='%H %s'
git diff --stat
git diff --cached --name-only
git diff --check -- my-ai-erp/docs/delivery/java-react-refactor
~~~

`check.py` 首次 8/9，库存计数断言写成精确文本 `8`，但原型渲染 `08`（数值相同）。仅修正临时脚本，复跑 9/9，退出 0。`audit.py` 首次本地链接正则有误；修正临时脚本后 YAML、链接和图片检查成功。边缘脚本用于捕获初验实况，退出 0 不代表规格通过。修复版首跑旧断言仍要求 AI 卡显示原文“已提交审批 · 未执行”，得到 8/9；改成断言会话记录与审批页当前状态指引，并保留审批分栏“未执行”时点断言，独立复跑 9/9，专项复验两项通过。初验原型 SHA-256：`7fdbcf742f990eea3a87425b0835297d46282d8a561069ad801041c60aac8ae0`；修复版：`6863bf52531de288822f5a7a506f0d8cd654e119874c2a4295dd269260eafe00`，OpenAPI：`0d789c772615bac0aba9cd238709f9adb79afce606980fc1b35a69d928c9cd26`。

## REQ → 用例 → 实测

| REQ | 用例 | 结果与证据 |
| --- | --- | --- |
| REQ-01 | W01 工作台、三入口和初始焦点 | **通过**。可见 ¥1,284,600、128、08、¥286,400；“打开 AI 助手”/“审批销售草稿”分别到对应页；“跟进在途订单”到销售订单，带入“履约中”得 2 条。首次焦点是 BODY，首个 Tab 到“跳到主要内容”，Enter 到 H1；路由切换到新 H1。 |
| REQ-01/04 | W01B 工作台第二次修复计数复验 | **通过**。“2 类”不变，真实含义是模拟待办入口类型；待审批数量独立显示：首次 2，取消草稿提交仍 2，确认提交为 3，处理 APR-1103 后回 2。独立会话处理已有 APR-1102 或 APR-1101 后均为 1。 |
| REQ-02 | S01 订单筛选/空态/详情 | **通过**。组合“北辰工坊 / 履约中 / 2026-11-18”得 1 条；SO-20261118-001 客户、状态、¥48,600、分配 18/24、未签收一致。详情标题获焦、Escape 后回单号，筛选保留。日期改 11-19 得 0 条，清除回 6，单号小写搜索命中 -004。 |
| REQ-03 | A01A 查询、澄清、键盘与重复操作 | **通过**。先问客户再选北辰工坊，得到只读结果、可点单号、来源和 09:30 时间；等待时发送禁用，重复点另一示例不覆盖澄清。手输“创建订单”经 Enter 换行 / Ctrl+Enter 发送后提示补齐客户、商品和数量。 |
| REQ-03/04 | A01B/H01A 草稿 → 审批 → 成功 | **通过（到审批结果）**。海岬设备、标准组件 12 件、¥18,600、高风险及来源与 APR-1103 / DR-1103 对应；未勾选不能提交，取消返回草稿并获焦；显式提交后待审批/未执行，批准需复核，实际经已批准/执行中到已批准/执行成功。已处理无批准/拒绝按钮，有模拟审计；刷新清除新增草稿记录。 |
| REQ-04 | H01B 批准后模拟失败 | **通过**。APR-1102 经已批准/执行中到已批准/执行失败，显示库存分配校验未通过、不自动重试，批准决定未被改写。 |
| REQ-04 | H01C 拒绝 | **通过**。APR-1101 原因空值和仅空格都不可提交；填写后为已拒绝/未执行，展示拒绝原因与审计，不能再次批准/拒绝。 |
| REQ-03/04 | EDGE-01 执行成功后返回原草稿 | **初验失败，修复复验通过**，见 QA-01。 |
| REQ-01～04 | UX01 状态/限制与异常呈现 | **通过（模拟）**。四页各走加载、空态、错误/仅重试读取、无权限/隐藏业务内容；非工作台的无权限态可返回工作台并恢复正常。减少动效时骨架动画关闭。没有验证真实权限或 401/403。 |
| REQ-01～04 | UX02 响应式 / EDGE-02 触控高度 | **布局通过；触控初验失败、修复复验通过**。390/320 下四页均无整页横向溢出、导航 ≥44px；订单桌面表切卡片、详情全宽；审批队列在详情之前，选中即聚焦详情标题。移动关键控件高度见 QA-02。 |
| REQ-01～04 | NET01 离线请求与运行异常 | **通过（覆盖主套件序列）**。0 HTTP(S) 请求、0 拦截、0 pageerror、0 console.error；本地文件加载不计 HTTP。此证据不替代对实际后端的 DML 或运行异常检验。 |
| REQ-01/05 | C01-STATIC 唯一试点、契约解析及源码 | **通过（静态）**。OpenAPI 3.0.3 YAML 严格拒绝重复键、5 项本地引用可解析；唯一 `GET /api/SalesDashboard/latest`，无参数/请求体，Bearer，响应 200/401/404/500，200 样例含 16 必需字段、两趋势字段为 JSON 字符串。未运行完整 OpenAPI 规范校验器或 HTTP 基线。 |
| REQ-05/06 | C02/C03/G01/G02-DOC 迁移与治理设计条目 | **通过（静态有设计证据）**。保留 React、Java/.NET 按能力共存；详细设计 §§2–6 列边界、唯一写入方、JWT/SSE、SQL 精度/日期、EF/Flyway 基线与回切、审批重验、幂等与审计；受审版本的 P0–P4 执行计划记录合成对照、停止条件、回切和签认。此处是原设计包的历史静态检查，新增基础 ERP 批次证据随各域验收记录。 |
| REQ-01～06 | V01/L01/GIT01 截图、链接、边界 | **通过（证据核对）**。5 对截图见下；7 份设计文档 36 个、含本报告共 45 个本地 Markdown 相对链接目标均存在。Git 范围见下。 |
| REQ-01～06 | 系统验收：W02/S02/A02/H02/C01–03/G01–02 | **未验证**。无实施或获准联调环境；不使用 Before 拦截样例或原型替代真实联调。 |

## 缺陷与复验

### QA-01 · P1 高 · 审批成功后 AI 原草稿仍显示“未执行”

- **位置**：`prototype.html:61,92–93`（草稿徽标由 `draftSent` 决定，未读审批结果）；REQ-03/04，EDGE-01。
- **复现**：AI 助手 → 生成订单草稿 → 核对并勾选提交 → 查看审批 APR-1103 → 批准申请并勾选复核 → 等“已批准 / 执行成功” → 左侧/顶部“AI 助手”。
- **预期**：同一申请的草稿卡不应继续把“未执行”当作当前结果；可标明这是历史提交事实、执行状态以审批为准，或明确同步当前结果。
- **实际**：审批已成功，同一草稿徽标仍为“已提交审批 · 未执行”，且没有历史限定。草稿与执行应分开，但不能互相矛盾。
- **修复复验**：已向 Lead 提供复现，由原 UI 成员修改。`retest.py` 复验**通过**：提交后 AI 标“已提交审批 · 会话记录”，待审批的执行分栏仍为“未执行”；经“执行中”到“执行成功”后，返回 AI 不再显示旧执行状态，提示以审批页为准；再打开同一申请仍为“执行成功”，0 HTTP(S) / 0 pageerror。

### QA-02 · P2 中 · 窄屏关键按钮未达到规格 44px

- **位置**：`ui-spec.md:31` 与 `prototype.html:5–6`；REQ-01～04，EDGE-02。
- **复现**：设为 390×844，测“打开 AI 助手”“应用筛选”“发送”“提交审批”“批准申请/驳回申请”“确认并批准”的边界高度（Playwright bounding_box）。
- **预期**：移动关键操作至少 44 CSS px。**实际**：上述均为 42 CSS px；四个导航按钮及订单卡片布局不因此判失败。
- **修复复验**：已反馈 Lead，由原 UI 成员调整 ≤880px 按钮规则。`retest.py` 在 320/390/880 CSS px 三种视口宽度逐一实测，8 个关键按钮/链接均为 44px；`check.py` 复验 320/390 四页不溢出、全宽详情与焦点回返通过。

## 第 2 次独立复验（task-7）

同一 Windows/Python Playwright/Chromium 环境；专项测试用浅色离线 Chromium 触控模拟（390×844），测试脚本只放本机临时目录。实际执行以下命令，最终均退出 0：

~~~bash
PYTHONIOENCODING=utf-8 python C:/Users/LK/AppData/Local/Temp/erp-qa-task5/check.py
PYTHONIOENCODING=utf-8 python C:/Users/LK/AppData/Local/Temp/erp-qa-task5/retest.py
PYTHONIOENCODING=utf-8 python C:/Users/LK/AppData/Local/Temp/erp-qa-task5/task7.py
PYTHONIOENCODING=utf-8 python C:/Users/LK/AppData/Local/Temp/erp-qa-task5/audit.py
~~~

- **QA-01 通过**：APR-1103 批准后从“执行中”到“执行成功”，返回 AI，当前草稿仅显示“已提交审批 · 会话记录”，并指引审批页查看当前结果，无误导“未执行”。点击原链接（href 仍为 `#approval?id=APR-1103`）返回同一申请，仍为“已批准 / 执行成功”。专项序列 HTTP(S) 请求、页面异常均为 0。
- **QA-02 通过**：390×844 下，导航、工作台入口、订单筛选/详情、AI 查询/澄清/草稿入口、提交确认及审批队列/批准/驳回核心控件共 28 项，边界高度 44–75.28 CSS px，4 项导航均为 46 px。补充复验在 320/390/880 px 的 8 项抽测均 44 px。未以截图代替尺寸断言。
- **回归与交付链接通过**：主套件再次 9/9，0 HTTP(S) 请求、0 页面异常、0 控制台错误；45 个本地链接目标存在，10 张交付 PNG 解码正常，OpenAPI 唯一路由未变。
- **修订前后截图（只读补证）**：查看本机临时 `erp-ui-task4/task6-mobile-before.png` 与 `task6-mobile-after.png`，同为 390×844 浅色、APR-1103 成功后返回 AI。旧图错误显示“未执行”，新图明确“会话记录”并指向审批页。两图不入仓。原 5 对桌面图不涉及该会话状态、移动规则不作用于 1440px。用 Pillow 对照 UI 成员临时重拍的 5 张桌面 After：4 张像素一致；订单图差异包围框为 (1395,169)–(1397,242)，限于“问 AI 查订单”按钮右边缘，场景及可比内容未变，不将全组称为像素一致。
- **未验证**：真机触控、跨浏览器、完整 WCAG 及真实系统联调与发布闸门。本次通过仅关闭两项原型缺陷。

## Before / After 证据与不可比边界

逐对查看 [UI 规格中的图片对照表](ui-spec.md) 与全部 10 张 PNG，Pillow 可解码并确认均为 1440×900。临时采集脚本 `C:/Users/LK/AppData/Local/Temp/erp-ui-task4/check-ui.py` 的两个 browser context 均声明 `color_scheme='light'`；Before 深色侧栏是旧 UI 默认样式，并非暗色主题。核对了截图与脚本口径，没有独立重跑旧 Vite。Before 的 API 是浏览器拦截夹具，After 是离线原型，不是生产或真实对照联调。

| 对照 | 可比 | 不可比 |
| --- | --- | --- |
| 工作台 | 1,284,600 / 128 / 8 / 286,400 四值 | 旧更多指标与 AI 洞察；新趋势、待办没有对应旧区块；都不是试点接口覆盖范围。 |
| 销售筛选 | “北辰工坊”、同一命中单号 SO-20261118-001 | 旧仅关键字；新同时有状态/日期；旧 netAmount 与新模拟含税金额口径不可等同。 |
| 单据详情 | 同订单 | 旧商品行展开，新履约抽屉；旧无可比履约时间线，新无相同单价明细。 |
| AI 查询 | 同原始问题、1 条、同单号和 18/24 | 旧普通响应文本，新有只读、来源和单号入口；不把澄清/草稿或真实 SSE 算成对比结果。 |
| 审批 | 同海岬设备/标准组件/12 件/18,600，待审批 | 旧悬浮侧栏“批准并执行”，新独立队列、风险及双状态；队列总数与回执无同口径对照。 |

## 试点与 Git 边界、未覆盖项

- [试点契约](pilot-api.yaml) 对照 `DataAnalyticsControllers.cs:20–27`、`DataAnalyticsServices.cs:42–47`：直接返回实体，按 StatDate 倒序读一行；无行抛 KeyNotFoundException，`GlobalExceptionHandler.cs:37,68` 映射 404。旧聚合 `overview` 在 Controller 117–125、158–170 捕获无快照转刷新，服务在 118 等处保存；`refresh-all` 是 137 处 POST。两者均不纳入试点，不能用其实现 404 回补。默认鉴权按 `WebApi/Program.cs:73–95` 静态核对；策划的灰度访问策略不等于已有租户级授权，错误媒体类型和实际序列化待采样。
- QA 启动时已有 6 个跟踪文件改动（.gitignore、docker-compose.yml、AI 的 DI/向量存储、WebApi ChatController/Program）及交付目录外 7 个未跟踪文件（.env.example、.workbuddy 三份、AGENTS、repowiki 和新增 Embedding Service）。未将它们归入交付，也未清理。Git 未暂存任何文件；所分配的 QA 写入仅本报告，临时检查脚本不入仓。路径内 `git diff --check` 无输出，但原交付为未跟踪文件，不能用该命令证明它们的内容正确。
- **未验证**：Java/.NET HTTP 真实正常/404/鉴权/故障/JWT 和响应媒体类型；SQL Server 权限、DDL/DML 量、精度/时区/索引、事务与单写者交接、跨域对账与租户隔离；真实订单分页、RAG、SSE 断流、MCP、审批权限撤销/过期/并发/幂等与持久审计；实际阈值、性能、切换、回滚、RTO/RPO；跨浏览器、真实触控设备、人工读屏和完整 WCAG。按阶段在获准的隔离环境补证，设计审查不授权进入生产。
