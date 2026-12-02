# 订单行产品名来源

日期：2026-11-27。只说明来源和显示口径。没有改订单接口、Java 查询或销售页。

## 结论

明细表 `SalesOrderItems` 没有产品名列。名称只在 `Products.ProductName`，通过 `ProductId` 关联。现行列表没有做这个关联，所以 `productName` 是 JSON `null`，销售页展开行的「产品」单元格是空的。

这不是 Java 少返回了一个字段。已签的 G2 对照把两边都是 `null` 判为通过。

## 现行行为

`.NET` 的 `GetSalesOrdersAsync` 加载了 `Customer` 和 `Items`，没有加载 `Items.Product`。项目也没有启用延迟加载。`SalesOrderItemDto.FromEntity` 写的是 `item.Product?.ProductName`，导航为空时就是 `null`。客户名能出来，是因为客户做了关联。

Java 的订单列表同样只关联客户和明细。`SalesOrderItems` 选出 `ProductId`、数量和金额，不选产品名。`SalesOrderRow.productName` 没有赋值，序列化成 `null`。

已签契约 `p2-sales-order.yaml` 里，`productName` 是可空字符串，也不在必填字段里。数量、单价和行金额照常返回。

销售页展开行只读这一字段，不会用同页已经拿到的产品目录去补名。

## 如果以后要补名

字段形状保持可空字符串，不新增列，也不改金额字符串。名称只取当前产品目录：

- `SalesOrderItems.ProductId = Products.Id`
- 同一 `TenantId`
- `Products.IsDeleted = 0`

产品已删除、不存在，或租户对不上时，继续返回 `null`，页面继续留空。明细上没有下单时的名称快照，所以补出来的是产品现在的名字。产品改名后，旧订单会显示新名字。这一点必须单独接受，不能当成历史快照。

只改 Java 会和现行 .NET 不一致，也会让已签的成对对照失败。前端私下用产品目录补名，同样会让页面和接口口径分开，而且产品列表最多 200 条，目录里没有的行仍是空的。

2026-11-27 已决定补这三列，但只加在 PostgreSQL，不改现有 SQL Server：

- `SalesOrderItems.ProductNameAtOrder`
- `SalesOrderItems.ProductCodeAtOrder`
- `SalesOrderItems.UnitAtOrder`

列在 Flyway `V1__erp_schema_from_sqlserver.sql`，schema 是 `erp`。新下单时由写入方复制当时的名称、编码和单位，之后产品改名或删除都不回写。从 SQL Server 复制来的 3059 行这三列都是空。已签的 SQL Server 读取仍返回 `productName: null`，销售页先不改。Java 查询还没有改读 PostgreSQL。
