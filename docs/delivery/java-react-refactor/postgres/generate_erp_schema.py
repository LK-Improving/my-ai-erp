# Generates V1 from the EF model snapshot.
# V1 has already been applied. Do not overwrite that file; add a new version instead.
# Does not connect to SQL Server or PostgreSQL.

import hashlib
import re
from pathlib import Path

SNAPSHOT = Path(__file__).resolve().parents[5] / "src" / "AiNativeERP.Infrastructure" / "Migrations" / "ErpDbContextModelSnapshot.cs"
OUTPUT = Path(__file__).resolve().parents[4] / "backend" / "src" / "main" / "resources" / "db" / "migration" / "V1__erp_schema_from_sqlserver.sql"

PROP = re.compile(
    r'b\.Property<(?P<clr>[^>]+)>\("(?P<name>[^"]+)"\)(?P<chain>(?:\s*\.[^;]+)*)\s*;',
    re.S,
)
INDEX = re.compile(
    r'b\.HasIndex\((?P<args>[^)]*)\)(?P<chain>(?:\s*\.[^;]+)*)\s*;',
    re.S,
)
KEY = re.compile(r'b\.HasKey\((?P<args>[^)]*)\)\s*;', re.S)
FK = re.compile(
    r'b\.HasOne\("(?P<target>[^"]+)"(?:,\s*"[^"]*")?\)(?P<chain>(?:\s*\.[^;]+)*)\s*;',
    re.S,
)

ORDER_LINE_SNAPSHOTS = (
    ("ProductNameAtOrder", "下单时复制的产品名称。产品改名或删除后不回写。"),
    ("ProductCodeAtOrder", "下单时复制的产品编码。"),
    ("UnitAtOrder", "下单时复制的计量单位。"),
)


def extract_blocks(text):
    marker = 'modelBuilder.Entity("'
    blocks = []
    pos = 0
    while True:
        start = text.find(marker, pos)
        if start < 0:
            break
        name_start = start + len(marker)
        name_end = text.find('"', name_start)
        name = text[name_start:name_end]
        brace = text.find("{", name_end)
        depth = 0
        for index in range(brace, len(text)):
            char = text[index]
            if char == "{":
                depth += 1
            elif char == "}":
                depth -= 1
                if depth == 0:
                    blocks.append((name, text[brace + 1:index]))
                    pos = index + 1
                    break
        else:
            raise SystemExit(f"unbalanced entity block: {name}")
    return blocks


def pg_type(sql_type):
    if sql_type == "uniqueidentifier":
        return "uuid"
    if sql_type == "datetime2":
        return "timestamp"
    if sql_type == "bit":
        return "boolean"
    if sql_type == "int":
        return "integer"
    if sql_type == "bigint":
        return "bigint"
    if sql_type == "time":
        return "time"
    if sql_type == "nvarchar(max)":
        return "text"
    decimal = re.fullmatch(r"decimal\((\d+),(\d+)\)", sql_type)
    if decimal:
        return f"numeric({decimal.group(1)},{decimal.group(2)})"
    text = re.fullmatch(r"nvarchar\((\d+)\)", sql_type)
    if text:
        return f"varchar({text.group(1)})"
    raise SystemExit(f"unsupported SQL Server type: {sql_type}")


def quoted(name):
    return '"' + name.replace('"', '""') + '"'


def limit_ident(name):
    if len(name.encode("utf-8")) <= 63:
        return name
    digest = hashlib.sha1(name.encode("utf-8")).hexdigest()[:8]
    return name[:54].rstrip("_") + "_" + digest


def quoted_list(names):
    return ", ".join(quoted(name) for name in names)


