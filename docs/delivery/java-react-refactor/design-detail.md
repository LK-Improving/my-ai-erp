# AiNativeERP 重构详细设计

**状态：评审草案，未冻结、未开发。** 本文以 [README.md](README.md) 的 REQ-01～06 为需求，现状按仓库工作区核对（HEAD `a6bc7aa`，存在既有用户改动）；「要求」「建议」是未来方案，不是仓库现状或正式接口。与 [概要设计](design-overview.md)、[执行计划](refactor-plan.md) 一起冻结。无生产数据、凭据、部署和业务代码修改。

## 1. 工作台只读切片与状态

- **现状**：`frontend/src/pages/DashboardPage.jsx` 发 `GET /api/Dashboard/overview`，失败时调用 `POST /api/Dashboard/refresh-all` 后重试，按钮也能刷新。 `DataAnalyticsControllers.cs` 内聚合 GET 的 `GetOrRefreshAsync` 捕获缺快照并调用服务刷新，后者会 `SaveChangesAsync`；聚合 GET 不是只读。只切销售路由不改变 DashboardPage 的现有流量。
- **设计**：P1 默认 API 验证；如 G0 冻结选做 UI 联调，仅对隔离环境获准参与者开启独立销售指标切片（默认关闭），切片用同源 `GET /api/SalesDashboard/latest`，不把其实体当成聚合 DTO。旧页面逻辑留存；整个试点验证视图不得后台并发调用 overview 或 refresh-all。试点以外保留旧行为，退出切片不等于自动调用旧写路径；其他域与待办在原型为模拟，连接真实数据需另冻结。审批入口可导航，不能视为待办聚合 API。
- **查询**：`SalesDashboardController.GetLatest` → `SalesDashboardService.GetLatestAsync` 查 `SalesDashboards`，按 `StatDate DESC` 取首行，无日期过滤、无回填、无参数、无请求体。保留现有直接实体 JSON（不是 `ApiResponse`），销售卡用 `totalOrders`、`totalOrderAmount`、`growthRate`、`totalCustomers`、`newCustomers`；趋势/商品排行仍是 JSON **字符串**。快照时间用返回值，不用客户端当前时间假造新鲜度。SQL 身份只获该表 SELECT，不获得 DML/DDL/写过程执行权、不启用自动迁移或种子。
- **状态**：有权限 → 加载 → 200 显示指标及统计日；旧快照单独标明统计日，不重算。404「暂无销售看板数据」显示空态而非 0 元、0 订单，不触发任何刷新；401 回登录并清除页面旧数据；403（若入口有访问范围策略）显示无权限并清除旧数据；超时/5xx 显示不可用、可手动重试同一只读 GET，不隐式写入。卸载或切换身份时取消请求/隔离响应，不让后到旧结果覆盖新请求。只读路由的运维回切仅使用同路径 .NET。成功/失败样例与覆盖见 [pilot-api.yaml](pilot-api.yaml)。

## 2. 域所有权、关键交互与业务状态

