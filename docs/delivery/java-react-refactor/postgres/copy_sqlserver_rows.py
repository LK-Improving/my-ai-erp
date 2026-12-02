# Copy dbo rows into schema erp. Reads SQL Server. Writes only erp.
# Credentials come from the environment. This file stores none.

import os
import sys
from collections import defaultdict, deque
from decimal import Decimal

import psycopg
import pymssql

# V3, V4, V6 and V7 create these PostgreSQL-only tables. V2 tables
# are shared with SQL Server; V5 only alters SalesDraftProposals.
JAVA_ONLY_TABLES = {
    "LoginAccounts",
    "SalesDraftProposals",
    "AgentEvents",
    "AgentTraces",
    "PurchaseDraftProposals",
}


def require(name):
    value = os.environ.get(name, "")
    if not value.strip():
        raise SystemExit(f"missing {name}")
    return value


def main():
    mssql = pymssql.connect(
        server=require("ERP_SQLSERVER_HOST"),
        port=int(os.environ.get("ERP_SQLSERVER_PORT", "1433")),
        user=require("ERP_SQLSERVER_USERNAME"),
        password=require("ERP_SQLSERVER_PASSWORD"),
        database=require("ERP_SQLSERVER_DATABASE"),
        charset="UTF-8",
    )
    pg = psycopg.connect(
        host=require("ERP_POSTGRES_HOST"),
        port=int(os.environ.get("ERP_POSTGRES_PORT", "5432")),
        dbname=require("ERP_POSTGRES_DATABASE"),
        user=require("ERP_POSTGRES_USERNAME"),
        password=require("ERP_POSTGRES_PASSWORD"),
    )
    pg.autocommit = False
    try:
        copy(mssql, pg)
        pg.commit()
    except BaseException:
        pg.rollback()
        raise
    finally:
        mssql.close()
        pg.close()


def copy(mssql, pg):
    with pg.cursor() as cur:
        cur.execute(
            """
            SELECT c.relname
            FROM pg_class c
            JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = 'public' AND c.relkind = 'r'
            ORDER BY c.relname
            """
        )
        public_tables = [row[0] for row in cur.fetchall()]
        public_before = public_counts(cur, public_tables)
        cur.execute(
            """
            SELECT table_name
            FROM information_schema.tables
            WHERE table_schema = 'erp' AND table_type = 'BASE TABLE'
              AND table_name <> 'flyway_schema_history'
            ORDER BY table_name
            """
        )
        pg_tables = [row[0] for row in cur.fetchall()]
        columns = {}
        types = {}
        required = {}
        for table in pg_tables:
            cur.execute(
                """
                SELECT column_name, udt_name, is_nullable, column_default, is_identity, is_generated
                FROM information_schema.columns
                WHERE table_schema = 'erp' AND table_name = %s
                ORDER BY ordinal_position
                """,
                (table,),
            )
            rows = cur.fetchall()
            columns[table] = [row[0] for row in rows]
            types[table] = {row[0]: row[1] for row in rows}
            required[table] = {
                name for name, _, nullable, default, identity, generated in rows
                if nullable == "NO" and default is None
                and identity == "NO" and generated == "NEVER"
            }
        cur.execute(
            """
            SELECT tc.table_name, ccu.table_name
            FROM information_schema.table_constraints tc
            JOIN information_schema.constraint_column_usage ccu
              ON ccu.constraint_schema = tc.constraint_schema
             AND ccu.constraint_name = tc.constraint_name
            WHERE tc.table_schema = 'erp'
              AND tc.constraint_type = 'FOREIGN KEY'
              AND tc.table_name <> ccu.table_name
            """
        )
        needs = defaultdict(set)
        for dependent, principal in cur.fetchall():
            needs[dependent].add(principal)

    source_tables = sql_server_tables(mssql)
    collisions = sorted(set(source_tables) & JAVA_ONLY_TABLES)
    if collisions:
        raise SystemExit(f"Java-only tables also exist on SQL Server: {collisions}; copy stopped")
    copy_tables = [table for table in pg_tables if table not in JAVA_ONLY_TABLES]
    missing = sorted(set(source_tables) - set(copy_tables))
    extra = sorted(set(copy_tables) - set(source_tables))
    if missing or extra:
        raise SystemExit(f"table mismatch missing={missing} extra={extra}")

    with pg.cursor() as cur:
        for table in copy_tables:
            cur.execute(f"SELECT COUNT(*) FROM erp.{quote(table)}")
            existing = cur.fetchone()[0]
            if existing:
                raise SystemExit(f"{table} already has {existing} rows; copy stopped")
    order = insert_order(copy_tables, needs)
    copied = []
    with mssql.cursor() as source, pg.cursor() as target:
        for table in order:
            source_names = source_column_names(source, table)
            source_columns = [name for name in columns[table] if name in source_names]
            missing_required = sorted(required[table] - source_names)
            if missing_required or not source_columns:
                raise SystemExit(f"{table} required columns missing on SQL Server: {missing_required}")
            source_only = sorted(source_names - set(columns[table]))
            target_only = sorted(set(columns[table]) - source_names)
            if source_only:
                raise SystemExit(f"{table} source columns absent from target: {source_only}; copy stopped")
            if target_only:
                print(f"{table} target-only columns use defaults or NULL: {target_only}")
            rows = fetch_rows(source, table, source_columns)
            if table == "Departments":
                rows = parents_first(rows, source_columns)
            payload = [coerce(table, source_columns, row, types) for row in rows]
            insert(target, table, source_columns, payload)
            if table == "ConversationMessages" and payload:
                target.execute(
                    """
                    SELECT setval(
                        pg_get_serial_sequence('erp."ConversationMessages"', 'Id'),
                        (SELECT MAX("Id") FROM erp."ConversationMessages")
                    )
                    """
                )
            target.execute(f'SELECT COUNT(*) FROM erp.{quote(table)}')
            stored = target.fetchone()[0]
            if stored != len(payload):
                raise SystemExit(f"{table} count {stored} != {len(payload)}")
            copied.append((table, stored))
        public_after = public_counts(target, public_tables)
    if public_after != public_before:
        raise SystemExit("public tables changed")
    for table, count in copied:
        print(f"{table} {count}")


