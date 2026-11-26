"""Isolated P1 sales-snapshot probe. Synthetic tokens only. No production hosts."""

import hashlib
import hmac
import json
import math
import os
import sys
import threading
import time
import urllib.error
import urllib.request
from decimal import Decimal
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

NAME_CLAIM = "http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name"
ROLE_CLAIM = "http://schemas.microsoft.com/ws/2008/06/identity/claims/role"
ROUTE = "/api/SalesDashboard/latest"
ENTRY_HEADER = "X-P1-Entry"
ENTRY_VALUE = "synthetic"
JSON_MEDIA = "application/json; charset=utf-8"
CLOCK_SKEW_SECONDS = 300
DEFAULT_ALLOWLIST = "pilot.reader@tenant-a,other.reader@tenant-b"
SNAPSHOT_FIELDS = [
    "id", "statDate", "totalOrders", "totalOrderAmount", "shippedOrders",
    "completedOrders", "totalCustomers", "newCustomers", "topProducts",
    "salesTrend", "growthRate", "createdAt", "createdBy", "updatedAt",
    "updatedBy", "isDeleted",
]
PROBLEM_FIELDS = ["status", "title", "detail", "instance", "traceId", "timestamp"]
FORBIDDEN_ROUTES = (
    ("GET", "/api/Dashboard/overview"),
    ("POST", "/api/Dashboard/refresh-all"),
    ("POST", "/api/SalesDashboard/refresh"),
    ("GET", "/api/SalesDashboard/2026-06-03"),
)

POPULATED_ROW = {
    "id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1",
    "statDate": "2026-06-03T00:00:00",
    "totalOrders": 42,
    "totalOrderAmount": "12500.25",
    "shippedOrders": 20,
    "completedOrders": 10,
    "totalCustomers": 25,
    "newCustomers": 2,
    "topProducts": "[]",
    "salesTrend": "[]",
    "growthRate": "-2.50",
    "createdAt": "2026-06-03T06:00:00",
    "createdBy": None,
    "updatedAt": None,
    "updatedBy": None,
    "isDeleted": False,
}
OLDER_ROW = {
    "id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2",
    "statDate": "2026-01-01T00:00:00",
    "totalOrders": 1,
    "totalOrderAmount": "1.00",
    "shippedOrders": 0,
    "completedOrders": 0,
    "totalCustomers": 1,
    "newCustomers": 0,
    "topProducts": "[]",
    "salesTrend": "[]",
    "growthRate": "1.00",
    "createdAt": "2026-01-01T00:00:00",
    "createdBy": None,
    "updatedAt": None,
    "updatedBy": None,
    "isDeleted": False,
}
BOUNDARY_TREND = "x" * 2000
BOUNDARY_ROW = {
    "id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa3",
    "statDate": "2026-07-01T00:00:00",
    "totalOrders": 0,
    "totalOrderAmount": "9999999999999999.99",
    "shippedOrders": 0,
    "completedOrders": 0,
    "totalCustomers": 0,
    "newCustomers": 0,
    "topProducts": "",
    "salesTrend": BOUNDARY_TREND,
    "growthRate": "0.00",
    "createdAt": "2026-07-01T08:00:00",
    "createdBy": None,
    "updatedAt": None,
    "updatedBy": None,
    "isDeleted": False,
}

PHASES = {
    "populated": [
        ("approved-a", 30, "parity200"),
        ("approved-b", 10, "parity200"),
        ("stranger", 8, "java403-dotnet200"),
        ("case-mismatch", 4, "java403-dotnet200"),
        ("tenant-mismatch", 4, "java403-dotnet200"),
        ("role-wildcard", 4, "java403-dotnet200"),
        ("unique-name-only", 4, "java403-dotnet200"),
        ("missing-name", 4, "java403-dotnet200"),
        ("missing-tenant", 4, "java403-dotnet200"),
        ("sub-only", 4, "java403-dotnet200"),
        ("anonymous", 6, "parity401"),
        ("bad-sig", 4, "parity401"),
        ("expired", 4, "parity401"),
        ("skew", 4, "parity200"),
        ("wrong-iss", 3, "parity401"),
        ("wrong-aud", 3, "parity401"),
        ("alg-none", 3, "parity401"),
        ("hs384", 3, "java401-dotnet200"),
    ],
    "boundary": [("boundary", 15, "parity200")],
    "empty": [
        ("approved-a", 12, "parity404"),
        ("stranger", 4, "java403-dotnet404"),
    ],
    "missing": [
        ("approved-a", 8, "parity500"),
        ("stranger", 4, "java403-dotnet500"),
    ],
}
PHASE_ROW = {"populated": POPULATED_ROW, "boundary": BOUNDARY_ROW}


def b64url(raw):
    import base64
    return base64.urlsafe_b64encode(raw).rstrip(b"=")


def b64json(segment):
    import base64
    pad = "=" * ((4 - len(segment) % 4) % 4)
    return json.loads(base64.urlsafe_b64decode(segment + pad))


