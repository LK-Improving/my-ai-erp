-- 现行 SQL Server 已有这两张表，但它们还没写进 EF 快照，所以没有进 V1。
-- 列、主键和索引按库里的 INFORMATION_SCHEMA 与索引定义移植。没有外键。
-- 不修改 SQL Server，也不碰 public。

CREATE TABLE erp."ConversationSessions" (
    "ConversationId" varchar(100) NOT NULL,
    "Title" varchar(200) NOT NULL,
    "UserId" varchar(50) NOT NULL,
    "TenantId" varchar(50) NOT NULL,
    "Source" varchar(30) NOT NULL,
    "CreatedAt" timestamp NOT NULL,
    "UpdatedAt" timestamp NOT NULL,
    CONSTRAINT "PK_ConversationSessions" PRIMARY KEY ("ConversationId")
);

CREATE INDEX ix_conversationsessions_userid_tenantid_source
    ON erp."ConversationSessions" ("UserId", "TenantId", "Source");

CREATE INDEX ix_conversationsessions_userid_tenantid_updatedat
    ON erp."ConversationSessions" ("UserId", "TenantId", "UpdatedAt");

CREATE TABLE erp."ToolApprovalRequests" (
    "Id" uuid NOT NULL,
    "ToolName" text NOT NULL,
    "Parameters" text NOT NULL,
    "Status" integer NOT NULL,
    "RequestedBy" text NOT NULL,
    "ApprovedBy" text NULL,
    "Comment" text NULL,
    "ConversationId" text NOT NULL,
    "TenantKey" text NOT NULL,
    "ResolvedAt" timestamp NULL,
    "ExpiresAt" timestamp NULL,
    "ExecutionResult" text NULL,
    "CreatedAt" timestamp NOT NULL,
    "CreatedBy" text NULL,
    "UpdatedAt" timestamp NULL,
    "UpdatedBy" text NULL,
    "IsDeleted" boolean NOT NULL,
    CONSTRAINT "PK_ToolApprovalRequests" PRIMARY KEY ("Id")
);

CREATE INDEX ix_toolapprovalrequests_status_createdat
    ON erp."ToolApprovalRequests" ("Status", "CreatedAt");
