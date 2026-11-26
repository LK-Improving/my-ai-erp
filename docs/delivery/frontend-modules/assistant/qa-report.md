# AI 助手与审批独立验收报告

## 状态：hand_back / 未完成

默认单测 **103/103、exit 0**；全局浏览器 **17/17**、销售 **11/11**、ERP **21/21**，分别 exit 0；真实默认 Vite 生产构建 exit 0。助手专用浏览器末次 **19/21、exit 1**：旧、新全页的 `meta + content + done` 场景均未保留期望回复，详见 QA-AI-01。该既有问题已通知 Lead，修复范围尚未获授权；任务不关闭、不把失败写成通过。

**hand_back_reason：** `my-ai-erp/frontend/src/pages/AIAssistantPage.jsx:57-95,118-135` 的全页流与历史加载交互存在旧版同样的响应覆盖现象，需要 Lead 决定修复范围并由原开发处理。

## 实际命令与结果

Windows；Node 24.22.2、Vite 5.4.21、Vitest 4.1.9、Python 3.13.14、Playwright 1.64.1、Chromium 156.0.8078.4；1440×1000、light、zh-CN。每项独立运行，无并发压力：

```bash
# 仓库根目录
PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-modules/assistant/assistant_parity.py
PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py
# 销售、ERP：各复制对应原脚本至系统临时目录，仅改 ROOT 和截图输出目录后执行
PYTHONUTF8=1 python <tmp>/sales_parity.py
PYTHONUTF8=1 python <tmp>/erp_parity.py
# my-ai-erp/frontend
PYTHONUTF8=1 npm test
node --input-type=module -e 'import {mkdtempSync,rmSync} from "node:fs";import {tmpdir} from "node:os";import {join} from "node:path";import {spawnSync} from "node:child_process";const d=mkdtempSync(join(tmpdir(),"qa-assistant-build-"));try{let r=spawnSync(process.execPath,["node_modules/vite/bin/vite.js","build","--outDir",d,"--emptyOutDir"],{stdio:"inherit"});console.log("REAL_BUILD_EXIT",r.status);process.exitCode=r.status??1}finally{rmSync(d,{recursive:true,force:true});console.log("CLEANUP",d)}'
```

| 项目 | 实际结果 |
| --- | --- |
| 助手专用旧/新浏览器 | **19 通过、2 失败，exit 1**；失败为旧/新全页正常流内容；其余旧/新会话、侧栏、审批场景通过。前几次测试脚本的控件定位问题已修正，不能计作产品缺陷。 |
| 既有全局 | **17/17、exit 0**；45 旧受控文件映射，24 相同、21 项已授权差异，无缺失。为本次助手抽取将助手页面和组件列入授权差异；旧“AI 页面仅 import 变化”断言已不再适用。 |
| 销售 | **11/11、exit 0**；截图输出至临时目录。 |
| ERP | **21/21、exit 0**；截图输出至临时目录。 |
| 全量 Vitest | **15 文件、103/103、exit 0**；其中 `readEventStream.test.js` 3 项覆盖分块 UTF-8、事件顺序、未终止行、abort。 |
| 默认生产构建 | **exit 0**；临时输出已删；压缩 JS 1,441.50 kB（gzip 449.17 kB），Vite 提示超过 500 kB。 |

## REQ → 场景 → 结果

| 场景 | 结果 |
| --- | --- |
| 全页正常 SSE：meta + content + done | **失败（旧/新）**：模拟回复未保留，见 QA-AI-01。 |
| 全页 SSE error | **通过（旧/新模拟）**：显示模拟错误；非真实模型。 |
| 侧栏 SSE content/error | **通过（旧/新模拟）**：显示模拟回复/错误，记录 1 次拦截 POST。 |
| 侧栏请求中途新对话 | **通过（旧/新模拟）**：悬挂流后新对话，浏览器观察请求 abort，无额外流请求。 |
| 会话历史/创建/改名/删除 | **通过（旧/新模拟）**：选择历史、改名、删除确认取消不发 DELETE、确认删除和新建均触发对应拦截请求。 |
| 审批批准/拒绝成功/失败 | **通过（旧/新模拟）**：四种组合均验证单次 POST、Bearer、意见 body；成功移除模拟项，503 显示错误并保留项。审批按钮本身无二次确认弹窗；此操作不代表真实服务端执行。 |
| 分块与末帧 | **组件模拟通过**：新增流解析单测分割 UTF-8 字节并验证 meta/content/progress/done/error 顺序；浏览器本轮 `route.fulfill` 为整段响应，未真实分块传输。 |
| 服务端鉴权/审批/审计/模型 | **未验证**：前端模拟请求与 UI 无法证明服务端权限、幂等、审计、工具调用或模型行为。 |