def require_secret():
    secret = os.environ.get("P1_JWT_SECRET", "")
    if len(secret.encode("utf-8")) < 32:
        raise SystemExit("P1_JWT_SECRET must be at least 32 UTF-8 bytes")
    return secret


def sign(secret, header, payload):
    data = b64url(json.dumps(header, separators=(",", ":")).encode()) + b"." + b64url(
        json.dumps(payload, separators=(",", ":")).encode()
    )
    alg = header.get("alg")
    if alg == "none":
        return (data + b".").decode()
    digest = hashlib.sha384 if alg == "HS384" else hashlib.sha256
    signature = hmac.new(secret.encode("utf-8"), data, digest).digest()
    return (data + b"." + b64url(signature)).decode()


def issue(secret, identity):
    now = int(time.time())
    issuer = os.environ.get("P1_JWT_ISSUER", "erp-p1-synthetic")
    audience = os.environ.get("P1_JWT_AUDIENCE", "erp-p1-synthetic")
    exp = now + 3600
    header = {"alg": "HS256", "typ": "JWT"}
    payload = {
        "iss": issuer,
        "aud": audience,
        "exp": exp,
        NAME_CLAIM: "pilot.reader",
        "TenantId": "tenant-a",
        ROLE_CLAIM: "Admin",
        "permission": "*",
        "sub": "not-used",
    }
    key = secret
    if identity == "anonymous":
        return None
    if identity in ("approved-a", "skew", "boundary"):
        pass
    elif identity == "approved-b":
        payload[NAME_CLAIM] = "other.reader"
        payload["TenantId"] = "tenant-b"
    elif identity == "stranger":
        payload[NAME_CLAIM] = "stranger"
    elif identity == "case-mismatch":
        payload[NAME_CLAIM] = "Pilot.reader"
    elif identity == "tenant-mismatch":
        payload["TenantId"] = "tenant-c"
    elif identity == "role-wildcard":
        payload[NAME_CLAIM] = "*"
        payload["TenantId"] = "*"
    elif identity == "unique-name-only":
        del payload[NAME_CLAIM]
        payload["unique_name"] = "pilot.reader"
    elif identity == "missing-name":
        del payload[NAME_CLAIM]
    elif identity == "missing-tenant":
        del payload["TenantId"]
    elif identity == "sub-only":
        del payload[NAME_CLAIM]
        payload["sub"] = "pilot.reader"
    elif identity == "bad-sig":
        key = "synthetic-invalid-signing-key-012345678901"
    elif identity == "expired":
        payload["exp"] = now - 3600
    elif identity == "skew":
        payload["exp"] = now - 30
    elif identity == "wrong-iss":
        payload["iss"] = "erp-p1-other"
    elif identity == "wrong-aud":
        payload["aud"] = "erp-p1-other"
    elif identity == "alg-none":
        header = {"alg": "none", "typ": "JWT"}
    elif identity == "hs384":
        header = {"alg": "HS384", "typ": "JWT"}
    else:
        raise SystemExit("unknown identity " + identity)
    return sign(key, header, payload)


def allowlist():
    raw = os.environ.get("P1_ALLOWED_IDENTITIES", DEFAULT_ALLOWLIST)
    return [item.strip() for item in raw.split(",") if item.strip()]


def const_eq(left, right):
    left_b = left.encode("utf-8") if isinstance(left, str) else b""
    right_b = right.encode("utf-8") if isinstance(right, str) else b""
    if not isinstance(left, str) or not isinstance(right, str) or len(left_b) != len(right_b):
        hmac.compare_digest(b"x", b"x")
        return False
    return hmac.compare_digest(left_b, right_b)


def verify_hs256(token, secret, issuer, audience, now):
    parts = token.split(".") if isinstance(token, str) else []
    well_formed = len(parts) == 3 and all(parts)
    signing = (parts[0] + "." + parts[1]).encode("ascii", "ignore") if well_formed else b""
    expected = hmac.new(secret.encode("utf-8"), signing, hashlib.sha256).digest()
    actual = b""
    if well_formed:
        try:
            import base64
            pad = "=" * ((4 - len(parts[2]) % 4) % 4)
            actual = base64.urlsafe_b64decode(parts[2] + pad)
        except Exception:
            actual = b""
    if len(actual) != len(expected):
        hmac.compare_digest(expected, expected)
        signature_ok = False
    else:
        signature_ok = hmac.compare_digest(expected, actual)
    header, payload, parsed = {}, {}, False
    if well_formed:
        try:
            header = b64json(parts[0])
            payload = b64json(parts[1])
            parsed = isinstance(header, dict) and isinstance(payload, dict)
        except Exception:
            parsed = False
    algorithm_ok = parsed and header.get("alg") == "HS256"
    issuer_ok = parsed and const_eq(payload.get("iss"), issuer)
    audience_value = payload.get("aud") if parsed and isinstance(payload.get("aud"), str) else ""
    audience_ok = parsed and const_eq(audience_value, audience)
    expires = payload.get("exp") if parsed else None
    expiry_ok = isinstance(expires, int) and not isinstance(expires, bool) and expires + CLOCK_SKEW_SECONDS >= now
    verified = bool(signature_ok and algorithm_ok and issuer_ok and audience_ok and expiry_ok)
    return verified, payload if parsed else {}


