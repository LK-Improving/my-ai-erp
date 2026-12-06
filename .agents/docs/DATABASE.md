# 数据存储

正式运行使用 PostgreSQL（schema `erp`，由 Flyway 维护）。`sqlserver` 为历史兼容只读 profile，不建表、不跑迁移，`spring.sql.init.mode=never`。

启用 `sqlserver` 时，连接只来自环境变量，仓库不保存默认地址、账号或口令：

- `ERP_SQLSERVER_URL`
- `ERP_SQLSERVER_USERNAME`
- `ERP_SQLSERVER_PASSWORD`

`SPRING_DATASOURCE_*` 也会覆盖。不要把任何数据库口令或生产连接串写入本工程。

## PostgreSQL

移动端客服库和 ERP 以后用同一个 PostgreSQL。ERP 表在 schema `erp`，移动端表留在 `public`。Flyway 只在 `postgres` profile 执行，并且不能和 `sqlserver` 同时启用。历史表是 `erp.flyway_schema_history`。

连接同样只来自环境变量：

- `ERP_POSTGRES_URL`
- `ERP_POSTGRES_USERNAME`
- `ERP_POSTGRES_PASSWORD`

脚本在 `backend/src/main/resources/db/migration/`。V1 按 EF 快照建 52 张表，并在 `SalesOrderItems` 增加下单时的名称、编码和单位。V2 补上快照里还没有、但现行 SQL Server 已经存在的 `ConversationSessions` 和 `ToolApprovalRequests`。V3 只在 schema `erp` 建 `LoginAccounts`，口令列是 bcrypt，租户是销售订单已有的 UUID。生成 V1 的程序是 [generate_erp_schema.py](../../docs/delivery/java-react-refactor/postgres/generate_erp_schema.py)。V1 和 V2 已经执行过，不要覆盖那两个文件。

2026-11-27 已把开发 SQL Server 的行复制到本机共享库的 `erp`。复制程序只对 SQL Server 执行 `SELECT`，见 [copy_sqlserver_rows.py](../../docs/delivery/java-react-refactor/postgres/copy_sqlserver_rows.py)。订单行上的三列快照当时没有历史值，复制后仍是空。2026-11-28 起，Java 销售和主数据只读查询这个 schema，不再走 SQL Server。

## Java 实际读取的表

来源是 Mapper 中的 SQL。启用 `postgres` 后，这些语句查询 schema `erp`。

| 表 | 用途 | 代码 |
| --- | --- | --- |
| `SalesDashboards` | 最新一条销售快照 | `backend/src/main/java/com/ainativeerp/mapper/sales/SalesSnapshotMapper.java` |
| `SalesOrders` | 当前租户未删除订单 | `SalesOrderMapper.java` |
| `SalesOrderItems` | 订单行 | 同上 |
| `Customers` | 订单上的客户名称 | 同上 |

查询带租户条件和 `"IsDeleted" = FALSE`。订单行上的 `productName` 读取 `ProductNameAtOrder`，不连接产品表。已复制的行这一列仍是空。
