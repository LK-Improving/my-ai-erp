-- 登录账号放在 schema erp。口令只存 bcrypt，不存明文。
-- TenantId 使用销售订单里已有的 UUID 租户，不再使用旧的非 UUID 文本。
-- 不读取、不修改 public，也不改 SQL Server。

CREATE TABLE erp."LoginAccounts" (
    "Id" uuid NOT NULL,
    "Username" varchar(50) NOT NULL,
    "PasswordHash" varchar(100) NOT NULL,
    "DisplayName" varchar(100) NOT NULL,
    "Role" varchar(50) NOT NULL,
    "TenantId" uuid NOT NULL,
    "IsDeleted" boolean NOT NULL,
    CONSTRAINT "PK_LoginAccounts" PRIMARY KEY ("Id"),
    CONSTRAINT "UX_LoginAccounts_Username" UNIQUE ("Username")
);

INSERT INTO erp."LoginAccounts"
    ("Id", "Username", "PasswordHash", "DisplayName", "Role", "TenantId", "IsDeleted")
VALUES
    ('10000000-0000-4000-8000-000000000001', 'admin', '$2a$10$nhRgsDXFuOp6Qoc45J62veoupdmB/rgguJ2/crr/7IcjF.RZBziu.', '管理员', 'admin', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', FALSE),
    ('10000000-0000-4000-8000-000000000002', 'sales', '$2a$10$7MeXfYPD6Y6g0e27aRy7euV1QQ1.tbpkQ5a93qkN5zD3UNhDJB/yC', '销售主管', 'sales', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', FALSE),
    ('10000000-0000-4000-8000-000000000003', 'purchase', '$2a$10$1pBPVDROUFZlV8zkwkz8qe8mA2XDDrE7n/tgCYwHedDPAKLAzek5i', '采购主管', 'purchase', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', FALSE),
    ('10000000-0000-4000-8000-000000000004', 'warehouse', '$2a$10$PBxmZPC4YL6sTMng57jhIOh3VXpHkpovFRf6ggOBEosTWzfsjDJrm', '仓库主管', 'warehouse', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', FALSE),
    ('10000000-0000-4000-8000-000000000005', 'finance', '$2a$10$1gtL8cNi7TC9AAYsoFKDLOnFSceK9jdbO8z5VJuX2SyZLW3aUCW/u', '财务主管', 'finance', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', FALSE),
    ('10000000-0000-4000-8000-000000000006', 'hr', '$2a$10$9Hf3OIFxK2yf9K9YeH90heyhvn829wQowSDybba7Vm2gRV.KlMEPy', 'HR主管', 'hr', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', FALSE),
    ('10000000-0000-4000-8000-000000000007', 'production', '$2a$10$KbCUj6eH.YKNfeUzQmSFJeFKJ5Hknfqrh0qz.hQ8C.V8pDJO21e9.', '生产主管', 'production', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', FALSE);