def identity_approved(payload):
    name = payload.get(NAME_CLAIM)
    tenant = payload.get("TenantId")
    pair = name + "@" + tenant if isinstance(name, str) and isinstance(tenant, str) and name and tenant else None
    matched = False
    names = allowlist()
    for item in names:
        matched = const_eq(pair, item) or matched
    if not names:
        hmac.compare_digest(b"x", b"x")
    return matched


def decide_entry(method, path, query, entry_header, authorization, now=None):
    if not (method == "GET" and path == ROUTE and not query and entry_header == ENTRY_VALUE):
        return {"forward": False, "status": 403, "reason": "boundary", "identityClass": "n/a"}
    now = int(time.time()) if now is None else now
    if not isinstance(authorization, str) or not authorization.startswith("Bearer "):
        return {"forward": False, "status": 401, "reason": "unauthenticated", "identityClass": "none"}
    verified, payload = verify_hs256(
        authorization[7:],
        require_secret(),
        os.environ.get("P1_JWT_ISSUER", "erp-p1-synthetic"),
        os.environ.get("P1_JWT_AUDIENCE", "erp-p1-synthetic"),
        now,
    )
    if not verified:
        return {"forward": False, "status": 401, "reason": "unauthenticated", "identityClass": "invalid"}
    if not identity_approved(payload):
        return {"forward": False, "status": 403, "reason": "unapproved", "identityClass": "unapproved"}
    return {"forward": True, "status": None, "reason": "forward", "identityClass": "approved"}


def json_utf8(media):
    if not isinstance(media, str):
        return False
    parts = [part.strip() for part in media.split(";") if part.strip()]
    if not parts or parts[0].lower() != "application/json":
        return False
    charset = None
    for part in parts[1:]:
        if "=" not in part:
            return False
        name, value = part.split("=", 1)
        if name.strip().lower() == "charset":
            charset = value.strip().strip('"').lower()
    return charset == "utf-8"


def json_type(value):
    if value is None:
        return "null"
    if isinstance(value, bool):
        return "boolean"
    if isinstance(value, int):
        return "integer"
    if isinstance(value, Decimal):
        return "number"
    if isinstance(value, str):
        return "string"
    if isinstance(value, list):
        return "array"
    if isinstance(value, dict):
        return "object"
    return type(value).__name__


def capture(url, identity, entry=False):
    secret = require_secret()
    token = issue(secret, identity if identity != "boundary" else "boundary")
    headers = {}
    if token:
        headers["Authorization"] = "Bearer " + token
    if entry:
        headers[ENTRY_HEADER] = ENTRY_VALUE
    request = urllib.request.Request(url, headers=headers, method="GET")
    started = time.perf_counter()
    try:
        response = urllib.request.urlopen(request, timeout=20)
    except urllib.error.HTTPError as exc:
        response = exc
    except OSError as exc:
        return {"identity": identity, "error": type(exc).__name__, "elapsedMs": elapsed(started)}
    with response:
        raw = response.read()
        www = response.headers.get("WWW-Authenticate")
        media = response.headers.get("Content-Type")
        record = {
            "identity": identity,
            "status": response.status,
            "mediaType": media,
            "bodyBytes": len(raw),
            "wwwAuthenticate": www,
            "bearerChallenge": bool(www and www.startswith("Bearer")),
            "gate": response.headers.get("X-P1-Gate"),
            "upstream": response.headers.get("X-P1-Upstream"),
            "pilotShape": False,
            "elapsedMs": elapsed(started),
        }
        if raw:
            try:
                data = json.loads(raw.decode("utf-8"), parse_float=Decimal)
            except (UnicodeError, json.JSONDecodeError) as exc:
                record["parseError"] = type(exc).__name__
                return record
            record["fields"] = list(data) if isinstance(data, dict) else []
            record["types"] = {key: json_type(value) for key, value in data.items()} if isinstance(data, dict) else {}
            if record["status"] == 200 and "totalOrderAmount" in record["fields"]:
                record["pilotShape"] = True
            if isinstance(data, dict):
                record["values"] = {
                    key: (format(value, "f") if isinstance(value, Decimal) else value)
                    for key, value in data.items()
                }
                if record["values"].get("title") in ("无权访问", "资源不存在", "服务器内部错误"):
                    record["pilotShape"] = True
        return record


def elapsed(started):
    return int((time.perf_counter() - started) * 1000)


