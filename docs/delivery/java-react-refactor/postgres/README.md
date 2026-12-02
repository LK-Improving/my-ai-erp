# PostgreSQL schema erp

移动端客服和 ERP 共用一个 PostgreSQL。移动端表在 `public`。ERP 表在 `erp`。Flyway 历史表是 `erp.flyway_schema_history`。

`postgres` profile 才会执行迁移，并且不能和 `sqlserver` 一起开。默认启动和销售试点都不跑这些脚本。连接用 `ERP_POSTGRES_URL`、`ERP_POSTGRES_USERNAME`、`ERP_POSTGRES_PASSWORD`，仓库里不写默认口令。

| 版本 | 内容 |
| --- | --- |
| V1 | EF 快照里的 52 张表。`SalesOrderItems` 额外有下单时的名称、编码和单位。 |
| V2 | 快照尚未收录、现行 SQL Server 已有的 `ConversationSessions` 和 `ToolApprovalRequests`。 |

V1 已经在共享库执行。不要覆盖 `V1__erp_schema_from_sqlserver.sql`，下一处结构用新的版本号。`generate_erp_schema.py` 只用来对照 EF 快照，不负责连接数据库。

`copy_sqlserver_rows.py` 只对 SQL Server 发 `SELECT`，写入 `erp`。目标表里已有行时会停。口令从环境变量读取。订单行的三列快照没有历史值，复制后留空。

Java 的销售和主数据查询仍读 SQL Server。这次没有改开发代理，也没有改正式入口。
