# P2 订单与履约只读验收

只验证隔离合成环境里的 `GET /api/SalesOrder` 和 `GET /api/SalesOrder/{id}/fulfillment`。不读取真实数据、现有容器配置或生产地址。准备检查不启动 SQL Server，也不签署 G2。

契约见 [p2-sales-order.yaml](../p2-sales-order.yaml)。身份规则见 [G0 签认范围](../p0-baseline.md#g0-签认范围)。

## 复跑

准备检查：

```powershell
pwsh -File my-ai-erp/docs/delivery/java-react-refactor/p2-verification/Invoke-P2Isolation.ps1 -PrepareOnly
```

试点 JAR 就绪后：

```powershell
pwsh -File my-ai-erp/docs/delivery/java-react-refactor/p2-verification/Invoke-P2Isolation.ps1 -JavaJar <Lead 构建的 JAR 路径>
```

`-JavaJar` 必填，不会默认使用快照骨架包。基线镜像默认 `ainativeerp-p0-baseline:a6bc7aa`，且必须等于已签认的 `sha256:c8326c03296a5e2d203848125cb8e165b6ef2dd15315b71ea7f1baed3e644a20`。每次运行使用新的内部网络和容器名，不映射宿主端口。结束时只清理本次容器和网络。证据在 `%TEMP%\ainativeerp-p2-<runId>\summary.txt`，口令不写入该文件。

Java 运行镜像默认 `eclipse-temurin:21-jre`。本机没有时，完整运行会拉取这个公开镜像；准备检查只记录缺失。

## 夹具与场景

合成库在旧服务完成建库之后写入，不替换种子数据。三张本租户单据是部分履约、无明细、已删除；另有一张他租户未删除单据，用来观察跨租户。批准身份只有 `pilot.reader` 加租户 A 的 GUID。`other.reader` 加租户 B 不在批准清单。

| 场景 | 旧接口 | Java |
| --- | --- | --- |
| 批准列表、日期窗口 | 200，无包装数组；字段、金额刻度、日期字符串、状态名对照 | 200，且列表只含本租户未删除单据 |
| 部分履约、无明细履约 | 200，`ApiResponse` 包装 | 200，`success=true`、`message=null`、无 `errorCode`，步骤按冻结口径 |
| 匿名、坏签名 | 401，空体，无 Content-Type，Bearer 质询 | 同左 |
| HS384 | 记录实际状态 | 401，空体，Bearer，且无订单 SQL |
| 未批准、缺 Name、缺 TenantId | 已认证请求不是 403 | 403 JSON，且无订单 SQL |
| 已删除、未知单据 | 500，说明为「订单不存在: 」加请求中的标识 | 同左，标题仍是「服务器内部错误」 |
| 跨租户履约 | 200 并带出单据，已批准差异 | 500，说明只含请求中的标识，不带对方单号 |
| 非法日期 | 400，`application/problem+json; charset=utf-8`，英文校验标题 | 同左 |
| 起止日期颠倒 | 200 空数组 | 200 空数组 |

跨租户允许先按当前 `TenantId` 查询，语句必须同时带 `TenantId` 和 `IsDeleted=0`。这一窗断言零写入，不断言零查询。拒绝身份仍然必须零订单查询。

金额按两位小数比较。行金额使用库存列，不按数量乘单价重算。完整运行还会检查两边账号对四张表只有 SELECT，整轮 DDL/DML 为 0，拒绝窗口里订单相关语句为 0。

## 出口码

| 码 | 含义 |
| --- | --- |
| 0 | 准备检查通过，或完整运行里已执行的检查通过。这不是 G2 通过 |
| 1 | 已执行的检查有失败 |
| 2 | 环境或 JAR 未就绪 |

完整运行即使出口码为 0，摘要仍写 `G2=UNVERIFIED`。