def problem_ok(record, status, title, detail):
    reasons = []
    if record.get("status") != status:
        reasons.append("status")
    if not json_utf8(record.get("mediaType")):
        reasons.append("media")
    if record.get("fields") != PROBLEM_FIELDS and sorted(record.get("fields") or []) != sorted(PROBLEM_FIELDS):
        reasons.append("fields")
    values = record.get("values") or {}
    if values.get("status") != status:
        reasons.append("problem-status")
    if values.get("title") != title:
        reasons.append("title")
    if detail is not None and values.get("detail") != detail:
        reasons.append("detail")
    if detail is None and not isinstance(values.get("detail"), str):
        reasons.append("detail-type")
    if values.get("instance") != ROUTE:
        reasons.append("instance")
    if not isinstance(values.get("traceId"), str) or not values.get("traceId"):
        reasons.append("traceId")
    if not isinstance(values.get("timestamp"), str) or not values.get("timestamp"):
        reasons.append("timestamp")
    return reasons


def snapshot_ok(record, expected):
    reasons = []
    if record.get("status") != 200:
        reasons.append("status")
    if not json_utf8(record.get("mediaType")):
        reasons.append("media")
    if set(record.get("fields") or []) != set(SNAPSHOT_FIELDS):
        reasons.append("fields")
    values = record.get("values") or {}
    types = record.get("types") or {}
    for key, want in expected.items():
        got = values.get(key, None)
        if key not in values and key not in (record.get("fields") or []):
            reasons.append("missing:" + key)
            continue
        if want is None:
            if got is not None:
                reasons.append("value:" + key)
            continue
        if isinstance(want, bool):
            if got is not want or types.get(key) != "boolean":
                reasons.append("value:" + key)
            continue
        if isinstance(want, int) and not isinstance(want, bool):
            if types.get(key) != "integer" or got != want:
                reasons.append("value:" + key)
            continue
        if key in ("totalOrderAmount", "growthRate"):
            if types.get(key) != "number":
                reasons.append("type:" + key)
            else:
                try:
                    if Decimal(str(got)) != Decimal(want):
                        reasons.append("value:" + key)
                except Exception:
                    reasons.append("value:" + key)
            continue
        if key == "id":
            if types.get(key) != "string" or str(got).lower() != want.lower():
                reasons.append("value:" + key)
            continue
        if got != want or types.get(key) != "string":
            reasons.append("value:" + key)
    return reasons


def auth_ok(record):
    reasons = []
    if record.get("status") != 401:
        reasons.append("status")
    if record.get("bodyBytes") != 0:
        reasons.append("body")
    if record.get("mediaType"):
        reasons.append("media")
    if not record.get("bearerChallenge"):
        reasons.append("challenge")
    return reasons


def evaluate(expect, dotnet, java, expected):
    reasons = []
    if dotnet.get("error") or java.get("error"):
        return False, ["transport"]
    if expect == "parity200":
        reasons.extend("dotnet:" + item for item in snapshot_ok(dotnet, expected))
        reasons.extend("java:" + item for item in snapshot_ok(java, expected))
    elif expect == "parity401":
        reasons.extend("dotnet:" + item for item in auth_ok(dotnet))
        reasons.extend("java:" + item for item in auth_ok(java))
    elif expect == "java401-dotnet200":
        reasons.extend("dotnet:" + item for item in snapshot_ok(dotnet, expected))
        reasons.extend("java:" + item for item in auth_ok(java))
    elif expect == "parity404":
        reasons.extend("dotnet:" + item for item in problem_ok(dotnet, 404, "资源不存在", "暂无销售看板数据"))
        reasons.extend("java:" + item for item in problem_ok(java, 404, "资源不存在", "暂无销售看板数据"))
    elif expect == "parity500":
        reasons.extend("dotnet:" + item for item in problem_ok(dotnet, 500, "服务器内部错误", None))
        reasons.extend("java:" + item for item in problem_ok(java, 500, "服务器内部错误", None))
        if (dotnet.get("values") or {}).get("detail") == (java.get("values") or {}).get("detail"):
            pass
    elif expect.startswith("java403-dotnet"):
        tail = expect.split("dotnet", 1)[1]
        reasons.extend("java:" + item for item in problem_ok(java, 403, "无权访问", "无权读取全局销售快照"))
        if java.get("mediaType") == "application/problem+json":
            reasons.append("java:problem-json")
        if tail == "200":
            reasons.extend("dotnet:" + item for item in snapshot_ok(dotnet, expected))
        elif tail == "404":
            reasons.extend("dotnet:" + item for item in problem_ok(dotnet, 404, "资源不存在", "暂无销售看板数据"))
        elif tail == "500":
            reasons.extend("dotnet:" + item for item in problem_ok(dotnet, 500, "服务器内部错误", None))
        if dotnet.get("status") == 403:
            reasons.append("dotnet:403-not-new-policy")
    else:
        reasons.append("expect")
    return not reasons, reasons


def emit(record):
    print(json.dumps(record, ensure_ascii=False, default=str))


def sql_literal(value):
    if value is None:
        return "NULL"
    if isinstance(value, bool):
        return "1" if value else "0"
    if isinstance(value, int):
        return str(value)
    return "N'" + str(value).replace("'", "''") + "'"


