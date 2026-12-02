ALTER TABLE erp."SalesDraftProposals"
    ADD COLUMN "ChatRequestId" uuid,
    ADD CONSTRAINT "UX_SalesDraftProposals_ChatRequest" UNIQUE ("TenantId", "RequestedBy", "ChatRequestId");
