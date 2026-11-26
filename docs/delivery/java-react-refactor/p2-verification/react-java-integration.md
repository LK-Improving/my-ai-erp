# P2 React 与 Java 隔离联调

结论：**金额字符串复验通过。** Java 原文里的金额是带引号的两位小数字符串，浏览器合计是 `10,000,000,000,000,099.54`，不再是 `10,000,000,000,000,100.00`。脚本出口码 1，只剩「产品目录第一页没有 `P2 Product A`」这一项，与金额无关，不改变本轮结论。

没有修改业务代码。没有用 mock。合成令牌不写入报告。

## 技能

加载了 `playwright-cli`。本机没有该命令，隔离浏览器使用 `mcr.microsoft.com/playwright:v1.49.1-jammy` 的 Chromium 和同版本 `playwright@1.49.1`。视口 1440×900。页面请求没有被改写。金额原文是浏览器收到的响应体。

## 环境与命令

Docker Engine 29.6.2。基线镜像 `ainativeerp-p0-baseline:a6bc7aa`，ID `sha256:c8326c03296a5e2d203848125cb8e165b6ef2dd15315b71ea7f1baed3e644a20`。Java 运行镜像 `eclipse-temurin:21-jre`。

JAR `my-ai-erp/backend/target/ainativeerp-backend-0.0.1-SNAPSHOT.jar`，SHA256 `6F5CA40E9CCC0F93AFEC952C1C9ECF9873A91D073198E64194B5DBD817FF97A2`，与 Lead 给出的哈希一致。

前端重新执行 `pnpm run build`，出口 0。构建树哈希 `0da7fdfa728a57d15cec8889d3c83eba857158bca4a10dca2b348723ab533fbd`。`money-BlCjpjcj.js` 的 SHA256 是 `5e940387168487e560e5b92098dd57b8093434a4e192ecd6f51760613923342c`。工作台脚本 `Dashboard-CYRJhzjB.js` 为 `17198c45d80c5e214c56cbbe185a2164f1ec0c1fca88b67006fe794b07e257d3`。销售脚本 `Sales-5va-I82J.js` 为 `b82f780fd3629936ec904411953f439455cb0008c8a326a355a920878dc77e64`。

内部网络不映射宿主端口。关闭开关时 `/api` 全部到旧服务。开启时快照、订单和履约到 Java，客户与产品仍到旧服务。

```powershell
pnpm --dir my-ai-erp/frontend run build
pwsh -File my-ai-erp/docs/delivery/java-react-refactor/p2-verification/Invoke-P2ReactIsolation.ps1 -JavaJar D:\Study\重点项目\AI\AiNativeERP\my-ai-erp\backend\target\ainativeerp-backend-0.0.1-SNAPSHOT.jar
```

| 项 | 实测 |
| --- | --- |
| 证据目录 | `C:\Users\LK\AppData\Local\Temp\dsh-win-bash-122576-3444ec42\ainativeerp-p2react-2611252122556626` |
| 原文与页面 | 同目录 `populated.json`、`money-extract.txt`、`gateway.jsonl` |
| 截图 | `shots/on-dashboard.png`、`shots/on-sales-sales.png` |
| 脚本出口 | 1，失败项仅 `on-visible-customer-product` |
| 端口与清理 | `published_port=none`。该次标签下没有残留容器或网络 |
| 夹具计数 | 播种后 `dash=1;openOrders=2`，浏览器阶段后不变 |

## 金额原文

开启开关后，浏览器收到的快照原文是：

`"totalOrderAmount":"12500.25"`，`"growthRate":"-2.50"`。

订单列表原文含 `"netAmount":"99.55"` 与 `"netAmount":"9999999999999999.99"`，以及 `"totalAmount":"100.50"`、`"grossMargin":"20.10"`、`"grossMargin":"-9999999999999999.99"`、`"unitPrice":"50.25"`、`"lineTotal":"80.00"`。

这些金额字段都是双引号里的定点两位小数。原文里没有 `"totalOrderAmount":9999` 这种无引号形态，也没有科学计数法。订单数量 `totalOrders`、明细 `quantity` 仍是 JSON 数字，不属于金额字段。

## 页面

| 用例 | 结果 | 证据 |
| --- | --- | --- |
| 销售合计 | 通过 | `data-sales-total="10000000000000099.54"`。可见文字是 `¥ 10,000,000,000,000,099.54`。截图同一行，不是 `10,000,000,000,000,100.00`。99.55 与 9999999999999999.99 相加就是 10000000000000099.54 |
| 工作台本月销售额 | 通过 | 接口字符串 `12500.25`，页面是 `12,500.25元`，千分位和两位小数与该字符串一致。截图同时有订单 42 单、数据日期 2026-06-03 |
| 关闭开关走旧服务 | 通过 | `GET /api/Dashboard/overview` 与 `GET /api/SalesOrder` 都是 200、dotnet。订单原文是无引号数字，例如 `"totalAmount":278111.71`、`"netAmount":314266.23`。这是已知差异，不算失败 |
| 403 | 通过 | 快照与订单列表都是 403、java。页面为「无权访问仪表盘数据 / 无权限」和「加载销售数据失败: 无权访问」 |
| 404 空快照 | 通过 | latest 404、java。「暂无销售看板数据」「无数据」。没有 12,500.25，没有刷新 POST |
| 空订单 | 通过 | 订单列表 200、java。订单数 0，表内 `No data` |
| 履约展开 | 通过 | 两种开关都是 `GET /api/SalesOrder/66666666-6666-4666-8666-666666666661/fulfillment` 200。开启时上游 java，关闭时上游 dotnet。页面都有「履约进度：Processing」和三行步骤 |
| 零刷新写 | 通过 | 全轮没有非 GET，也没有 `refresh-all` 或 `SalesDashboard/refresh` |

脚本没通过的 `on-visible-customer-product` 仍是产品目录第一页看不到 `P2 Product A`。订单行已经显示 `P2 Customer A`。两边明细的 `productName` 都是 `null`，展开行的产品单元格因此是空的，数量 2、单价 ¥50.25、金额 ¥80.00 可见。这不是本轮金额判定的失败。
