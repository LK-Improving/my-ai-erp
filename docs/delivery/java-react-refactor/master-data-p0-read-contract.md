# 基础 ERP P0：主数据只读契约冻结稿

日期：2026-11-27。范围只包括客户、产品、供应商、仓库、部门的现行只读行为。依据是父仓库 .NET 控制器、服务、实体和本目录前端调用方。没有改业务代码，没有跑服务，也没有做 .NET/Java 对照。

这是技术冻结稿。业务负责人尚未签字。确认前不要开始 Java 或前端实现。

销售试点 P0/P1/P2 不在本文重开。订单行产品名仍为空，来源见 [订单行产品名](order-line-product-name.md)。本文不改订单契约。

## 身份

五个控制器都没有自己的角色或权限特性。`Program.cs` 的 `FallbackPolicy` 要求已认证用户。请求带 Bearer JWT。未登录或令牌无效时由认证中间件拒绝，前端销售页已按 `401` 处理。

演示用户的 `TenantId` 声明是字符串 `demo-tenant`，不是 GUID。见 `AuthController`。声明名是 `TenantId`。本文不记录口令。

## 租户

| 实体 | 行上有 `TenantId` | 列表是否按租户过滤 |
| --- | --- | --- |
| 客户、产品 | 有。基类 `MultiTenantEntity`，唯一索引是 `(TenantId, 编码)` | 否 |
| 供应商、仓库、部门 | 无。基类是 `BaseEntity` | 否 |

客户 `GetCustomersAsync`、产品 `GetList`、供应商/仓库/部门 `GetListAsync` 的 LINQ 都没有 `TenantId` 条件。全局查询过滤器也没有租户条件。

因此本次冻结的只读契约不按租户裁剪。交接记录里「客户和产品按租户 GUID 过滤」是后来的 Java 意向，不是现行 .NET 行为。要加租户过滤必须另作差异签认。`demo-tenant` 也不能直接拿去对销售试点那种 GUID 租户。

## 软删除

`ErpDbContext` 对客户、产品、供应商、仓库配置了 `!IsDeleted`。这四个列表和按主键读取都不会返回已删除行。

部门实体有 `IsDeleted`，但没有这项全局过滤器，`GetListAsync` 也不排除已删除行。部门控制器没有删除动作。

仓库和供应商的删除实现是把 `IsDeleted` 设为 true，不是物理删除。这属于写入口，见文末登记。

## 响应形状

JSON 使用 ASP.NET Core 默认 camelCase。`Program.cs` 只额外设置了忽略循环引用，没有把枚举改成字符串。

前端 `normalizeList` 接受裸数组、顶层 `items`、`data.items` 和 `data` 数组。测试夹具多用 `{ data: { items } }`。冻结以 .NET 实际写出的形状为准，不以前端夹具为准。

### 客户 `GET /api/Customer`

控制器：`SalesControllers.cs` 的 `CustomerController`。

查询：`keyword`、`pageIndex` 默认 1、`pageSize` 默认 50。服务按名称包含过滤，`Skip/Take`，不返回总数。

响应：`CustomerDto` 裸数组，不是分页包。字段：`id`、`customerCode`、`customerName`、`contactPerson`、`contactPhone`、`contactEmail`、`level`、`status`。`level` 和 `status` 是枚举的 `ToString()`，例如 `Standard`、`Active`。

没有 `GET /api/Customer/{id}`。

新前端调用方：`frontend/src/services/sales/index.ts` 请求 `GET /api/Customer?pageSize=200`。页面是销售。

### 产品 `GET /api/Product`

控制器：`ProductController`。只此一个 GET。

查询：可选 `keyword`，匹配 `ProductName` 或 `ProductCode`。按名称排序后固定 `Take(200)`。`pageIndex` 和 `pageSize` 被忽略。不按 `IsActive` 过滤。

响应：`ProductDto` 裸数组。字段：`id`、`productCode`、`productName`、`category`、`unit`、`standardPrice`、`costPrice`、`isActive`。两个价格是 JSON 数字，不是销售试点那种两位小数字符串。库存页用数值做金额计算，实现时不要擅自改成字符串。

新前端调用方：

