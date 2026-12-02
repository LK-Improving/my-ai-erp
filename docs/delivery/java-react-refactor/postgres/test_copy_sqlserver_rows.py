import importlib.util
import os
import sys
import types
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch


# Tests do not require database drivers or network access.
with patch.dict(sys.modules, {"psycopg": types.ModuleType("psycopg"),
                              "pymssql": types.ModuleType("pymssql")}):
    spec = importlib.util.spec_from_file_location(
        "copy_sqlserver_rows", Path(__file__).with_name("copy_sqlserver_rows.py")
    )
    copier = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(copier)


class Cursor:
    def __init__(self, db):
        self.db = db
        self.result = []

    def __enter__(self):
        return self

    def __exit__(self, *args):
        pass

    def execute(self, sql, params=None):
        sql = " ".join(sql.split())
        self.db.statements.append((sql, params))
        if "FROM pg_class" in sql:
            self.result = [("mobile",)]
        elif "FROM information_schema.tables" in sql:
            self.result = [(t,) for t in sorted(self.db.tables)]
        elif "FROM information_schema.columns" in sql:
            self.result = self.db.tables[params[0]]
        elif "FROM information_schema.table_constraints" in sql:
            self.result = self.db.foreign_keys
        elif sql.startswith('SELECT COUNT(*) FROM public.'):
            self.result = [(self.db.public_count,)]
        elif sql.startswith('SELECT COUNT(*) FROM erp.'):
            table = sql.split('"')[1]
            self.result = [(self.db.counts.get(table, 0),)]
        else:
            raise AssertionError(sql)

    def fetchall(self):
        return self.result

    def fetchone(self):
        return self.result[0]

    def executemany(self, sql, rows):
        table = sql.split('"')[1]
        self.db.inserts.append((sql, rows))
        self.db.counts[table] = self.db.counts.get(table, 0) + len(rows)


class Database:
    def __init__(self, tables):
        self.tables = tables
        self.statements = []
        self.inserts = []
        self.counts = {}
        self.public_count = 9
        self.foreign_keys = []

    def cursor(self):
        return Cursor(self)


def col(name, nullable="NO", default=None, identity="NO"):
    return (name, "text", nullable, default, identity, "NEVER")


