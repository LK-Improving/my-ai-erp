# P1 隔离对照与回切

只验证隔离合成环境里的 `GET /api/SalesDashboard/latest`。不读取真实数据、现有容器配置或生产地址。脚本不会签署 G1：成对冷启动没有可信测量，完整对照要等 Lead 给出的试点 JAR。

## 复跑

准备检查（不启动 SQL Server，不给通过结论）：

```powershell
pwsh -File my-ai-erp/docs/delivery/java-react-refactor/p1-verification/Invoke-P1Isolation.ps1 -PrepareOnly
```

试点 JAR 就绪后：

```powershell
pwsh -File my-ai-erp/docs/delivery/java-react-refactor/p1-verification/Invoke-P1Isolation.ps1 -JavaJar <Lead 构建的 JAR 路径>
```

`-JavaJar` 必填，不会默认使用骨架包。基线镜像默认 `ainativeerp-p0-baseline:a6bc7aa`，且必须等于已签认的 `sha256:c8326c03296a5e2d203848125cb8e165b6ef2dd15315b71ea7f1baed3e644a20`。每次运行使用新的内部网络和容器名，结束时只清理本次创建的容器和网络。证据写在 `%TEMP%\ainativeerp-p1-<runId>\summary.txt`，口令不写入该文件。

Java 运行镜像默认 `eclipse-temurin:21-jre`。本机没有时，完整运行会拉取这个公开镜像；准备检查只记录缺失。

## 场景

`p1_probe.py plan-count` 规划 149 组成对请求，另有独立性能样本。403 只要求 Java 返回 OpenAPI 的 JSON，并要求旧接口仍是 200、404 或 500，用来证明 403 是新增策略。500 的 `detail` 明文不要求相同。

| 阶段 | 身份 | 次数 | 预期 |
| --- | --- | --- | --- |
| populated | approved-a / approved-b | 30 / 10 | 两边 200，16 个字段、类型、数值和日期字符串一致 |
| populated | stranger、大小写、租户不符、角色或通配、仅 unique_name、缺 Name、缺 TenantId、仅 sub | 8 / 各 4 | Java 403；旧接口 200 |
| populated | 匿名、坏签名、过期 1 小时、错误签发方、错误受众、alg none | 6 / 4 / 4 / 3 / 3 / 3 | 两边 401，空体，无 Content-Type，Bearer 质询 |
| populated | HS384 | 3 | 旧接口直连 200；Java 直连 401，空体、Bearer、无快照 SQL。回切入口在切换前后都是 401 且不转发 |
| populated | 过期 30 秒（approved-a） | 4 | 两边仍为 200，对齐旧版 5 分钟时钟偏移 |
| boundary | approved-a | 15 | 两边 200；金额 `9999999999999999.99`，空产品字符串，趋势 2000 字符 |
| empty | approved-a / stranger | 12 / 4 | 批准身份两边 404；未批准身份 Java 403、旧接口 404 |
| missing | approved-a / stranger | 8 / 4 | 批准身份两边 500，不比较 detail；未批准身份 Java 403、旧接口 500 |

性能样本独立于这 149 次：每边预热 4 次，再以 4 并发跑 40 次。热态阈值是 Java p95 不超过旧接口的 1.20 倍，且 5xx 比例不更高。这组热态样本不拿来充当冷启动。

冷启动另跑两轮，每轮都新起进程。旧服务那一轮会临时恢复启动所需的库权限，等进程就绪后立刻收回，只留快照 SELECT，再用管理员把同一份合成快照写回去。然后才测第一个实际查询、语句里的 DDL/DML 是否为零，并分别记录进程启动耗时和该次查询耗时。Java 账号始终不加库主权限。准备检查不执行这些轮次。

身份使用合成值 `pilot.reader@tenant-a` 和 `other.reader@tenant-b`。用户名只认长 URI `http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name`，再加 `TenantId` 的精确组合。旧登录实测令牌含这个长 URI 和 `TenantId`，不含 `unique_name`。只带 `unique_name` 的令牌是 403 负例。令牌里同时放 Admin 角色、`permission=*` 和无关 `sub`，这些都不能放行。

直接比较里，有效但未批准的身份仍是 Java 403、旧接口 200/404/500。这只说明 403 是新增策略，不能当作回切通过。

回切入口只在本次内部网络监听，不映射主机端口。它用本轮合成密钥做常量时间 HS256 验签，并核对签发方、受众、过期和精确的方法与路径。未认证返回空 401 和 Bearer 质询，不转发。签名有效但不在批准清单中返回 403，不转发，回切前后都一样。回切用同一个批准身份，前后都应为 200；响应头 `X-P1-Upstream` 和入口日志要分别出现 `java` 与 `dotnet`。overview、refresh、带查询字符串的路径，以及去掉测试头的请求，一律在入口拒绝。

## 出口码

| 码 | 含义 |
| --- | --- |
| 0 | 准备检查通过，或完整运行里已执行的检查通过。这不是 G1 通过 |
| 1 | 已执行的检查有失败 |
| 2 | 环境或 JAR 未就绪 |

完整运行即使出口码为 0，摘要仍写 `G1=UNVERIFIED`。