- 销售：`GET /api/Product`，不带 `pageSize`。
- 库存、采购：`GET /api/Product?pageSize=200`。服务端仍只取 200 行。

实体上还有 `safetyStockLevel` 等字段，当前这个 DTO 不返回。库存页类型写了 `safetyStockLevel`，但本接口的 DTO 没有它。缺省时前端按空值处理。不要在未签认时把实体整行返回出去。

### 供应商 `GET /api/Supplier`

控制器：`SupplierController`。查询对象 `SupplierQueryDto`：`keyword`、`level`、`status`、`pageIndex` 默认 1、`pageSize` 默认 20。

响应：`PagedApiResponse`。顶层字段 `success`、`items`、`total`、`pageIndex`、`pageSize`、`totalPages`。`items` 是 `Supplier` 实体，不是单独的列表 DTO。`level`、`status` 没有字符串转换器，按默认枚举数字序列化。

另有只读：`GET /api/Supplier/{id}`，不存在时 `404`，体是 `ApiResponse` 失败。`GET /api/Supplier/code/{code}` 按编码读取。

新前端调用方：采购页 `GET /api/Supplier?pageSize=200`。不调用按主键或编码的接口。

### 仓库 `GET /api/Warehouse`

控制器：`WarehouseController`。查询：`keyword`、`type`、`isActive`、`pageIndex` 默认 1、`pageSize` 默认 20。

响应与供应商相同，是顶层分页包。`items` 是 `Warehouse` 实体。`type` 按默认枚举数字序列化。

另有只读：`GET /api/Warehouse/{id}`。

新前端 `frontend/src` 和父仓库旧前端都没有调用 `/api/Warehouse`。库存页的仓库名来自库存流水上的嵌套对象，不是这个列表。本接口仍是现行 HTTP 契约，但是没有页面调用方。

### 部门 `GET /api/Department`

控制器：`DepartmentController`。查询：`parentDepartmentId`、`isActive`、`pageIndex` 默认 1、`pageSize` 默认 20。没有关键字参数。

响应与供应商相同，是顶层分页包。`items` 是 `Department` 实体。列表不 `Include` 上级、下级和员工。

标识关联：`parentDepartmentId` 指向部门自身的 `id`。员工的 `departmentId` 指向部门，但员工不在本次只读范围。

另有只读：`GET /api/Department/{id}`，这个动作会带出上级、下级和员工。

新前端调用方：人力页 `GET /api/Department?pageSize=200`。

## 其他在用标识

- 销售订单 `customerId` 指向客户 `id`。订单行 `productId` 指向产品 `id`。订单读接口仍不连接产品表，`productName` 为空。
- 采购单使用供应商。本次只冻结供应商列表，不冻结采购单。
- 客户、产品编码在租户内唯一。供应商、仓库、部门没有 `TenantId`。

## 写入口登记

只登记，不实现，也不迁移。

| 实体 | 已有 HTTP 写入口 | 其他写入 |
| --- | --- | --- |
| 客户 | `POST /api/Customer` | 工具 `QueryCustomerTool` 只读，走服务而不是这个 GET |
| 产品 | 无产品控制器写动作 | 启动种子会写产品。未找到产品 HTTP 创建接口 |
| 供应商 | `POST`、`PUT /{id}`、`DELETE /{id}`（软删除） | 工具里有列表查询，走服务 |
| 仓库 | `POST`、`PUT /{id}`、`DELETE /{id}`（软删除） | 未核对后台作业 |
| 部门 | `POST`、`PUT /{id}`。无删除动作 | 未核对后台作业 |

部署作业、外部系统和种子以外的批处理仍待核对。未核对的调用方保持待办，不视为已退役。

## 明确不做

- 不实现这五个只读接口的 Java 版，也不改 React。
- 不迁任何写入口。
- 不改库存、采购、生产、财务、人力的其他接口。
- 不做 P3、P4。
- 不把销售试点的金额字符串规则套到产品价格上。

## 待确认

- 业务负责人是否接受「现行列表不过滤租户」。
- 部门已删除行是否应继续出现在列表中。现行代码会返回。
- 仓库列表没有页面调用方，是否仍纳入第一刀实现。
- 外部消费者和部署作业。
