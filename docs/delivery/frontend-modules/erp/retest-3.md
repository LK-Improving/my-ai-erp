# task-12 第 3 次独立复验

## 结论

**ready：一次同等五负载并发验证全部 exit 0**。ERP 浏览器 21/21、工作台 17/17、销售 11/11、默认 `npm test` 91/91、真实默认 Vite 生产构建成功。此结论针对本次执行条件，不宣称已证明前两次超时的全部根因或所有机器均稳定。真实 API、认证、模型、数据库及生产部署未验证。

## 实际运行条件和命令

Windows；Node 24.22.2、Vite 5.4.21、Vitest 4.1.9、Python 3.13.14、Playwright 1.64.1、Chromium 156.0.8078.4；浏览器 1440×1000、zh-CN、light。五个独立后台 bash job 在约 161 ms 内启动，各自 stdout/stderr 从开始重定向到临时完整日志，脚本退出码单独收集。与前次相同：ERP 和销售脚本仅在临时副本中替换 ROOT 与截图输出路径，避免覆盖历史图；场景、fixtures 和网络拦截未改。

```bash
# 仓库根目录，三个独立并发进程；<tmp> 为本次新建系统临时目录
PYTHONUTF8=1 python <tmp>/erp_parity.py > <tmp>/erp.log 2>&1
PYTHONUTF8=1 python my-ai-erp/docs/delivery/frontend-first/dashboard_parity.py > <tmp>/dashboard.log 2>&1
PYTHONUTF8=1 python <tmp>/sales_parity.py > <tmp>/sales.log 2>&1
# 工作目录 my-ai-erp/frontend，另两个独立并发进程
PYTHONUTF8=1 npm test > <tmp>/unit.log 2>&1
node --input-type=module -e 'import {mkdtempSync,rmSync} from "node:fs";import {tmpdir} from "node:os";import {join} from "node:path";import {spawnSync} from "node:child_process";const d=mkdtempSync(join(tmpdir(),"qa-erp-build-"));try{let r=spawnSync(process.execPath,["node_modules/vite/bin/vite.js","build","--outDir",d,"--emptyOutDir"],{stdio:"inherit"});console.log("REAL_BUILD_EXIT",r.status);process.exitCode=r.status??1}finally{rmSync(d,{recursive:true,force:true});console.log("CLEANUP",d)}' > <tmp>/build.log 2>&1
```

每项外层执行 `rc=$?; echo EXIT_CODE=$rc; exit $rc`；各项状态及完整日志摘录：

| 项目 | 退出码 | 实际日志摘要 |
| --- | --- | --- |
| ERP | 0 | `RESULT 21 passed, 0 failed`；旧/新缺 ID 均只拦截一次 `/api/PurchaseOrder` |
| 工作台 | 0 | `RESULT 17 passed, 0 failed`；dashboard 和助手复捕与历史哈希匹配 |
| 销售 | 0 | `RESULT 11 passed, 0 failed` |
| 默认 Vitest | 0 | `Test Files 12 passed (12)`；`Tests 91 passed (91)` |
| 真实构建 | 0 | `REAL_BUILD_EXIT 0`；临时输出清理 |

## 审查与证据

- `vite.config.js:8-14` 的测试配置设置 `maxWorkers: 1`，未设置 `testTimeout`；配置 SHA-256 `7ec2857654cb3a07c304fc18306b7ccb397449f2f636d252df07734e424a4247`。前轮三项指定 15000ms 和采购 warning/写次数断言的独立核查保留在 [第 2 次复验](retest-2.md#静态检查)。
- 本轮 ERP 浏览器真实渲染模拟的旧版误报和新版“订单已创建，但未提交审批”，均只创建一次、零提交；历史 [旧图](missing-id-before.png) / [新图](missing-id-after.png) 未覆盖。
- 16 张 ERP 临时截图 15 张与历史逐字节一致；不同的是 `missing-id-before.png`（本轮 SHA-256 `9afa3742abfadcc65ab599576cf8b2b48697873d8201f65e6e3ec400f6e2999f`，历史 `e98cf7a9e22b02ad18e5c6e5d97efca7fe2ea9836add688f9cd480330d7051ed`），目视看到旧误报 toast 同文案位置/动画时刻不同，不能声称字节一致；页面内容和提示断言通过。销售截图 2/2 与历史字节一致。
- 本次完整日志原位于 `C:\Users\LK\AppData\Local\Temp\dsh-win-bash-68580-9ebb4363\qa-task12-final-nfjmntys`；为遵守临时清理要求，提取以上可留存摘要后移除整个本人临时目录，故本文件是**精简证据**，不是完整原始日志。前两次失败详情未抹除，见 [主报告](qa-report.md#返工缺陷-qa-erp-01并发测试不稳定) 和 [第 2 次复验](retest-2.md)。

## 清理

ERP 静态服务 56493/59944、工作台 59937/59938、销售 56490/59941 均报告线程退出，junction 移除；浏览器关闭。真实构建输出 `qa-erp-build-Wnno82` 已由 wrapper 删除；事后上述端口无 LISTEN。所有 API 在导航前拦截，服务器无代理；未进行真实写入或部署。