class CopyTests(unittest.TestCase):
    def setUp(self):
        self.pg = Database({
            "LoginAccounts": [col("Id")],
            "AgentEvents": [col("Id")],
            "AgentTraces": [col("Id")],
            "SalesDraftProposals": [col("Id")],
            "PurchaseDraftProposals": [col("Id")],
            "ConversationSessions": [col("Id")],
            "ToolApprovalRequests": [col("Id")],
            "SalesOrderItems": [col("Id"), col("ProductNameAtOrder", "YES"),
                                col("UnitAtOrder", "YES"), col("Required")],
        })
        self.pg.counts["LoginAccounts"] = 7
        self.source_tables = ["ConversationSessions", "ToolApprovalRequests", "SalesOrderItems"]
        self.source_columns = {
            "ConversationSessions": {"Id"},
            "ToolApprovalRequests": {"Id"},
            "SalesOrderItems": {"Id", "Required", "ProductNameAtOrder"},
        }
        self.mssql = MagicMock()
        self.mssql.cursor.return_value.__enter__.return_value = MagicMock()

    def run_copy(self):
        def rows(_cursor, table, columns):
            return [tuple(f"{table}.{name}" for name in columns)]
        with patch.object(copier, "sql_server_tables", return_value=self.source_tables), \
             patch.object(copier, "source_column_names", side_effect=lambda _, t: self.source_columns[t]), \
             patch.object(copier, "fetch_rows", side_effect=rows):
            copier.copy(self.mssql, self.pg)

    def test_intersection_and_java_tables_preserved(self):
        self.run_copy()
        self.assertEqual(self.pg.counts["LoginAccounts"], 7)
        self.assertEqual(len(self.pg.inserts), 3)
        sql, rows = next(item for item in self.pg.inserts if '"SalesOrderItems"' in item[0])
        self.assertIn('"ProductNameAtOrder"', sql)
        self.assertNotIn('"UnitAtOrder"', sql)
        self.assertNotIn('"SourceOnly"', sql)
        self.assertEqual(rows, [("SalesOrderItems.Id", "SalesOrderItems.ProductNameAtOrder", "SalesOrderItems.Required")])
        self.assertFalse(any('erp."LoginAccounts"' in sql for sql, _ in self.pg.statements))

    def test_source_only_column_stops_instead_of_discarding_data(self):
        self.source_columns["SalesOrderItems"].add("SourceOnly")
        with self.assertRaisesRegex(SystemExit, "source columns absent from target.*SourceOnly"):
            self.run_copy()

    def test_shared_v2_missing_from_source_stops(self):
        self.source_tables.remove("ConversationSessions")
        with self.assertRaisesRegex(SystemExit, "ConversationSessions"):
            self.run_copy()
        self.assertFalse(self.pg.inserts)

    def test_unknown_source_or_target_table_stops(self):
        self.source_tables.append("UnexpectedSource")
        self.pg.tables["UnexpectedTarget"] = [col("Id")]
        with self.assertRaisesRegex(SystemExit, "UnexpectedSource.*UnexpectedTarget"):
            self.run_copy()

    def test_java_only_source_collision_stops(self):
        self.source_tables.append("LoginAccounts")
        with self.assertRaisesRegex(SystemExit, "Java-only.*LoginAccounts"):
            self.run_copy()
        self.assertFalse(self.pg.inserts)

    def test_nonempty_shared_target_stops_before_inserts(self):
        self.pg.counts["ConversationSessions"] = 1
        with self.assertRaisesRegex(SystemExit, "already has"):
            self.run_copy()
        self.assertFalse(self.pg.inserts)

    def test_missing_required_target_column_stops(self):
        self.source_columns["SalesOrderItems"].remove("Required")
        with self.assertRaisesRegex(SystemExit, "required columns.*Required"):
            self.run_copy()

    def test_dependency_on_excluded_table_does_not_silently_reorder(self):
        self.pg.foreign_keys = [("SalesOrderItems", "LoginAccounts")]
        with self.assertRaisesRegex(SystemExit, "foreign keys have a cycle"):
            self.run_copy()

    def test_count_validation_still_stops(self):
        with patch.object(copier, "insert"):
            with self.assertRaisesRegex(SystemExit, "count 0 != 1"):
                self.run_copy()

    def test_public_count_validation_still_stops(self):
        with patch.object(copier, "public_counts", side_effect=[[('mobile', 1)], [('mobile', 2)]]):
            with self.assertRaisesRegex(SystemExit, "public tables changed"):
                self.run_copy()

    def test_main_rolls_back_systemexit_and_closes_connections(self):
        source, target = MagicMock(), MagicMock()
        env = {key: "x" for key in ("ERP_SQLSERVER_HOST", "ERP_SQLSERVER_USERNAME",
               "ERP_SQLSERVER_PASSWORD", "ERP_SQLSERVER_DATABASE", "ERP_POSTGRES_HOST",
               "ERP_POSTGRES_DATABASE", "ERP_POSTGRES_USERNAME", "ERP_POSTGRES_PASSWORD")}
        with patch.dict(os.environ, env), \
             patch.object(copier.pymssql, "connect", return_value=source, create=True), \
             patch.object(copier.psycopg, "connect", return_value=target, create=True), \
             patch.object(copier, "copy", side_effect=SystemExit("stopped")):
            with self.assertRaises(SystemExit):
                copier.main()
        target.rollback.assert_called_once()
        target.commit.assert_not_called()
        target.close.assert_called_once()
        source.close.assert_called_once()


if __name__ == "__main__":
    unittest.main()