## QA-AI-01 — P1：全页 meta 改会话 ID 后历史加载覆盖流回复（旧版同样存在）

- **状态**：未修复、未复验修复；Lead 确认旧新调用链均有该边界，范围授权待决定。
- **复现**：执行上述助手脚本；全页加载完成后发送“测试问题”，拦截 `/api/chat/stream` 返回 `meta(conversationId=stream-1) → content(模拟) → content(回复) → done`；拦截新 ID 历史返回空列表。期望看到“模拟回复”，实际旧/新末次均显示欢迎语而等待回复失败；专用脚本 exit 1，19/21。
- **位置**：新 `src/pages/AIAssistantPage.jsx:57-95,118-135`；旧 `frontend/src/pages/AIAssistantPage.jsx` 相应的 history effect 与 meta 处理。**可能机制**：meta 更新 ID 后触发 history effect，空历史响应覆盖当前消息；具体时序与服务端返回未知，不声称已证明所有时序。
- **建议**：由原开发在获准范围内处理流与历史响应的归属/竞态，再复跑旧/新模拟、真实分块和会话切换；本 QA 不改业务代码。

## 已知边界与安全限制

- `readEventStream.js:6-20` 只消费以 `data: `（含空格）开头且以换行结束的行；末尾未换行残留被丢弃，`done` 不主动 break，错误 JSON 被忽略。这是旧实现保留行为，单测有证据，不是本次已修复。
- 全页未见显式停止按钮；侧栏新会话可 abort（已模拟）。真实服务端中止、断网及会话持久化未验证。
- `ApprovalPanel.jsx:57-77,153-170` 旧/新均未见 in-flight 禁用或前端去重；快速重复点击可能产生重复 POST，**本轮未做并发浏览器实测**，服务端权限和幂等未验证，已报告 Lead。
- `utils/api.js:9-25` 先解析响应再处理 401；非 JSON 401 可能不清凭据，属旧版同样边界，本轮未实测。服务端认证、跨租户隔离、风险分级/确认/审计均不能由前端 mock 推断。

## Before / After 截图

- 全页 [Before](full-before.png) / [After](full-after.png)：同 fixture、视口、主题，均 SHA-256 `0b32cee407db64487b4520bba3bc70d73b55b809372afd68bcaf887e3aea2144`，字节相同。
- 侧栏审批 [Before](approval-before.png) / [After](approval-after.png)：同 fixture、视口、主题，分别 `b5f49ac91d5e535e0a40c5b6e0cf27ec10ca273696c54daa14c9c663e5c126f8` / `aaef73f97032ad10cfc30c115c09ba1c48900c55cb22630ddabe3f84900d9878`；目视内容/布局一致但 PNG 字节不同，不声称像素一致。

## 隔离、清理与未覆盖

旧应用只复制受控文件到本人临时目录并使用目标已安装依赖；新旧临时构建由无代理静态服务器承载，Playwright 导航前拦截全部 API/非本地来源。所有模拟 POST/PUT/DELETE 未到后端。末次助手端口 64700/61158、全局 56792/56794、销售 56311/55632、ERP 52371/63102 均报告线程关闭且事后无 LISTEN；浏览器、junction 和临时构建已关闭/删除，销售/ERP 临时脚本与截图已删除。未修改业务源码、依赖、旧目录或历史截图。

未验证真实多块浏览器网络流、非 JSON 401、审批重复点击、真实审批权限/审计/工具执行、会话服务持久化、生产模型、跨浏览器及移动端；未跑过的细项不标通过。