def parse(text):
    entities = {}
    order = []
    for name, block in extract_blocks(text):
        entity = entities.setdefault(name, {
            "properties": [],
            "indexes": [],
            "fks": [],
            "table": None,
            "base": None,
            "pk": [],
        })
        if name not in order:
            order.append(name)
        base = re.search(r'b\.HasBaseType\("([^"]+)"\)', block)
        if base:
            entity["base"] = base.group(1)
        table = re.search(r'b\.ToTable\("([^"]+)"\)', block)
        if table:
            entity["table"] = table.group(1)
        key = KEY.search(block)
        if key:
            entity["pk"] = re.findall(r'"([^"]+)"', key.group("args"))
        known = {prop["name"] for prop in entity["properties"]}
        for match in PROP.finditer(block):
            prop_name = match.group("name")
            if prop_name in known:
                raise SystemExit(f"duplicate property {name}.{prop_name}")
            chain = match.group("chain")
            column = re.search(r'HasColumnType\("([^"]+)"\)', chain)
            if not column:
                raise SystemExit(f"missing column type {name}.{prop_name}")
            clr = match.group("clr")
            required = ".IsRequired()" in chain
            nullable = (not required) and ("?" in clr or clr == "string")
            identity = re.search(
                rf'UseIdentityColumn\(\s*b\.Property<{re.escape(clr)}>\("{re.escape(prop_name)}"\)\s*\)',
                block,
            ) is not None
            entity["properties"].append({
                "name": prop_name,
                "pg": pg_type(column.group(1)),
                "nullable": nullable,
                "identity": identity,
                "derived": False,
            })
            known.add(prop_name)
        for match in INDEX.finditer(block):
            columns = re.findall(r'"([^"]+)"', match.group("args"))
            if not columns:
                raise SystemExit(f"index without columns on {name}")
            entity["indexes"].append((columns, ".IsUnique()" in match.group("chain")))
        for match in FK.finditer(block):
            foreign = re.search(r'\.HasForeignKey\(([^)]*)\)', match.group("chain"))
            if not foreign:
                raise SystemExit(f"relationship without foreign key on {name}")
            columns = re.findall(r'"([^"]+)"', foreign.group(1))
            entity["fks"].append((match.group("target"), columns))
    return entities, order


def table_name(entities, name):
    seen = set()
    while name is not None:
        if name in seen:
            raise SystemExit(f"inheritance cycle at {name}")
        seen.add(name)
        entity = entities[name]
        if entity["table"]:
            return entity["table"]
        name = entity["base"]
    return None


def build_tables(entities, order):
    tables = {}
    table_order = []
    for name in order:
        entity = entities[name]
        target = table_name(entities, name)
        if target is None:
            raise SystemExit(f"{name} has no table")
        table = tables.setdefault(target, {"columns": [], "pk": [], "indexes": [], "fks": []})
        if target not in table_order:
            table_order.append(target)
        derived = entity["base"] is not None
        if derived and entity["pk"]:
            raise SystemExit(f"derived entity declares a key: {name}")
        if not derived:
            table["pk"] = entity["pk"]
        for prop in entity["properties"]:
            column = dict(prop)
            if derived:
                column["nullable"] = True
                column["derived"] = True
            table["columns"].append(column)
        table["indexes"].extend(entity["indexes"])
        for target_entity, columns in entity["fks"]:
            principal = table_name(entities, target_entity)
            if principal is None:
                raise SystemExit(f"foreign key from {name} has no target table")
            table["fks"].append((principal, columns))
    for table_name_value, table in tables.items():
        if table_name_value == "SalesOrderItems":
            present = {column["name"] for column in table["columns"]}
            for column_name, _comment in ORDER_LINE_SNAPSHOTS:
                if column_name in present:
                    raise SystemExit(f"snapshot column already exists: {column_name}")
                table["columns"].append({
                    "name": column_name,
                    "pg": "text",
                    "nullable": True,
                    "identity": False,
                    "derived": False,
                    "comment": next(text for name, text in ORDER_LINE_SNAPSHOTS if name == column_name),
                })
        if len(table["pk"]) != 1:
            raise SystemExit(f"unexpected primary key on {table_name_value}: {table['pk']}")
    return tables, table_order


