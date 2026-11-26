# 前端 Java 试点开关

浏览器只在隔离环境里把工作台和销售只读切到 Java。默认关闭，关闭时请求与未接试点前相同。开关不改共享传输，也不拆开发代理。

## 开启

在前端源站的控制台执行后刷新页面：

```js
localStorage.setItem('erp.javaPilot', 'on')
```

只有这个键精确等于 `on` 才启用。其它值、空字符串、没有这个键，或浏览器拒绝读写本地存储，都保持关闭。不使用构建期变量。

## 关闭与回退

```js
localStorage.removeItem('erp.javaPilot')
```

刷新后回到旧路径。关掉开关本身不会调用 `POST /api/Dashboard/refresh-all`。

| 页面 | 关闭 | 开启 |
| --- | --- | --- |
| 工作台首次进入 | 只发 `GET /api/Dashboard/overview` | 只发 `GET /api/SalesDashboard/latest` |
| 工作台读取失败 | 沿用旧口径：非 401/403 的失败可补一次 `refresh-all` 再读 overview | 不发 `refresh-all`，也不改去 overview |
| 工作台「刷新数据」 | `POST /api/Dashboard/refresh-all` 后重新 `GET /api/Dashboard/overview` | 再发一次 `GET /api/SalesDashboard/latest` |
| 工作台 5xx 的「重试读取」 | 按旧口径重读 overview | 再发一次 `GET /api/SalesDashboard/latest` |
| 销售页进入 | `GET /api/SalesOrder`、`GET /api/Customer?pageSize=200`、`GET /api/Product` | 订单路径仍是 `GET /api/SalesOrder`；客户与产品仍是上面两条旧路径 |
| 展开订单行 | `GET /api/SalesOrder/{id}/fulfillment` 一次 | 同一路径，展开一次只发一次 |

## 联调时看这些请求

1. 开发服务器仍把同源 `/api` 转到单一上游（`API_PROXY_TARGET`，默认 `http://127.0.0.1:5000`）。开关不按路径分流。要对上 Java，由环境把下列 GET 送到 Java，其余仍送到旧服务。只把代理指到 Java 时，客户、产品和写操作会打到没有这些接口的进程。
2. 登录仍走旧 `POST /api/auth/login`。随后把 `erp.javaPilot` 设为 `on` 并刷新。
3. 打开工作台。预期只有 `GET /api/SalesDashboard/latest`，带登录得到的 Bearer。有快照时销售金额、订单数、客户数和统计日来自该响应；没有快照时是 404。
4. 打开销售页。预期三个 GET，订单仍是 `/api/SalesOrder`。展开一行，预期再增加一次 `GET /api/SalesOrder/{id}/fulfillment`。
5. 在网络记录里确认没有 `POST /api/Dashboard/refresh-all`，也没有 `GET /api/Dashboard/overview`。

失败时页面直接按状态显示，不自动再请求：

| 状态 | 页面 |
| --- | --- |
| 403 | 显示无权限。工作台不提供「重试读取」。销售履约再次展开同一行也不再请求。会话保留。 |
| 404 | 显示无数据。工作台文案为「暂无销售看板数据」，不把指标画成 0。履约行显示「无数据」，订单明细仍在。 |
| 401 | 共享传输清掉本地 `token` 与 `user`。页面不补写。 |

## 已知限制

库存、生产和财务没有 Java 来源。开关打开时这三块显示「未获取到数据」，不能当成已迁移。

客户目录、产品目录、建单、提交、审批、启动履约和 AI 分析仍走旧接口。Java 这一阶段只读销售快照、订单列表和履约详情。

上面的页面用例用模拟响应核对请求和状态，不是对试点 JAR 的真实联调。
