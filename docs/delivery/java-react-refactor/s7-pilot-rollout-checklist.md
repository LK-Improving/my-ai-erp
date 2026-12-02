# S7 销售订单草稿试点放行与回滚检查表

> 默认状态：`sales-draft-pilot` **关闭**，正式入口与生产网关不切换。本清单仅用于隔离试点环境放行前核对，**严禁**将任何真实密钥、口令或生产连接串写入仓库。

## 1. 试点启用配置模板

### 1.1 Java 后端 Profiles 与环境变量

```bash
# 仅在试点环境追加 sales-draft-pilot；移除该 profile 即可一键关闭
SPRING_PROFILES_ACTIVE=postgres,sales-pilot,master-data-pilot,sales-draft-pilot

# PostgreSQL（schema = erp，需已执行 Flyway V1-V5）
SPRING_DATASOURCE_URL=jdbc:postgresql://<HOST>:<PORT>/<DB>?currentSchema=erp
SPRING_DATASOURCE_USERNAME=<DB_USER>
SPRING_DATASOURCE_PASSWORD=<DB_PASSWORD>

# JWT 与试点允许名单（至少包含同租户两位不同用户：申请人 + 审批人）
ERP_SALES_PILOT_JWT_SECRET=<AT_LEAST_32_BYTES_SECRET>
ERP_SALES_PILOT_JWT_ISSUER=<JWT_ISSUER>
ERP_SALES_PILOT_JWT_AUDIENCE=<JWT_AUDIENCE>
ERP_SALES_PILOT_ALLOWED_IDENTITIES=<maker>@<TENANT_UUID>,<reviewer>@<TENANT_UUID>

# 对话模型（沿用 .NET 同名变量）
CHAT_PROVIDER=DeepSeek
CHAT_ENDPOINT=https://api.deepseek.com/chat/completions
CHAT_MODEL=deepseek-chat
DEEPSEEK_API_KEY=<REAL_OR_PILOT_KEY>
```

### 1.2 同租户双人账号与权限要求

在 `erp."LoginAccounts"` 中为同一非零 `<TENANT_UUID>` 准备至少两个有效账号（`IsDeleted = false`）：

| 角色分工 | 必需权限（JWT 与 `LoginAccounts` 均须满足） | 说明 |
| --- | --- | --- |
| 申请人（Maker） | `Sales.Order.Create` | 可经聊天创建草稿提案并点击「确认并送审」；不可审批自己的提案（403）。 |
| 审批人（Reviewer） | `Workflow.Approve` + `Sales.Order.Approve` | 须与申请人为同租户不同用户；批准后同事务创建 `Draft` 订单并落库回执。 |

## 2. 上线前放行门禁（逐项勾选）

- [ ] **数据库迁移**：目标库已应用 Flyway `V1`–`V5`，存在 `erp."SalesDraftProposals"` 及 `(TenantId, RequestedBy, ChatRequestId)` 唯一约束。
- [ ] **默认安全边界**：
  - [ ] `POST /api/tool-gateway/execute` 直接调用 `create_sales_order` 返回 `TOOL_NOT_OPEN`，不写库。
  - [ ] 无 JWT 访问 `/api/approval/sales-drafts*` 返回 401；允许名单外返回 403。
  - [ ] 未确认提案（含已过期）对其他审批人不可见且 `approve/reject` 返回 404。
- [ ] **双人审批与事务一致性**：
  - [ ] 申请人自批返回 403；跨租户账号返回 404。
  - [ ] 批准后仅创建 `Status = 0`（`Draft`）销售订单，不自动提交、不扣减库存、不触发履约。
  - [ ] 重复批准返回同一 `orderId` 与 `orderNumber`，不重复建单。
  - [ ] 商品停用或计量单位变更时拒绝执行且不建单。
- [ ] **端到端验证**：
  - [ ] 隔离 PostgreSQL + 真实模型端到端集成测试（`RealModelSalesDraftIntegrationTest`）通过。
  - [ ] 真机浏览器双账号 UI 全链路联调（助手创建提案 → 确认 → 换号批准 → 销售订单页核对）通过。
  - [ ] 业务负责人确认试点租户范围、账号名单及回滚联系人。

## 3. 一键回滚步骤（保留历史数据）

1. 从 `SPRING_PROFILES_ACTIVE` 中移除 `sales-draft-pilot`（保持 `postgres,sales-pilot,master-data-pilot`），重启 Java 服务。
2. 验证回滚生效：
   - 聊天工具目录不再暴露 `create_sales_order`；
   - `GET /api/approval/sales-drafts` 返回 `404`（前端提示「销售草稿试点未启用」）；
   - `erp."SalesDraftProposals"` 与已创建的 `Draft` 销售订单记录完整保留，不做破坏性删表。