def emit_sql(phase):
    rows = [POPULATED_ROW, OLDER_ROW] if phase == "populated" else [BOUNDARY_ROW]
    lines = ["SET NOCOUNT ON;", "USE ErpP1Synthetic;", "DELETE FROM dbo.SalesDashboards;"]
    for row in rows:
        lines.append(
            "INSERT INTO dbo.SalesDashboards (Id, StatDate, TotalOrders, TotalOrderAmount, ShippedOrders, "
            "CompletedOrders, TotalCustomers, NewCustomers, TopProducts, SalesTrend, GrowthRate, CreatedAt, "
            "CreatedBy, UpdatedAt, UpdatedBy, IsDeleted) VALUES ("
            + ",".join([
                sql_literal(row["id"]), sql_literal(row["statDate"]), sql_literal(row["totalOrders"]),
                sql_literal(row["totalOrderAmount"]), sql_literal(row["shippedOrders"]),
                sql_literal(row["completedOrders"]), sql_literal(row["totalCustomers"]),
                sql_literal(row["newCustomers"]), sql_literal(row["topProducts"]),
                sql_literal(row["salesTrend"]), sql_literal(row["growthRate"]),
                sql_literal(row["createdAt"]), sql_literal(row["createdBy"]),
                sql_literal(row["updatedAt"]), sql_literal(row["updatedBy"]),
                "0",
            ]) + ");"
        )
    print("\n".join(lines))


def planned_pairs():
    return sum(count for phase in PHASES.values() for _, count, _ in phase)


def cmd_plan_count():
    rows = []
    for phase, items in PHASES.items():
        for identity, count, expect in items:
            rows.append({"phase": phase, "identity": identity, "count": count, "expect": expect})
    emit({"pairedRequests": planned_pairs(), "minimum": 100, "scenarios": rows,
          "performance": {"warmup": 4, "requests": 40, "concurrency": 4, "coldRounds": 2,
                          "coldRestartsProcess": True}})
    if planned_pairs() < 100:
        raise SystemExit(2)


