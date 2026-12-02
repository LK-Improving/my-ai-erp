CREATE TABLE erp."SalesDraftProposals" (
    "Id" uuid PRIMARY KEY,
    "TenantId" uuid NOT NULL,
    "RequestedBy" varchar(50) NOT NULL,
    "Payload" jsonb NOT NULL,
    "Status" varchar(16) NOT NULL CHECK ("Status" IN ('proposed', 'pending', 'executed', 'rejected')),
    "CreatedAt" timestamptz NOT NULL DEFAULT clock_timestamp(),
    "ExpiresAt" timestamptz NOT NULL DEFAULT (clock_timestamp() + interval '24 hours'),
    "ConfirmedAt" timestamptz,
    "DecidedAt" timestamptz,
    "DecidedBy" varchar(50),
    "OrderId" uuid UNIQUE REFERENCES erp."SalesOrders"("Id"),
    "OrderNumber" text,
    CHECK (("Status" = 'executed') = ("OrderId" IS NOT NULL AND "OrderNumber" IS NOT NULL))
);

CREATE INDEX "IX_SalesDraftProposals_Tenant_Created" ON erp."SalesDraftProposals" ("TenantId", "CreatedAt" DESC);