def render(tables, table_order):
    lines = [
        "-- 从 EF 模型快照移植的 ERP 表。只创建 PostgreSQL schema erp。",
        "-- 来源：src/AiNativeERP.Infrastructure/Migrations/ErpDbContextModelSnapshot.cs",
        "-- 不读取、不修改 SQL Server，也不删除或更改 public 下的对象。",
        "-- datetime2 写成 timestamp（无时区），bit 写成 boolean，uniqueidentifier 写成 uuid。",
        "-- nvarchar(n) 写成 varchar(n)，nvarchar(max) 写成 text。",
        "-- 外键按现行模型使用 ON DELETE NO ACTION，不沿用早期迁移里的级联删除。",
        "-- 采购发票与销售发票共用 Invoices。派生列允许为空。",
        "-- SalesOrderItems 末尾三列只在 PostgreSQL 新增，从 SQL Server 复制来的行留空。",
        "-- ConversationSession 和 ToolApprovalRequest 还没有 EF 迁移，因此这里不建。",
        "",
        "CREATE SCHEMA IF NOT EXISTS erp;",
        "",
    ]
    comments = []
    index_sql = []
    fk_sql = []
    used_names = set()

    def unique_name(prefix, table, columns):
        base = limit_ident(f"{prefix}_{table}_{'_'.join(columns)}".lower())
        candidate = base
        suffix = 2
        while candidate in used_names:
            candidate = limit_ident(f"{base}_{suffix}")
            suffix += 1
        used_names.add(candidate)
        return candidate

    for table_name_value in table_order:
        table = tables[table_name_value]
        lines.append(f"CREATE TABLE erp.{quoted(table_name_value)} (")
        column_sql = []
        for column in table["columns"]:
            null_sql = "NULL" if column["nullable"] else "NOT NULL"
            identity = " GENERATED BY DEFAULT AS IDENTITY" if column["identity"] else ""
            column_sql.append(f"    {quoted(column['name'])} {column['pg']}{identity} {null_sql}")
            if column.get("comment"):
                comments.append(
                    f"COMMENT ON COLUMN erp.{quoted(table_name_value)}.{quoted(column['name'])} IS '{column['comment']}';"
                )
            if column["derived"]:
                comments.append(
                    f"COMMENT ON COLUMN erp.{quoted(table_name_value)}.{quoted(column['name'])} IS '采购发票与销售发票共用本表，此列只在对应类型的行上有值。';"
                )
        pk = table["pk"][0]
        column_sql.append(f"    CONSTRAINT {quoted('PK_' + table_name_value)} PRIMARY KEY ({quoted(pk)})")
        lines.append(",\n".join(column_sql))
        lines.append(");")
        lines.append("")
        for columns, unique in table["indexes"]:
            prefix = "ux" if unique else "ix"
            kind = "CREATE UNIQUE INDEX" if unique else "CREATE INDEX"
            index_name = unique_name(prefix, table_name_value, columns)
            index_sql.append(
                f"{kind} {index_name} ON erp.{quoted(table_name_value)} ({quoted_list(columns)});"
            )
        for principal, columns in table["fks"]:
            constraint = unique_name("fk", table_name_value, columns)
            fk_sql.append(
                f"ALTER TABLE erp.{quoted(table_name_value)}\n"
                f"    ADD CONSTRAINT {constraint}\n"
                f"    FOREIGN KEY ({quoted_list(columns)})\n"
                f"    REFERENCES erp.{quoted(principal)} ({quoted('Id')})\n"
                f"    ON DELETE NO ACTION;"
            )
    lines.extend(index_sql)
    lines.append("")
    lines.extend(fk_sql)
    lines.append("")
    lines.extend(comments)
    lines.append("")
    return "\n".join(lines)


def main():
    if not SNAPSHOT.is_file():
        raise SystemExit(f"snapshot not found: {SNAPSHOT}")
    text = SNAPSHOT.read_text(encoding="utf-8-sig")
    entities, order = parse(text)
    tables, table_order = build_tables(entities, order)
    if len(table_order) != 52:
        raise SystemExit(f"expected 52 tables, got {len(table_order)}")
    if "PurchaseInvoices" in tables:
        raise SystemExit("PurchaseInvoices must stay inside Invoices")
    supplier = next(column for column in tables["Invoices"]["columns"] if column["name"] == "SupplierId")
    if not supplier["nullable"]:
        raise SystemExit("SupplierId must be nullable on the shared invoice table")
    rendered = render(tables, table_order)
    forbidden = ("DROP SCHEMA", "DROP TABLE", "public.support_", "support_user")
    for token in forbidden:
        if token in rendered:
            raise SystemExit(f"forbidden token in migration: {token}")
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text(rendered, encoding="utf-8", newline="\n")
    print(f"tables={len(table_order)}")
    print(f"indexes={rendered.count('CREATE INDEX') + rendered.count('CREATE UNIQUE INDEX')}")
    print(f"foreign_keys={rendered.count('FOREIGN KEY')}")
    print(f"bytes={OUTPUT.stat().st_size}")


if __name__ == "__main__":
    main()
