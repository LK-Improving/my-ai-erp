-- S7 扩展：采购订单草稿提案表（仅在启用 purchase-draft-pilot 时读写，不触碰 public 或 SQL Server）。

CREATE TABLE erp."PurchaseDraftProposals" (
    "Id" uuid NOT NULL,
    "TenantId" uuid NOT NULL,
    "RequestedBy" varchar(50) NOT NULL,
    "ChatRequestId" uuid NOT NULL,
    "Payload" jsonb NOT NULL,
    "Status" varchar(20) NOT NULL,
    "ExpiresAt" timestamptz NOT NULL,
    "DecidedBy" varchar(50) NULL,
    "DecidedAt" timestamptz NULL,
    "OrderId" uuid NULL REFERENCES erp."PurchaseOrders" ("Id") ON DELETE NO ACTION,
    "OrderNumber" varchar(50) NULL,
    "CreatedAt" timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT "PK_PurchaseDraftProposals" PRIMARY KEY ("Id"),
    CONSTRAINT "CK_PurchaseDraftProposals_Status" CHECK ("Status" IN ('proposed', 'pending', 'executed', 'rejected')),
    CONSTRAINT "CK_PurchaseDraftProposals_Decider" CHECK ("DecidedBy" IS NULL OR lower("DecidedBy") <> lower("RequestedBy")),
    CONSTRAINT "CK_PurchaseDraftProposals_Receipt" CHECK (
        ("Status" = 'executed' AND "OrderId" IS NOT NULL AND "OrderNumber" IS NOT NULL AND "DecidedBy" IS NOT NULL)
        OR ("Status" <> 'executed' AND "OrderId" IS NULL AND "OrderNumber" IS NULL)
    )
);

CREATE UNIQUE INDEX ix_purchasedraftproposals_tenant_request
    ON erp."PurchaseDraftProposals" ("TenantId", "RequestedBy", "ChatRequestId");

CREATE INDEX ix_purchasedraftproposals_tenant_created
    ON erp."PurchaseDraftProposals" ("TenantId", "CreatedAt" DESC, "Id");
