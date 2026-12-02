-- S4 Agent 事件与追踪持久化表（schema erp，不触碰 public 或 SQL Server）。

CREATE TABLE erp."AgentEvents" (
    "Id" bigserial NOT NULL,
    "TenantId" varchar(64) NULL,
    "EventName" varchar(100) NOT NULL,
    "Source" varchar(100) NOT NULL,
    "DataJson" jsonb NOT NULL DEFAULT '{}'::jsonb,
    "CorrelationId" varchar(100) NULL,
    "OccurredAt" timestamptz NOT NULL,
    CONSTRAINT "PK_AgentEvents" PRIMARY KEY ("Id")
);

CREATE INDEX ix_agentevents_tenant_occurred
    ON erp."AgentEvents" ("TenantId", "OccurredAt" DESC, "Id" DESC);

CREATE TABLE erp."AgentTraces" (
    "TraceId" varchar(64) NOT NULL,
    "ConversationId" varchar(100) NOT NULL,
    "UserInput" text NOT NULL,
    "UserId" varchar(100) NOT NULL,
    "TenantId" varchar(64) NOT NULL,
    "Status" varchar(32) NOT NULL,
    "StartTime" timestamptz NOT NULL,
    "EndTime" timestamptz NULL,
    "FinalResponse" text NULL,
    "AgentStepsJson" jsonb NOT NULL DEFAULT '[]'::jsonb,
    "ToolStepsJson" jsonb NOT NULL DEFAULT '[]'::jsonb,
    "Seq" bigint NOT NULL DEFAULT 0,
    CONSTRAINT "PK_AgentTraces" PRIMARY KEY ("TraceId")
);

CREATE INDEX ix_agenttraces_owner_start
    ON erp."AgentTraces" ("TenantId", "UserId", "StartTime" DESC, "Seq" DESC);

CREATE INDEX ix_agenttraces_owner_conv_start
    ON erp."AgentTraces" ("TenantId", "UserId", "ConversationId", "StartTime" DESC, "Seq" DESC);
