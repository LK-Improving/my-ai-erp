# P1 隔离验证报告

结论：**本轮实测检查通过。** 第 2 次用同一 JAR 全量复跑，149 组按冻结后的各自契约全部通过，出口码 0。脚本摘要仍写 `G1=UNVERIFIED`，因为它不代替阶段签署；API 闸门证据已经齐。

第 1 次在 HS384 仍被当成两边都要 401 时，结果是 146/149。那 3 组失败已由用户批准为新旧差异，本轮按差异验收，不再算失败。

## 技能

| 技能 | 结果 |
| --- | --- |
| code-review-expert | 第 1 次已加载并只读审查，结论 COMMENT，没有 P0/P1。本轮没有新的业务改动，未再改业务代码。 |
| java-junit、springboot-tdd、playwright-cli、frontend-code-review | 未加载。本轮只复跑隔离脚本。 |

## 环境与命令

两轮都使用 JAR `my-ai-erp/backend/target/ainativeerp-backend-0.0.1-SNAPSHOT.jar`，SHA256 `7DC49F492C74ADCB031D320FE70791147732E8BC50EB683B6FA9988A6F30BA1C`。基线镜像 `ainativeerp-p0-baseline:a6bc7aa`，ID `sha256:c8326c03296a5e2d203848125cb8e165b6ef2dd15315b71ea7f1baed3e644a20`。Java 运行镜像是本机已有的 `eclipse-temurin:21-jre`。Docker Engine 29.6.2。

```powershell
pwsh -File my-ai-erp/docs/delivery/java-react-refactor/p1-verification/Invoke-P1Isolation.ps1 -JavaJar D:\Study\重点项目\AI\AiNativeERP\my-ai-erp\backend\target\ainativeerp-backend-0.0.1-SNAPSHOT.jar -JavaRuntimeImage eclipse-temurin:21-jre
```

| 轮次 | 证据目录 | 出口码 | 摘要 |
| --- | --- | --- | --- |
| 第 1 次 | `C:\Users\LK\AppData\Local\Temp\ainativeerp-p1-261125182759d231` | 1 | `result=MEASURED_CHECKS_FAIL`，149 组失败 3 |
| 第 2 次 | `C:\Users\LK\AppData\Local\Temp\ainativeerp-p1-261125183658e9dc` | 0 | `result=MEASURED_CHECKS_PASS`，149 组失败 0 |

第 2 次结束后按 `erp-p1-` 复查，没有残留容器或网络。

## 第 1 次结果（保留）

149 组通过 146，失败 3，全是 `populated/hs384` 第 1 到 3 次。当时预期两边都是 401。

| 侧 | 状态 | Content-Type | 体 | WWW-Authenticate |
| --- | --- | --- | --- | --- |
| 旧接口 | 200 | `application/json; charset=utf-8` | 359 字节 | 无 |
| Java | 401 | 无 | 0 字节 | `Bearer` |

同一次里，只读权限、403 零语句、热态、冷态、回切和清理都已通过。热态旧 p95 21 ms，Java p95 15 ms，上限 26 ms。

## 第 2 次结果

HS384 三组仍在 149 组里，不剔除。直连按各自契约验收：旧接口 200，Java 401。`populated.jsonl` 第 1 次重复的原文是旧接口 `status 200`、`application/json; charset=utf-8`、359 字节、无质询；Java `status 401`、无 Content-Type、0 字节、`WWW-Authenticate: Bearer`。`ok` 为 true。

| 检查 | 第 2 次实测 |
| --- | --- |
| 成对请求 | `paired_executed=149 failed=0`。populated 106、boundary 15、empty 16、missing 12，指纹都稳定；缺表时 `held=0 absent=1` |
| HS384 直连 Java 语句 | `audit_java_hs384=events=0,sales_select=0,dml_ddl=0` |
| 其他拒绝 | `audit_java_deny=events=0,sales_select=0,dml_ddl=0` |
| 允许读取 | `audit_java_allow=events=8,sales_select=2,dml_ddl=0` |
| 只读权限 | 两边 `sql_perms=1,0,0,0,0,0` |
| 热态原始 p95 | 旧 `perf_dotnet_p95=21`，Java `perf_java_p95=17`，`fiveXxRatio=0`，上限 26 ms，`perf_hot=PASS` |
| 冷启动与首查 | 旧进程 5136 ms、5137 ms，首查 123 ms、119 ms。Java 进程 9490 ms、9389 ms，首查 802 ms、963 ms。四轮审计都是 `sales_select=1,dml_ddl=0`，`perf_cold_paired=PASS` |
| 回切 | 批准身份前后 200。`rollback_ms=1101`。`rollback_hs384_before=401_not_forwarded`，`rollback_hs384_after=401_not_forwarded`。陌生身份和匿名也不转发。`gate_forwards=2 unexpected=0 targets=dotnet,java`，`gate_negatives=PASS` |
| 模式 | 默认、仅 sqlserver、仅 sales-pilot 都是 403 且未暴露快照。两个 profile 同时开启后匿名为 401 |
| 清理 | `cleanup_attempted`，复查无残留 |

成功响应的 Content-Type 仍按媒体类型和 charset 比较。旧接口是 `application/json; charset=utf-8`，Java 是 `application/json;charset=utf-8`。`application/problem+json` 没有放行。

## REQ → 用例 → 结果

| 需求 | 用例 | 第 1 次 | 第 2 次 |
| --- | --- | --- | --- |
| REQ-05 | 149 组，含 HS384 | 失败，146/149 | 通过，149/149 |
| REQ-05 | 403 为新增策略，HS384 为已批准差异 | HS384 当时未按差异验收 | 通过 |
| REQ-06 | 只读、零 DDL/DML、403 与 HS384 不查快照 | 通过 | 通过，HS384 语句数为 0 |
| REQ-06 | 热态 p95 与 5xx | 通过 | 通过 |
| REQ-06 | 两轮冷启动和首查 | 通过 | 通过 |
| REQ-06 | 回切，含入口上的 HS384 | 回切通过，入口未单列 HS384 | 通过，切换前后入口都是 401 且不转发 |
| REQ-01 | 界面 | 未覆盖 | 未覆盖 |
| REQ-02、REQ-03、REQ-04 | 非本次试点 | 未覆盖 | 未覆盖 |

## 未覆盖

界面联调。业务代码没有修改。