def public_counts(cursor, tables):
    counts = []
    for table in tables:
        cursor.execute(f"SELECT COUNT(*) FROM public.{quote(table)}")
        counts.append((table, cursor.fetchone()[0]))
    return counts


def sql_server_tables(connection):
    with connection.cursor() as cursor:
        cursor.execute(
            """
            SELECT TABLE_NAME
            FROM INFORMATION_SCHEMA.TABLES
            WHERE TABLE_SCHEMA = 'dbo' AND TABLE_TYPE = 'BASE TABLE'
            ORDER BY TABLE_NAME
            """
        )
        return [row[0] for row in cursor.fetchall()]


def source_column_names(cursor, table):
    cursor.execute(
        """
        SELECT COLUMN_NAME
        FROM INFORMATION_SCHEMA.COLUMNS
        WHERE TABLE_SCHEMA = 'dbo' AND TABLE_NAME = %s
        """,
        (table,),
    )
    return {row[0] for row in cursor.fetchall()}


def fetch_rows(cursor, table, source_columns):
    selected = ", ".join(f"[{name}]" for name in source_columns)
    cursor.execute(f"SELECT {selected} FROM [dbo].[{table}]")
    return cursor.fetchall()


def parents_first(rows, columns):
    id_at = columns.index("Id")
    parent_at = columns.index("ParentDepartmentId")
    by_id = {row[id_at]: row for row in rows}
    ordered = []
    seen = set()

    def visit(row):
        identity = row[id_at]
        if identity in seen:
            return
        parent = row[parent_at]
        if parent in by_id and parent not in seen:
            visit(by_id[parent])
        seen.add(identity)
        ordered.append(row)

    for row in rows:
        visit(row)
    return ordered


def coerce(table, source_columns, row, types):
    values = []
    for name, value in zip(source_columns, row):
        if types[table][name] == "bool" and isinstance(value, int):
            value = bool(value)
        elif isinstance(value, Decimal):
            value = value
        values.append(value)
    return tuple(values)


def insert(cursor, table, source_columns, rows):
    if not rows:
        return
    names = ", ".join(quote(name) for name in source_columns)
    placeholders = ", ".join(["%s"] * len(source_columns))
    statement = f"INSERT INTO erp.{quote(table)} ({names}) VALUES ({placeholders})"
    cursor.executemany(statement, rows)


def insert_order(tables, needs):
    pending = {table: set(needs.get(table, ())) for table in tables}
    ready = deque(sorted(table for table, principals in pending.items() if not principals))
    ordered = []
    while ready:
        table = ready.popleft()
        ordered.append(table)
        for other in list(pending):
            pending[other].discard(table)
            if other not in ordered and other not in ready and not pending[other]:
                ready.append(other)
    if len(ordered) != len(tables):
        raise SystemExit("foreign keys have a cycle; copy stopped")
    return ordered


def quote(name):
    return '"' + name.replace('"', '""') + '"'


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"copy failed: {exc.__class__.__name__}: {exc}", file=sys.stderr)
        raise