以下文件名对应 `src/AiNativeERP.WebApi/Controllers`、`src/AiNativeERP.Application/Services` 与 `src/AiNativeERP.Infrastructure/Data/ErpDbContext.cs`。能力所有者是拟定的迁移边界，**P1 和 P2 的 Java 试点均只读，现有 .NET 承担业务写入**。后续域顺序见 [基础 ERP 迁移批次](refactor-plan.md#基础-erp-迁移批次)。

| 域/所有者 | 现有代码与权威数据 | 依赖和移交边界 |
| --- | --- | --- |
| 销售 | `SalesControllers.cs`、`SalesService.cs`、`CustomerAndInventoryService.cs`：Customers/Contacts、SalesOrders/Items、SalesQuotations/Items | 用客户、产品和库存校验；销售拥有订单和报价，不能私改库存/财务数据；确认履约入口与跨域调用一起盘点 |
| 产品与库存/仓储 | `ProductController`、`CustomerAndInventoryService.cs`、`WarehouseControllers.cs`：Products、InventoryBalances、Warehouses/Zones、InventoryTransactions/Movements/Counts | 供销售、采购、生产读取；核对每个流程实际写入的表。收货与领料当前的完成方法分别处理单据及相关状态，库存余额写入另按仓储链路核对 |
| 采购 | `PurchaseControllers.cs`、`PurchaseServices.cs`：Suppliers/Contacts、PurchaseOrders/Items、PurchaseReceipts/Items、SupplierProductPrices | 经 `SalesOrderId` 等关联供销售履约查询；收货和后续财务处理不隐式移交 |
| 生产 | `ProductionControllers.cs`、`ProductionServices.cs`：BOM、Routing、ProductionOrders/Items、WorkOrders/Reports、MaterialIssues | 销售缺料可能生成生产草稿；产成品/物料仍由各域既有服务维护 |
| 财务 | `FinanceControllers.cs`、`FinanceServices.cs`：Invoices、PurchaseInvoices、Payments、Expenses、ProductCosts、AccountsPayable/Receivable | 读取销售/采购来源；付款等高风险能力不在试点，不由销售模块顺手写 |
| 人力 | `HumanResourceControllers.cs`、`HumanResourceServices.cs`：Departments、Employees、Attendances、Leaves、SalaryRecords | 数据权限单独核对，不参与试点 |
| 工作台 / 治理 | `DataAnalyticsServices.cs` 的四类快照；会话 `ConversationHistoryStore`、审批 `ApprovalWorkflowService`、`AuditLogService` 与 `AgentTraceService` | 快照是投影，不是 ERP 台账；审批、审计、Trace 各有不同含义；向量索引不当作业务写源 |

**销售读**：现有 `GET /api/SalesOrder` 接收可选 `startDate/endDate` 并返回列表（不是分页契约）；更多原型筛选项只演示，不宣称已有服务端查询。展开订单用列表 DTO 的明细；履约通过既有 `GET /api/SalesOrder/{id}/fulfillment` 读 `ApiResponse` 包装的履约结构。UI 区分加载、零结果、订单不存在/被撤权、履约数据异常与部分失败；不以空白替代缺失状态。冻结前记录实际筛选口径、空列表/缺单错误和数据字段；原型不访问真实数据。

**销售写与跨域**：`OrderStatus` 有 Draft、PendingApproval、Approved、Processing、Shipped、Delivered、Completed、Cancelled、Rejected。当前创建按 `SubmitForApproval` 选 Draft/PendingApproval；submit/approve/reject 由 `SalesService.ApproveWorkflowAsync` 直接映射到 PendingApproval/Approved/Rejected，不假定已有严格的状态机。 `OrderFulfillmentService.ConfirmSalesOrderAsync` 接受 Draft/PendingApproval/Approved，检查库存，缺货时可能创建生产草稿并发布库存不足事件。库存充足时，当前预留分支只记录日志。该方法随后保存订单状态并发布确认事件，方法内无直接采购写入。生产草稿和订单状态分步保存，移交前核对事件消费者、故障对账和重试边界。订单 Approved 不等于库存已扣、货已发或单据已完成；界面用来源状态与关联单明确说明。未来迁写需冻结允许的业务转换、库存与生产的一致性约束以及并发处理。采购关联及事件消费者按实际调用单独核对。

**单写者不变量**：切换台账按「HTTP 方法+路由 / 工具 / 启动作业 → 写集合与事务 → 运行角色与 owner」登记，连同定时作业、人工操作、事件消费者一并锁定。P1、P2 Java 试点均为零写。基础 ERP 批次移交写能力时，先冻结旧入口/清空在途、核对未决审批和重复键，撤销旧身份写授权并验证，再启用新写者。跨域事务不能证明可拆时整个闭环留 .NET；禁止路由灰度造成写流量分叉或双写。读取可按合成数据双路对照，绝不同时执行两次相同业务动作。

## 3. 身份、审批、审计与信任边界

| 边界 | 代码现状 | 目标及拒绝条件 |
| --- | --- | --- |
| 浏览器 → 接入层 → 两个后端 | `AuthController.cs` 签发 JWT（Name、DisplayName、TenantId、Role、jti、permission）；`Program.cs` 验 issuer/audience/lifetime/signing key、默认需要认证，`frontend/src/utils/api.js` 加 Bearer | Java 在服务端验证签名、算法、issuer/audience/过期及 claim 映射；时钟偏差和 key 轮换须双端契约验证。拒绝不合法令牌，不接受浏览器传入的身份头或 body 覆盖租户。角色/权限映射一致后才开放；不共享用户凭据，不在日志记录 JWT |
| 登录认证 → 数据级权限 | 销售/产品等有租户字段；EF 多个实体全局筛选以软删除为主；`SalesDashboards` 是按日期全局快照，没有租户列 | P1 合成环境只准已授权接触该全局口径的人群，禁止把全局快照当租户隔离报表；未证明权限范围不得生产灰度。P2+ 横向对象校验（租户+对象+动作）与授权负例必测；最小权限队列/入口策略须由主管冻结，不能悄改旧外部契约 |
| Agent/审批 → 应用服务 | `RolePermissionGuard.cs` 按用户标识查映射；`ApprovalController.cs` 提供待审批、详情、批准/拒绝；`ApprovalWorkflowService.cs` 先保存 Approved 再执行，`ExecutionResult` 非空时复用，存在审批执行直接调用 Handler 的分支 | 不能假定审批人隔离、同租户、权限重新校验和并发只执行一次已完备。执行需可信主体、明确审批权限/数据范围、冻结草稿参数、有效期、审批人与请求人分离规则；注册缺失、ACL 缺失、状态不明一律拒绝。执行前重验租户/对象/业务规则，请求人权限撤销不落库；三种入口不可绕过同一治理 |
| 结果 → 审计 | `AuditLogService.cs`、`AgentTraceService.cs` 分别用于持久审计/编排诊断；状态与结果文本独立 | 写审计最少含关联ID、租户、请求人/审批人/执行主体、入口、对象与动作、旧/新状态或脱敏摘要、幂等键、结果和 UTC 时间。审计失败不得宣称写成功；需与命令同事务持久或批准的可靠提交机制并对账。不以普通应用日志替代审计，不记录完整提示/客户隐私/令牌 |

**AI 草稿/审批状态**：澄清与只读结果都不是草稿。现有 `ToolApprovalStatus` 只有 Pending/Approved/Rejected/Expired；Approved 后可能未执行、执行失败、结果未知或成功，现有可空结果字符串不是结构化成功凭证。原型只模拟批准/拒绝以及后续结果，建议两栏「审批决定」「执行结果」；拒绝/过期不能执行。数据库状态和执行结果未来分开建模，P1 不加状态字段，不把设计的 UI 状态写成 API 枚举。

**幂等与故障**：获批准的写由业务 owner 使用事务内唯一请求键/状态条件更新（键范围建议含租户、动作、目标及审批请求或客户端请求键，DDL 单独评审），同键同参数返回原结果，同键异参拒绝；批准与执行之间崩溃，先核对业务提交、幂等记录、审计再决定续办。并发审批或重复 MCP 不重复副作用；若跨多个事务且账实未知，锁定任务转人工对账/补偿，不自动重放，不以空执行结果推断未写。

## 4. 流式、RAG 与 MCP

- **JWT/SSE**：保留 .NET 的 `POST /api/chat/send` 和 `POST /api/chat/stream`。流使用带 Bearer 的 fetch POST，响应 `text/event-stream`；帧是 `data: <JSON>\n\n`，JSON `type` 为 `meta`（会话 ID）、`content`（文本增量）、`done`（会话 ID）、`error`（错误），不是四种 `event:` 行。对比 `ChatController.cs` 和两个解析入口 `AIAssistantPage.jsx`、`AISidebar.jsx`；保持 UTF-8、帧的边界、顺序、会话关联、取消传播及认证前后错误语义。代理需实测禁缓冲、首帧时间、断流与超时；未收到 done 的内容不能当作会话已成功提交，更不能自动重发含写意图的请求。P1 不改 SSE。会话列表/历史/删除应校验用户及租户是否拥有对象，不能信任客户端传参，P3 另行核对。
- **只读查询与知识**：意图不明或关键槽缺失时发澄清，不调用写工具；实时订单/库存取受权限约束的业务用例。知识由 `RagToolHandlers.cs` 按 `documentType=knowledge_article` 过滤，不把意图训练样本、错误租户或不可见文档作为可引用制度。按 `AI/Rag/Services/QdrantVectorStore.cs`、`AiServiceCollectionExtensions.cs` 和 `IntentKnowledgeInitializer` 盘点知识/意图使用的集合、向量维度/距离、payload 与索引/过滤、导入者和模型版本；不凭文档假定物理上已有两个集合。在隔离环境用不同集合版本重索引、对照召回、再改读取指向；原集合留作回退，禁用可能清旧集合的 `clearFirst`。向量维度不匹配/检索故障时明示知识不可用，不把结果编造为 ERP 事实，不绕过租户和文档 ACL。
- **MCP**：保留 `McpServer/Program.cs` → `ErpMcpTools` → `ToolGatewayClient` → WebApi `ToolGatewayController`，业务入口为 `GET /api/tool-gateway/tools` 和 `POST /api/tool-gateway/execute`；MCP 不直连 SQL/Qdrant、不接受任意 SQL。当前网关客户端可使用配置 Bearer 或配置身份登录，不能据此宣称已实现逐人委托；MCP 入口认证、主体传递、来源授权须先核清。暂只允许已验名册中的低风险读，禁止默认身份扩大权限；未能传递并验证人/租户、工具定义与人审、幂等和审计前，关闭对应写入口。普通 UI、直达工具、Coordinator、网关及审批重入必须回到相同业务权威，不让某个入口豁免。

## 5. 数据模型、约束与演进

以 `Domain/Entities`、`ErpDbContext`、`ErpDbContextModelSnapshot.cs`、各版本迁移及启动补建为源码证据；**实际 SQL 元数据尚未采集，实体模型不等于所有旧库的 DDL**。P1 不新建表或索引。

| 数据与拥有者 | 字段、约束与索引（已知基线） | 兼容要求 |
| --- | --- | --- |
| `SalesDashboards`（工作台投影） | `Id` 主键 `uniqueidentifier`；`StatDate` 非空 `datetime2`，唯一索引；计数非空 int；`TotalOrderAmount/GrowthRate` 非空 decimal(18,2)；`TopProducts/SalesTrend` 非空 nvarchar(2000)；基类时间、审计人、软删标记。源自 `20260629093117_AddDataAnalyticsModule.cs` | 现路径查最新日期行，不擅加过滤、时区与租户规则；验证 SQL 执行计划是否利用日期索引；从现有索引起步不新增 |
| `SalesOrders/SalesOrderItems`（销售） | GUID 主键/租户/客户/产品关联；订单号按 `(TenantId, OrderNumber)` 唯一，`Quantity` 为 int，价格/折扣/税/金额为 decimal，`DeliveryDate` 可空；金额、行合计、净额字段独立 | 保留 FK、软删和枚举存储，验证同租户 FK、订单与条目金额及取整；若要给日期过滤加租户+日期索引，先量化实际计划、锁开销及写成本，P2 另审，不承诺已有索引 |
| 采购/生产/库存/财务 | `PurchaseOrders.SalesOrderId`、`ProductionOrders.SalesOrderId` 有索引；库存交易索引 `(ProductId, TransactionDate)`；应收/应付分别有客户/供应商+到期日索引；部分编号唯一维度不是租户 | 不扩大/收缩唯一键范围、不变更删除行为；旧系统的收货/扣减/结算写者未移交前冻结 schema 和 owner |
| `ToolApprovalRequests`（工具审批） | SQL 补建以 GUID 主键、`(Status, CreatedAt)` 索引；ToolName/RequestedBy/ConversationId/TenantKey 长 100，ApprovedBy 可空长 100，Comment 可空长 500；参数与结果为 nvarchar(max)，ExpiresAt/ResolvedAt 可空 | 核对 EF 模型与启动补建。幂等/并发上线索引需考虑现有历史重复并补数，不在 P1 添索引或改枚举 |
| `ConversationSessions/Messages`、`AuditLogs` | 会话索引按 `(UserId,TenantId,UpdatedAt)` 与 `(UserId,TenantId,Source)`，消息按 `(ConversationId,CreatedAt)`；持久审计与业务写关联合规 | 会话私有、审计按最小权限可读；保留策略与敏感字段脱敏由业务/合规确认，不假定代码已实现全覆盖 |

**精度与日期**：MyBatis-Plus Mapper 将 SQL Server 十进制定点值映射为 `BigDecimal`，不用 double 重算金额；按列实际 precision/scale 对照 .NET 求和、单位转换、税/折扣/四舍五入顺序，测尾数、负增长、极限值和 null，禁止静默截断。已验收的 Java 试点将金额和销售快照增长率以两位小数的 JSON 字符串输出。React 金额汇总按整数分计算，旧 .NET 响应仍使用 JSON 数字。标注业务日（现逻辑 `DateTime.Today`、`date.Date`）的既有运行时区，与审计 UTC、DB 读回可能无偏移的 datetime2 分开；不把旧的无偏移串强加 Z，不用 JVM 默认时区推断旧值。P0 采样并冻结日期与 UTC 系列化、DST/月界案例，再决定新字段用 Instant/offset 或业务 LocalDate；历史时间不盲目回填。

**EF → Flyway**：

1. 数据岗位在隔离库比较 `__EFMigrationsHistory`（可能无）、EF 快照与 SQL 元数据（列/默认/索引/FK）、`EnsureCreatedAsync`、会话/审批 bootstrap、启动 seed 和 dashboard refresh 的结果。给「迁移库」「EnsureCreated/补建库」「空库」分别打 schema 指纹；据证据补齐差异，不能直接宣称末次 EF 迁移代表现场。
2. P1 Java 禁 Flyway 自动执行及 ORM auto-DDL；.NET 测试数据由受控准备步骤一次性生成，单测空快照用受控夹具避免启动刷新掩盖空态。没有变更时迁移/DB 回滚 **不适用**，只回切路由。
3. 后续确认唯一 DDL 所有者与 baseline 版本/校验和：由受控迁移身份在已对齐的遗留库显式 baseline，空库走经演练的建库脚本；不默认打开 `baselineOnMigrate` 掩盖漂移。冻结旧 EF DDL 和启动补建/seed 对受管范围的写入后再把 DDL 授权交 Flyway。放行前从两类遗留库/空库演练 schema diff、FK/索引与行/金额/时区对账。
4. 按 expand → 合成库分批回填并对账 → 切流/切写者 → 观察 → 独立批准 contract。版本化脚本不可原地改已应用版本；锁时间预算、可恢复检查点和旧版可读写兼容先经隔离演练。出现故障优先关闭功能/只读+修复前进；只有验证旧应用能处理新写数据且已停止新写者才允许回旧写者。破坏性回退先备份恢复演练、批准恢复点/数据损失与补偿方案，不执行盲目 down/restore。

## 6. 故障、发布闸门与验收映射

| 事件 | 行为与门槛 |
| --- | --- |
| Java 不健康、快照异常、契约差异/鉴权出入 | 停灰度、同只读路径回 .NET，保留脱敏关联 ID、状态与基线差异；404 空态不重刷、不触发故障放大。权限泄露/写尝试为零容忍 |
| SQL 声明与事实不符、迁移漂移 | 停止扩大灰度和迁移，保持原写者，校验数据指纹、行数、业务汇总、ACL；不能争用/重授两套写权。放量前要求零未解释差异 |
| AI/向量/SSE 不可用或审批结果不明 | 分别标明知识、流、写的不可用；不重发有副作用的请求；禁写工具并人工对账，业务页面可独立使用 |
| 发布与退役 | 发布值班可看路由/版本、延迟/5xx/401/404、对账、SQL 权限/写计数、写者台账和审计缺口；满足计划阶段阈值后才放量，写切换/退役分别签字。恢复不兼容时先停写，不以一键回切掩盖数据问题 |

| REQ | 验收用例与可测条件 | 当前证据 / 待验证 |
| --- | --- | --- |
| REQ-01 工作台 | **W01** 原型指标、待办和三入口可达；**W02** 销售试点 GET 正常/空表 404/异常可测，Java SQL 写权限和 DDL/DML 均为 0；若选择 UI 联调，开关默认关闭，开时仅该 GET，另测过期快照、同路由重试、0 刷新请求 | `DashboardPage.test.jsx`、`frontend/e2e/dashboard.spec.js` 是既有基线；新增合成 SQL/端到端对照在 P0/P1 |
| REQ-02 销售 | **S01** 虚构订单筛选/明细/履约能查；**S02** P2 合成订单金额、数量、状态和关联按冻结契约对照。基础 ERP 写入批次另验越权、并发和重复副作用为 0 | `SalesPage.test.jsx`、`SalesServiceTests.cs`、`PurchaseServiceTests.cs`、`WarehouseServiceTests.cs` 为入口；跨域事务与 SQL 不是现有单测的推论 |
| REQ-03 AI 助手 | **A01** 查询/澄清/未执行草稿三类不混；**A02** JWT/SSE 两解析入口、断流、权限、RAG 分类，测试集知识/实时数据混用或越权结果 0 | `ChatControllerTests.cs`、`IntentRecognitionTests.cs`、`NaturalLanguageToolRouterTests.cs`；真实 Qdrant/流代理列 P3 |
| REQ-04 审批 | **H01** 原型核对对象/变更/风险，拒绝、批准、执行成功/失败可区别且写请求 0；**H02** 过期、越权、并发/重复、权限撤销和执行中故障测试，无未经批准写入 | `ApprovalController.cs`、`ApprovalWorkflowService.cs`；审批幂等与审计覆盖需补，不以按钮状态替代 |
| REQ-05 兼容 | **C01** 只读契约结构/数值/错误全对照；**C02** SQL 精度/时区/索引/迁移演练；**C03** JWT/SSE 回归，React 保持现有技术路线 | `pilot-api.yaml` 草案、`AuthControllerTests.cs`、EF 迁移源码；需隔离运行证据 |
| REQ-06 治理与发布 | **G01** 直达、Coordinator、MCP 同一授权审批与审计，必要审计字段 100%；**G02** 单写/恢复演练、所有权台账、SQL/向量回滚证据，停流与 RTO/RPO 达标 | `BusinessToolHandlerTests.cs` 和治理源文件是起点；独立上线门槛与观察期见执行计划 |

**冻结前未覆盖**：不验证线上 JWT 细节、SQL 元数据、Qdrant 召回、HITL 并发、运行性能或实际回滚；无对应环境证据不得宣布通过。P0 由技术、测试、运维核对接口实测/数据/回切，产品与 UI 核对原型，用主管签字的变更记录冻结。