def cmd_self_check():
    os.environ.setdefault("P1_JWT_SECRET", "synthetic-p1-secret-value-0123456789")
    os.environ.setdefault("P1_JWT_ISSUER", "erp-p1-synthetic")
    os.environ.setdefault("P1_JWT_AUDIENCE", "erp-p1-synthetic")
    token = issue(require_secret(), "approved-a")
    payload = b64json(token.split(".")[1])
    if payload.get(NAME_CLAIM) != "pilot.reader" or payload.get("TenantId") != "tenant-a":
        raise SystemExit("namespaced name claim missing")
    none_header = b64json(issue(require_secret(), "alg-none").split(".")[0])
    if none_header.get("alg") != "none":
        raise SystemExit("alg none fixture broken")
    good_dotnet = fake_snapshot(POPULATED_ROW)
    good_java = fake_snapshot(POPULATED_ROW)
    ok, _ = evaluate("parity200", good_dotnet, good_java, POPULATED_ROW)
    if not ok:
        raise SystemExit("parity200 self-test failed")
    string_amount = fake_snapshot(POPULATED_ROW)
    string_amount["types"]["totalOrderAmount"] = "string"
    ok, _ = evaluate("parity200", good_dotnet, string_amount, POPULATED_ROW)
    if ok:
        raise SystemExit("string amount was accepted")
    unauth = {"status": 401, "mediaType": None, "bodyBytes": 0, "bearerChallenge": True}
    ok, _ = evaluate("parity401", unauth, unauth, None)
    if not ok:
        raise SystemExit("401 self-test failed")
    dirty = dict(unauth)
    dirty["bodyBytes"] = 2
    ok, _ = evaluate("parity401", unauth, dirty, None)
    if ok:
        raise SystemExit("401 body was accepted")
    ok, reasons = evaluate("java401-dotnet200", good_dotnet, unauth, POPULATED_ROW)
    if not ok:
        raise SystemExit("hs384 split contract failed " + ",".join(reasons))
    ok, _ = evaluate("java401-dotnet200", unauth, unauth, POPULATED_ROW)
    if ok:
        raise SystemExit("old hs384 200 was not required")
    denied = fake_problem(403, "无权访问", "无权读取全局销售快照")
    ok, reasons = evaluate("java403-dotnet200", good_dotnet, denied, POPULATED_ROW)
    if not ok:
        raise SystemExit("403 policy self-test failed " + ",".join(reasons))
    ok, _ = evaluate("java403-dotnet200", denied, denied, POPULATED_ROW)
    if ok:
        raise SystemExit("dotnet 403 was treated as the old contract")
    missing = fake_problem(500, "服务器内部错误", "sql detail one")
    other = fake_problem(500, "服务器内部错误", "generic fault")
    ok, _ = evaluate("parity500", missing, other, None)
    if not ok:
        raise SystemExit("500 detail difference was rejected")
    other_title = fake_problem(500, "其它错误", "generic fault")
    ok, _ = evaluate("parity500", missing, other_title, None)
    if ok:
        raise SystemExit("500 title mismatch was accepted")
    short = dict(os.environ)
    os.environ["P1_JWT_SECRET"] = "too-short"
    try:
        require_secret()
        raise SystemExit("short secret was accepted")
    except SystemExit as exc:
        if "32" not in str(exc):
            raise
    os.environ["P1_JWT_SECRET"] = short["P1_JWT_SECRET"]
    os.environ["P1_ALLOWED_IDENTITIES"] = DEFAULT_ALLOWLIST
    approved = issue(require_secret(), "approved-a")
    checks = {
        "approved": decide_entry("GET", ROUTE, False, ENTRY_VALUE, "Bearer " + approved),
        "stranger": decide_entry("GET", ROUTE, False, ENTRY_VALUE, "Bearer " + issue(require_secret(), "stranger")),
        "unique-name": decide_entry("GET", ROUTE, False, ENTRY_VALUE, "Bearer " + issue(require_secret(), "unique-name-only")),
        "anonymous": decide_entry("GET", ROUTE, False, ENTRY_VALUE, None),
        "bad-sig": decide_entry("GET", ROUTE, False, ENTRY_VALUE, "Bearer " + issue(require_secret(), "bad-sig")),
        "expired": decide_entry("GET", ROUTE, False, ENTRY_VALUE, "Bearer " + issue(require_secret(), "expired")),
        "alg-none": decide_entry("GET", ROUTE, False, ENTRY_VALUE, "Bearer " + issue(require_secret(), "alg-none")),
        "hs384": decide_entry("GET", ROUTE, False, ENTRY_VALUE, "Bearer " + issue(require_secret(), "hs384")),
        "skew": decide_entry("GET", ROUTE, False, ENTRY_VALUE, "Bearer " + issue(require_secret(), "skew")),
        "overview": decide_entry("GET", "/api/Dashboard/overview", False, ENTRY_VALUE, "Bearer " + approved),
        "refresh": decide_entry("POST", "/api/Dashboard/refresh-all", False, ENTRY_VALUE, "Bearer " + approved),
    }
    if checks["approved"]["forward"] is not True:
        raise SystemExit("approved entry was not forwarded")
    if not json_utf8("application/json; charset=utf-8") or not json_utf8("application/json;charset=UTF-8"):
        raise SystemExit("json charset spacing was rejected")
    if json_utf8("application/problem+json") or json_utf8("application/problem+json; charset=utf-8") or json_utf8("application/json"):
        raise SystemExit("non-json or charset-less media was accepted")
    if checks["skew"]["forward"] is not True:
        raise SystemExit("within-skew token was rejected")
    for name in ("stranger", "unique-name"):
        if checks[name]["forward"] or checks[name]["status"] != 403:
            raise SystemExit(name + " was forwarded or not denied")
    for name in ("anonymous", "bad-sig", "expired", "alg-none", "hs384"):
        if checks[name]["forward"] or checks[name]["status"] != 401:
            raise SystemExit(name + " was not an empty authentication failure")
    for name in ("overview", "refresh"):
        if checks[name]["forward"] or checks[name]["reason"] != "boundary":
            raise SystemExit(name + " crossed the entry boundary")
    emit({
        "selfCheck": "pass", "pairedPlan": planned_pairs(), "namespacedClaim": NAME_CLAIM,
        "usernameClaim": "namespaced-name-only", "entryGuard": "pass", "coldRounds": 2,
    })


def fake_snapshot(expected):
    values = {}
    types = {}
    for key, want in expected.items():
        if key in ("totalOrderAmount", "growthRate"):
            values[key] = format(Decimal(want), "f")
            types[key] = "number"
        elif isinstance(want, int) and not isinstance(want, bool):
            values[key] = want
            types[key] = "integer"
        elif isinstance(want, bool):
            values[key] = want
            types[key] = "boolean"
        else:
            values[key] = want
            types[key] = "null" if want is None else "string"
    return {"status": 200, "mediaType": JSON_MEDIA, "fields": list(SNAPSHOT_FIELDS), "values": values, "types": types}


def fake_problem(status, title, detail):
    values = {
        "status": status, "title": title, "detail": detail, "instance": ROUTE,
        "traceId": "synthetic-trace", "timestamp": "2026-06-03T06:01:00Z",
    }
    return {
        "status": status, "mediaType": JSON_MEDIA, "fields": list(PROBLEM_FIELDS),
        "values": values,
        "types": {key: json_type(value) if not isinstance(value, str) else "string" for key, value in values.items()},
    }


def cmd_once():
    url, identity = sys.argv[2], sys.argv[3]
    entry = len(sys.argv) > 4 and sys.argv[4] == "entry"
    emit(capture(url, identity, entry=entry))


