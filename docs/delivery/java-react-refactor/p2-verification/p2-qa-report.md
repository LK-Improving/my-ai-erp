# P2 订单与履约只读复跑

结论：**本轮冻结检查通过。** 出口码 0，`result=MEASURED_CHECKS_PASS`。脚本仍写 `G2=UNVERIFIED`，不代替阶段签署。业务代码没有修改。产品名、500 说明、非法日期标题和颠倒区间已按新口径判定，没有把不合格改成合格。

## 技能

code-review-expert、springboot-tdd、java-junit、playwright-cli、frontend-code-review 都未加载。本轮只复跑隔离脚本。

## 环境与命令

JAR `my-ai-erp/backend/target/ainativeerp-backend-0.0.1-SNAPSHOT.jar`，SHA256 `8AE5D0007750FDDDF02D5422F6030235EE5AB7E74DAFACE67E50D9105CD174BE`。基线镜像 `ainativeerp-p0-baseline:a6bc7aa`，ID `sha256:c8326c03296a5e2d203848125cb8e165b6ef2dd15315b71ea7f1baed3e644a20`。Java 运行镜像 `eclipse-temurin:21-jre`。没有映射宿主端口，没有使用生产地址或口令。

```powershell
pwsh -File my-ai-erp/docs/delivery/java-react-refactor/p2-verification/Invoke-P2Isolation.ps1 -JavaJar D:\Study\重点项目\AI\AiNativeERP\my-ai-erp\backend\target\ainativeerp-backend-0.0.1-SNAPSHOT.jar
```

| 项 | 实测 |
| --- | --- |
| 证据目录 | `C:\Users\LK\AppData\Local\Temp\ainativeerp-p2-261125193240f4a5` |
| 明细 | 同目录 `cases.jsonl`、`summary.txt` |
| 出口码 | 0 |
| 成对请求 | `batch=PASS count=15 failed=0` |
| 只读权限 | 两边四张表都是 `1,0,0,0,0,0` |
| 拒绝窗口 | `events=0,order_select=0,dml_ddl=0`，`product_sql_deny=0` |
| 跨租户窗口 | `events=7,order_select=1,dml_ddl=0`，谓词不合格 0，`product_sql_cross=0` |
| 允许读取 | `events=18,order_select=5,dml_ddl=0`，`product_sql_allow=0` |
| 整轮 | `events=60,order_select=19,dml_ddl=0`，`product_sql_round=0` |
| 夹具散列 | 前后都是 `orders=4:C49B17AE3FA0DCBFE6305B6506AC57ADCEAE779A4F41C3F8554FDF61E0F170B6;items=2:4E499121B4FC19A493712AD6BCED0E47A145E078AE6EE87B5CF201AEA55D9411` |
| 端口与清理 | `published_port=none`。复查没有 `erp-p2-` 容器或网络 |

跨租户语句开头含 `TENANTID`，没有 `PRODUCTS` 或 `PRODUCTNAME`：

`SELECT O.ID AS ID, O.ORDERNUMBER AS ORDERNUMBER, O.STATUS AS STATUS, O.CREATEDAT AS CREATEDAT, O.UPDATEDAT AS UPDATEDAT, O.TENANTID AS TENANTID FROM SALESORDERS O WHERE O.ID = CAST( @P0 AS UNIQUEI`

## 本轮新增核对

| 口径 | 结果 |
| --- | --- |
| 明细 `productName` 两边为 null | 通过。列表用例没有产品名失败 |
| SQL 不出现 products / productname | 通过。四个审计窗都是 0 |
| 缺单、已删除 500，说明为「订单不存在: 」加请求中的标识 | 两边通过。已删除标识 `66666666-6666-4666-8666-666666666663`，未知标识 `88888888-8888-4888-8888-888888888888` |
| 非法日期 400，问题 JSON，标题为英文校验句 | 两边状态、类型和标题通过 |
| 颠倒区间 200 空数组 | 两边都是 200、2 字节、正文 `[]` |
| 跨租户旧 200 带单、Java 500 不带单号 | 已批准差异，本轮仍如此，没有算失败 |

Java 跨租户说明是 `订单不存在: 66666666-6666-4666-8666-666666666664`，正文没有 `P2-SO-OTHER`。旧接口这一次是 200，371 字节，包装里带有单据。

## 仍存在的差异

这些没有算进失败。

1. **已批准：跨租户。** 旧接口 200 并返回单据。Java 500，说明只有请求里的标识，没有对方单号。两边写入都是 0，Java 语句带 `TenantId`。
2. **履约 200 的包装。** Java 只有 `success=true`、`message=null`、`data`。旧接口另外有 `errorCode=null`。部分履约 473 字节对 490 字节，无明细 271 字节约为同样差距。
3. **HS384。** Java 401、0 字节。旧接口 200、978134 字节。
4. **未批准身份。** Java 403，`无权访问` / `无权读取销售订单`。旧接口 200。
5. **成功响应的媒体类型空格。** Java 是 `application/json;charset=utf-8`。旧接口是 `application/json; charset=utf-8`。
6. **非法日期的媒体类型空格和其余字段。** 两边标题都是 `One or more validation errors occurred.`。Java 实际是 `application/problem+json;charset=utf-8`，还带 `detail=日期格式或区间无效`、`instance`、`timestamp`。旧接口是 `application/problem+json; charset=utf-8`，字段为 `type,title,status,errors,traceId`，没有这条中文说明。判定认的是问题 JSON 加 UTF-8 和标题，没有把分号后的空格当成失败。
7. **500 的追踪号和时间。** 标题和说明两边一致。Java 的 `traceId` 是短值，时间到秒并带 `Z`。旧接口的追踪号更长，时间带小数且没有 `Z`。

## REQ → 结果

| 需求 | 结果 |
| --- | --- |
| REQ-02 / REQ-05 列表、履约、金额、日期、状态、上述新口径 | 通过 |
| REQ-06 只读、拒绝零查询、整轮零写入 | 通过 |
| 界面，以及 Draft/Processing 以外的步骤分支 | 未覆盖 |

## 缺陷

没有按本轮口径失败的项。