def cmd_batch():
    phase, dotnet_url, java_url, output = sys.argv[2:6]
    expected = PHASE_ROW.get(phase)
    rows = []
    for identity, count, expect in PHASES[phase]:
        for repeat in range(1, count + 1):
            left = capture(dotnet_url, "approved-a" if identity == "boundary" else identity)
            right = capture(java_url, "approved-a" if identity == "boundary" else identity)
            ok, reasons = evaluate(expect, left, right, expected)
            rows.append({
                "phase": phase, "scenario": identity, "repeat": repeat, "expect": expect,
                "ok": ok, "reasons": reasons, "dotnet": left, "java": right,
            })
    with open(output, "w", encoding="utf-8") as handle:
        for row in rows:
            handle.write(json.dumps(row, ensure_ascii=False, default=str) + "\n")
    failed = [row for row in rows if not row["ok"]]
    emit({"phase": phase, "count": len(rows), "failed": len(failed),
          "firstReasons": failed[0]["reasons"] if failed else []})
    if failed:
        raise SystemExit(1)


def percentile(samples, fraction):
    ordered = sorted(samples)
    rank = max(1, math.ceil(fraction * len(ordered)))
    return ordered[rank - 1]


def cmd_perf():
    url, output = sys.argv[2], sys.argv[3]
    warmup, total, workers = 4, 40, 4
    for _ in range(warmup):
        capture(url, "approved-a")
    samples = []
    lock = threading.Lock()

    def one(_):
        record = capture(url, "approved-a")
        with lock:
            samples.append(record)

    threads = []
    started = time.perf_counter()
    next_index = 0
    while next_index < total or threads:
        threads = [item for item in threads if item.is_alive()]
        while next_index < total and len(threads) < workers:
            thread = threading.Thread(target=one, args=(next_index,))
            thread.start()
            threads.append(thread)
            next_index += 1
        if threads:
            threads[0].join(timeout=0.05)
    wall = elapsed(started)
    errors = [item for item in samples if item.get("error")]
    latencies = [item["elapsedMs"] for item in samples if "elapsedMs" in item and not item.get("error")]
    statuses = {}
    for item in samples:
        key = str(item.get("status", item.get("error", "error")))
        statuses[key] = statuses.get(key, 0) + 1
    fivexx = sum(1 for item in samples if isinstance(item.get("status"), int) and item["status"] >= 500)
    summary = {
        "url": url, "warmup": warmup, "requests": total, "concurrency": workers,
        "completed": len(samples), "errors": len(errors), "wallMs": wall,
        "p95Ms": percentile(latencies, 0.95) if latencies else None,
        "statusCounts": statuses, "fiveXx": fivexx,
        "fiveXxRatio": (fivexx / len(samples)) if samples else None,
        "credible": len(errors) == 0 and len(samples) == total,
    }
    with open(output, "w", encoding="utf-8") as handle:
        handle.write(json.dumps(summary, ensure_ascii=False) + "\n")
    emit(summary)
    if not summary["credible"]:
        raise SystemExit(1)


class GateHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        self.route("GET")

    def do_POST(self):
        self.route("POST")

    def route(self, method):
        path = self.path.split("?", 1)[0]
        query = "?" in self.path
        with open(self.server.control_path, encoding="utf-8") as handle:
            target = handle.read().strip()
        decision = decide_entry(method, path, query, self.headers.get(ENTRY_HEADER), self.headers.get("Authorization"))
        if not decision["forward"]:
            self.server.record(method, path, "denied", target, decision["reason"], decision["identityClass"])
            if decision["status"] == 401:
                self.send_response(401)
                self.send_header("WWW-Authenticate", "Bearer")
                self.send_header("Content-Length", "0")
                self.send_header("X-P1-Gate", "denied")
                self.end_headers()
                return
            body = b'{"status":403,"title":"test entry denied"}'
            self.send_response(403)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("X-P1-Gate", "denied")
            self.end_headers()
            self.wfile.write(body)
            return
        origin = self.server.java_origin if target == "java" else self.server.dotnet_origin
        outbound = {"Authorization": self.headers.get("Authorization", "")}
        request = urllib.request.Request(origin + ROUTE, headers=outbound, method="GET")
        try:
            upstream = urllib.request.urlopen(request, timeout=20)
        except urllib.error.HTTPError as exc:
            upstream = exc
        except OSError:
            self.server.record(method, path, "unavailable", target, "unavailable", decision["identityClass"])
            self.send_response(502)
            self.send_header("X-P1-Gate", "unavailable")
            self.end_headers()
            return
        with upstream:
            raw = upstream.read()
            self.server.record(method, path, "forwarded", target, decision["reason"], decision["identityClass"])
            self.send_response(upstream.status)
            for name in ("Content-Type", "WWW-Authenticate"):
                value = upstream.headers.get(name)
                if value:
                    self.send_header(name, value)
            self.send_header("X-P1-Gate", "forwarded")
            self.send_header("X-P1-Upstream", target)
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

    def log_message(self, fmt, *args):
        return


def cmd_gate():
    port = int(sys.argv[2])
    control, java_origin, dotnet_origin, log_path = sys.argv[3:7]
    server = ThreadingHTTPServer(("0.0.0.0", port), GateHandler)
    server.control_path = control
    server.java_origin = java_origin.rstrip("/")
    server.dotnet_origin = dotnet_origin.rstrip("/")
    server.log_lock = threading.Lock()

    def record(method, path, action, target, reason, identity_class):
        line = json.dumps({
            "method": method, "path": path, "action": action, "target": target,
            "reason": reason, "identityClass": identity_class,
            "at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        })
        with server.log_lock:
            with open(log_path, "a", encoding="utf-8") as handle:
                handle.write(line + "\n")

    server.record = record
    server.serve_forever()


def cmd_gate_negatives():
    base = sys.argv[2].rstrip("/")
    results = []

    def hit(method, path, entry, identity=None):
        headers = {ENTRY_HEADER: ENTRY_VALUE} if entry else {}
        if identity:
            token = issue(require_secret(), identity)
            if token:
                headers["Authorization"] = "Bearer " + token
        request = urllib.request.Request(base + path, headers=headers, method=method)
        try:
            response = urllib.request.urlopen(request, timeout=20)
        except urllib.error.HTTPError as exc:
            response = exc
        with response:
            raw = response.read()
            return {
                "method": method, "path": path.split("?", 1)[0], "entry": entry,
                "identity": identity, "status": response.status,
                "gate": response.headers.get("X-P1-Gate"),
                "upstream": response.headers.get("X-P1-Upstream"),
                "mediaType": response.headers.get("Content-Type"),
                "wwwAuthenticate": response.headers.get("WWW-Authenticate"),
                "bodyBytes": len(raw),
            }

    planned = [("boundary", method, path, True, "approved-a") for method, path in FORBIDDEN_ROUTES]
    planned.append(("query", "GET", ROUTE + "?x=1", True, "approved-a"))
    planned.append(("no-entry", "GET", ROUTE, False, "approved-a"))
    planned.append(("anonymous", "GET", ROUTE, True, "anonymous"))
    planned.append(("stranger", "GET", ROUTE, True, "stranger"))
    planned.append(("unique-name", "GET", ROUTE, True, "unique-name-only"))
    for label, method, path, entry, identity in planned:
        item = hit(method, path, entry, identity)
        item["label"] = label
        results.append(item)

    def locally_denied(item, status):
        return item["status"] == status and item["gate"] == "denied" and not item["upstream"]

    anonymous = next(item for item in results if item["label"] == "anonymous")
    ok = all(locally_denied(item, 403) for item in results if item["label"] != "anonymous") and (
        locally_denied(anonymous, 401) and anonymous["bodyBytes"] == 0 and not anonymous["mediaType"]
        and str(anonymous["wwwAuthenticate"] or "").startswith("Bearer")
    )
    emit({"ok": ok, "results": [
        {key: value for key, value in item.items() if key != "wwwAuthenticate"} for item in results
    ]})
    if not ok:
        raise SystemExit(1)


def cmd_gate_audit():
    log_path = sys.argv[2]
    forwarded = []
    denied = []
    with open(log_path, encoding="utf-8") as handle:
        for line in handle:
            if not line.strip():
                continue
            item = json.loads(line)
            if item["action"] == "forwarded":
                forwarded.append(item)
            if item["action"] == "denied":
                denied.append(item)
    bad = [
        item for item in forwarded
        if item.get("method") != "GET" or item.get("path") != ROUTE
        or item.get("reason") != "forward" or item.get("identityClass") != "approved"
    ]
    needed = {route for route in FORBIDDEN_ROUTES}
    seen = {(item["method"], item["path"]) for item in denied}
    targets = {item.get("target") for item in forwarded}
    unapproved_targets = {item.get("target") for item in denied if item.get("reason") == "unapproved"}
    unauthenticated_targets = {item.get("target") for item in denied if item.get("reason") == "unauthenticated"}
    ok = (
        not bad and needed.issubset(seen) and targets == {"java", "dotnet"}
        and {"java", "dotnet"}.issubset(unapproved_targets)
        and {"java", "dotnet"}.issubset(unauthenticated_targets)
    )
    emit({
        "forwarded": len(forwarded),
        "denied": len(denied),
        "unexpectedForwards": len(bad),
        "targets": sorted(targets),
        "unapprovedTargets": sorted(unapproved_targets),
        "forbiddenSeen": sorted(method + " " + path for method, path in seen if (method, path) in needed),
        "ok": ok,
    })
    if not ok:
        raise SystemExit(1)


def main():
    command = sys.argv[1] if len(sys.argv) > 1 else ""
    if command == "self-check":
        cmd_self_check()
    elif command == "plan-count":
        cmd_plan_count()
    elif command == "emit-sql":
        emit_sql(sys.argv[2])
    elif command == "once":
        cmd_once()
    elif command == "batch":
        cmd_batch()
    elif command == "perf":
        cmd_perf()
    elif command == "gate":
        cmd_gate()
    elif command == "gate-negatives":
        cmd_gate_negatives()
    elif command == "gate-audit":
        cmd_gate_audit()
    else:
        raise SystemExit("usage: self-check | plan-count | emit-sql | once | batch | perf | gate | gate-audit")


if __name__ == "__main__":
    main()
