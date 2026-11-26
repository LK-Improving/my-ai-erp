"""Isolated P2 sales-order probe. Synthetic tokens and rows only. No production hosts."""

import hashlib
import hmac
import json
import os
import time
import urllib.error
import urllib.request
from decimal import Decimal, InvalidOperation

NAME_CLAIM = "http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name"
ROLE_CLAIM = "http://schemas.microsoft.com/ws/2008/06/identity/claims/role"
TENANT_A = "11111111-1111-4111-8111-111111111111"
TENANT_B = "22222222-2222-4222-8222-222222222222"
CUSTOMER_A = "33333333-3333-4333-8333-333333333331"
CUSTOMER_B = "33333333-3333-4333-8333-333333333332"
PRODUCT_A = "55555555-5555-4555-8555-555555555551"
PRODUCT_B = "55555555-5555-4555-8555-555555555552"
ORDER_PARTIAL = "66666666-6666-4666-8666-666666666661"
ORDER_EMPTY = "66666666-6666-4666-8666-666666666662"
ORDER_DELETED = "66666666-6666-4666-8666-666666666663"
ORDER_OTHER = "66666666-6666-4666-8666-666666666664"
ITEM_PARTIAL = "77777777-7777-4777-8777-777777777771"
ITEM_OTHER = "77777777-7777-4777-8777-777777777772"
UNKNOWN_ID = "88888888-8888-4888-8888-888888888888"
APPROVED_NAME = "pilot.reader"
OTHER_NAME = "other.reader"
FIXTURE_IDS = {ORDER_PARTIAL, ORDER_EMPTY, ORDER_DELETED, ORDER_OTHER}
ORDER_REQUIRED = [
    "id", "orderNumber", "customerId", "orderDate", "status",
    "totalAmount", "discountAmount", "taxAmount", "netAmount", "grossMargin", "items",
]
ORDER_OPTIONAL = ["customerName", "deliveryDate", "salesPerson", "notes"]
ITEM_REQUIRED = ["productId", "quantity", "unitPrice", "discount", "lineTotal"]
ITEM_OPTIONAL = ["productName"]
PROBLEM_FIELDS = ["status", "title", "detail", "instance", "traceId", "timestamp"]
STATUS_NAMES = {
    "Draft", "PendingApproval", "Approved", "Processing",
    "Shipped", "Delivered", "Completed", "Cancelled", "Rejected",
}
MONEY_FIELDS = ("totalAmount", "discountAmount", "taxAmount", "netAmount", "grossMargin")
ITEM_MONEY = ("unitPrice", "discount", "lineTotal")
PARTIAL_MONEY = {
    "totalAmount": "100.50",
    "discountAmount": "10.00",
    "taxAmount": "9.05",
    "netAmount": "99.55",
    "grossMargin": "20.10",
}
EMPTY_MONEY = {
    "totalAmount": "9999999999999999.99",
    "discountAmount": "0.00",
    "taxAmount": "0.01",
    "netAmount": "9999999999999999.99",
    "grossMargin": "-9999999999999999.99",
}
PARTIAL_ITEM = {"quantity": 2, "unitPrice": "50.25", "discount": "5.00", "lineTotal": "80.00"}
FROZEN_STEP_NAMES = {
    "Draft": ["订单创建"],
    "PendingApproval": ["订单创建"],
    "Approved": ["订单创建", "订单确认"],
    "Processing": ["订单创建", "订单确认", "生产中"],
    "Shipped": ["订单创建", "订单确认", "生产中", "已发货"],
    "Delivered": ["订单创建", "订单确认", "生产中", "已发货"],
    "Completed": ["订单创建", "订单确认", "生产中"],
    "Cancelled": ["订单创建"],
    "Rejected": ["订单创建"],
}
STEP_DETAIL = {
    "订单创建": ("已完成", True, None),
    "订单确认": ("已完成", True, None),
    "生产中": ("进行中", False, "已创建生产订单"),
    "已发货": ("已完成", False, "物流单号待更新"),
}


def b64url(raw):
    import base64
    return base64.urlsafe_b64encode(raw).rstrip(b"=")


def b64json(segment):
    import base64
    pad = "=" * ((4 - len(segment) % 4) % 4)
    return json.loads(base64.urlsafe_b64decode(segment + pad))


def emit(record):
    print(json.dumps(record, ensure_ascii=False, default=str, separators=(",", ":")))


def require_secret():
    secret = os.environ.get("P2_JWT_SECRET", "")
    if len(secret.encode("utf-8")) < 32:
        raise SystemExit("P2_JWT_SECRET must be at least 32 UTF-8 bytes")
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
    issuer = os.environ.get("P2_JWT_ISSUER", "erp-p2-synthetic")
    audience = os.environ.get("P2_JWT_AUDIENCE", "erp-p2-synthetic")
    header = {"alg": "HS256", "typ": "JWT"}
    payload = {
        "iss": issuer,
        "aud": audience,
        "exp": now + 3600,
        NAME_CLAIM: APPROVED_NAME,
        "TenantId": TENANT_A,
        ROLE_CLAIM: "Admin",
        "permission": "*",
        "sub": "not-used",
    }
    key = secret
    if identity == "anonymous":
        return None
    if identity == "approved-a":
        pass
    elif identity == "tenant-b":
        payload[NAME_CLAIM] = OTHER_NAME
        payload["TenantId"] = TENANT_B
    elif identity == "stranger":
        payload[NAME_CLAIM] = "stranger"
    elif identity == "missing-name":
        del payload[NAME_CLAIM]
    elif identity == "missing-tenant":
        del payload["TenantId"]
    elif identity == "unique-name-only":
        del payload[NAME_CLAIM]
        payload["unique_name"] = APPROVED_NAME
    elif identity == "bad-sig":
        key = "synthetic-invalid-signing-key-012345678901"
    elif identity == "hs384":
        header = {"alg": "HS384", "typ": "JWT"}
    else:
        raise SystemExit("unknown identity " + identity)
    return sign(key, header, payload)


def allowlist():
    raw = os.environ.get("P2_ALLOWED_IDENTITIES", APPROVED_NAME + "@" + TENANT_A)
    return [item.strip() for item in raw.split(",") if item.strip()]


def identity_pair(identity):
    secret = require_secret()
    token = issue(secret, identity)
    if not token:
        return None
    payload = b64json(token.split(".")[1])
    name = payload.get(NAME_CLAIM)
    tenant = payload.get("TenantId")
    if not isinstance(name, str) or not isinstance(tenant, str) or not name or not tenant:
        return None
    return name + "@" + tenant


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


def money_ok(value, want):
    try:
        amount = Decimal(str(value))
        exponent = amount.as_tuple().exponent
        if not isinstance(exponent, int) or exponent < -2:
            return False
        return amount.quantize(Decimal("0.01")) == Decimal(want).quantize(Decimal("0.01"))
    except (InvalidOperation, ValueError, ArithmeticError):
        return False


def norm(value):
    if isinstance(value, Decimal):
        return format(value, "f")
    if isinstance(value, list):
        return [norm(item) for item in value]
    if isinstance(value, dict):
        return {key: norm(item) for key, item in value.items()}
    return value


def keys_ok(keys, required, optional):
    keyset = set(keys)
    return set(required) <= keyset <= set(required) | set(optional)


def compact_item(item):
    if not isinstance(item, dict):
        return {"keys": [], "bad": True}
    return {
        "keys": sorted(item.keys()),
        "productId": norm(item.get("productId")),
        "productName": norm(item.get("productName")) if "productName" in item else None,
        "quantity": norm(item.get("quantity")),
        "quantityType": "integer" if isinstance(item.get("quantity"), int) and not isinstance(item.get("quantity"), bool) else type(item.get("quantity")).__name__,
        "unitPrice": norm(item.get("unitPrice")),
        "discount": norm(item.get("discount")),
        "lineTotal": norm(item.get("lineTotal")),
    }


def compact_order(item):
    stored = {}
    for key in ORDER_REQUIRED + ORDER_OPTIONAL:
        if key == "items" or key not in item:
            continue
        stored[key] = norm(item.get(key))
    items = item.get("items")
    return {
        "id": str(item.get("id", "")).lower(),
        "keys": sorted(item.keys()),
        "values": stored,
        "items": [compact_item(entry) for entry in items] if isinstance(items, list) else None,
    }


def capture(url, identity, timeout=60):
    token = issue(require_secret(), identity)
    headers = {}
    if token:
        headers["Authorization"] = "Bearer " + token
    request = urllib.request.Request(url, headers=headers, method="GET")
    try:
        response = urllib.request.urlopen(request, timeout=timeout)
    except urllib.error.HTTPError as exc:
        response = exc
    except OSError as exc:
        return {"identity": identity, "url": url, "error": type(exc).__name__}
    with response:
        raw = response.read()
        www = response.headers.get("WWW-Authenticate")
        media = response.headers.get("Content-Type")
        record = {
            "identity": identity,
            "status": response.status,
            "mediaType": media,
            "bodyBytes": len(raw),
            "bearerChallenge": bool(www and www.startswith("Bearer")),
            "text": "",
            "fields": [],
            "values": {},
            "fixtureIds": [],
            "idCount": 0,
            "orders": [],
            "object": None,
        }
        if not raw:
            return record
        text = raw.decode("utf-8", "replace")
        record["text"] = text[:1500]
        try:
            data = json.loads(text, parse_float=Decimal)
        except (UnicodeError, json.JSONDecodeError) as exc:
            record["parseError"] = type(exc).__name__
            return record
        if isinstance(data, list):
            ids = [str(item.get("id", "")).lower() for item in data if isinstance(item, dict)]
            record["idCount"] = len(ids)
            record["fixtureIds"] = [item for item in ids if item in FIXTURE_IDS]
            record["orders"] = [
                compact_order(item) for item in data
                if isinstance(item, dict) and str(item.get("id", "")).lower() in FIXTURE_IDS
            ]
            return record
        if isinstance(data, dict):
            record["fields"] = list(data.keys())
            record["values"] = {
                key: norm(value) for key, value in data.items() if not isinstance(value, (dict, list))
            }
            record["object"] = norm(data)
        return record


def auth_reasons(record):
    reasons = []
    if record.get("error"):
        return ["transport"]
    if record.get("status") != 401:
        reasons.append("status")
    if record.get("bodyBytes") != 0:
        reasons.append("body")
    if record.get("mediaType"):
        reasons.append("media")
    if not record.get("bearerChallenge"):
        reasons.append("challenge")
    return reasons


def problem_reasons(record, status):
    reasons = []
    if record.get("error"):
        return ["transport"]
    if record.get("status") != status:
        reasons.append("status")
    media = record.get("mediaType") or ""
    if media.lower().startswith("application/problem+json"):
        reasons.append("problem-json")
    if not json_utf8(media):
        reasons.append("media")
    fields = record.get("fields") or []
    for key in PROBLEM_FIELDS:
        if key not in fields:
            reasons.append("missing:" + key)
    values = record.get("values") or {}
    if values.get("status") != status:
        reasons.append("problem-status")
    detail = str(values.get("detail") or "")
    title = str(values.get("title") or "")
    if "销售快照" in detail or "销售看板" in detail or "销售快照" in title or "销售看板" in title:
        reasons.append("snapshot-copy")
    if not isinstance(values.get("traceId"), str) or not values.get("traceId"):
        reasons.append("traceId")
    if not isinstance(values.get("timestamp"), str) or not values.get("timestamp"):
        reasons.append("timestamp")
    return reasons


def leak_reasons(record, needles):
    text = (record.get("text") or "").lower()
    return ["leak:" + needle for needle in needles if needle.lower() in text]


def order_by_id(record, order_id):
    for order in record.get("orders") or []:
        if order.get("id") == order_id:
            return order
    return None


def compare_order(java_order, dotnet_order, expect_status, expect_number, expect_customer, money):
    reasons = []
    lead = []
    if java_order is None or dotnet_order is None:
        return ["missing-order"], lead
    if java_order.get("keys") != dotnet_order.get("keys"):
        reasons.append("field-set")
    for side, order in (("java", java_order), ("dotnet", dotnet_order)):
        if not keys_ok(order.get("keys") or [], ORDER_REQUIRED, ORDER_OPTIONAL):
            reasons.append(side + ":fields")
    values_j = java_order.get("values") or {}
    values_d = dotnet_order.get("values") or {}
    if values_j.get("status") != expect_status or values_j.get("status") not in STATUS_NAMES:
        reasons.append("java:status")
    if values_d.get("status") != expect_status:
        reasons.append("dotnet:status")
    if values_j.get("orderNumber") != expect_number or values_d.get("orderNumber") != expect_number:
        reasons.append("orderNumber")
    if values_j.get("customerName") != expect_customer or values_d.get("customerName") != expect_customer:
        reasons.append("customerName")
    for key, want in money.items():
        if not money_ok(values_j.get(key), want) or not money_ok(values_d.get(key), want):
            reasons.append("money:" + key)
    for key in ("orderDate", "deliveryDate"):
        if values_j.get(key) != values_d.get(key):
            reasons.append("date:" + key)
    items_j = java_order.get("items")
    items_d = dotnet_order.get("items")
    if not isinstance(items_j, list) or not isinstance(items_d, list) or len(items_j) != len(items_d):
        reasons.append("items")
        return reasons, lead
    for left, right in zip(items_j, items_d):
        if left.get("keys") != right.get("keys"):
            reasons.append("item-fields")
        if not keys_ok(left.get("keys") or [], ITEM_REQUIRED, ITEM_OPTIONAL):
            reasons.append("java:item-fields")
        if "productName" not in (left.get("keys") or []) or left.get("productName") is not None:
            reasons.append("java:product-name")
        if "productName" not in (right.get("keys") or []) or right.get("productName") is not None:
            reasons.append("dotnet:product-name")
        if left.get("quantityType") != "integer" or left.get("quantity") != right.get("quantity"):
            reasons.append("quantity")
        for key in ITEM_MONEY:
            if not money_ok(left.get(key), right.get(key) if right.get(key) is not None else "0"):
                reasons.append("item-money:" + key)
    return reasons, lead


def frozen_step_reasons(steps, stage):
    expected = FROZEN_STEP_NAMES.get(stage)
    if expected is None:
        return ["stage"]
    if not isinstance(steps, list) or [step.get("stepName") if isinstance(step, dict) else None for step in steps] != expected:
        return ["steps"]
    reasons = []
    for step in steps:
        name = step.get("stepName")
        status, has_time, remark = STEP_DETAIL[name]
        if step.get("status") != status:
            reasons.append("step-status")
        completed = step.get("completedAt")
        if has_time and not isinstance(completed, str):
            reasons.append("completedAt")
        if not has_time and completed is not None:
            reasons.append("completedAt")
        if remark is not None and step.get("remark") != remark:
            reasons.append("remark")
    return reasons


def wrapper_data(record):
    obj = record.get("object")
    if not isinstance(obj, dict):
        return None
    data = obj.get("data")
    if isinstance(data, dict):
        return data
    return None


def compare_fulfillment(java, dotnet, stage, number, order_id):
    reasons = []
    lead = []
    if java.get("error") or dotnet.get("error"):
        return ["transport"], lead
    if java.get("status") != 200:
        reasons.append("java:status")
    if dotnet.get("status") != 200:
        reasons.append("dotnet:status")
    if not json_utf8(java.get("mediaType")) or not json_utf8(dotnet.get("mediaType")):
        reasons.append("media")
    java_obj = java.get("object") if isinstance(java.get("object"), dict) else {}
    dotnet_obj = dotnet.get("object") if isinstance(dotnet.get("object"), dict) else {}
    lead.append("dotnet-keys:" + ",".join(sorted(dotnet_obj.keys())))
    if set(java_obj.keys()) != {"success", "message", "data"}:
        reasons.append("java:wrapper-keys")
    if java_obj.get("success") is not True:
        reasons.append("java:success")
    if java_obj.get("message") is not None:
        reasons.append("java:message")
    left = wrapper_data(java)
    right = wrapper_data(dotnet)
    if not isinstance(left, dict) or not isinstance(right, dict):
        reasons.append("shape")
        return reasons, lead
    for key in ("orderId", "orderNumber", "fulfillmentStage", "isCompleted", "steps"):
        if key not in left:
            reasons.append("java:data:" + key)
    if str(left.get("orderId", "")).lower() != order_id or str(right.get("orderId", "")).lower() != order_id:
        reasons.append("orderId")
    if str(left.get("orderNumber")) != number or str(right.get("orderNumber")) != number:
        reasons.append("orderNumber")
    if left.get("fulfillmentStage") != stage or right.get("fulfillmentStage") != stage:
        reasons.append("stage")
    if left.get("isCompleted") is not False or right.get("isCompleted") is not False:
        reasons.append("isCompleted")
    reasons.extend("java:" + item for item in frozen_step_reasons(left.get("steps"), stage))
    if norm(left.get("steps")) != norm(right.get("steps")):
        reasons.append("dotnet:steps")
    return reasons, lead


def list_membership(record, wanted, exact):
    found = record.get("fixtureIds") or []
    if exact:
        return record.get("idCount") == len(wanted) and found == wanted
    return set(wanted) <= set(found)


def evaluate(case, dotnet, java):
    kind = case["kind"]
    reasons = []
    lead = []
    if kind == "both-401":
        reasons.extend("dotnet:" + item for item in auth_reasons(dotnet))
        reasons.extend("java:" + item for item in auth_reasons(java))
    elif kind == "java-401":
        reasons.extend("java:" + item for item in auth_reasons(java))
        lead.append("dotnet-status:" + str(dotnet.get("status")))
    elif kind == "both-400":
        reasons.extend("dotnet:" + item for item in validation_reasons(dotnet))
        reasons.extend("java:" + item for item in validation_reasons(java))
    elif kind == "both-empty":
        reasons.extend("dotnet:" + item for item in empty_array_reasons(dotnet))
        reasons.extend("java:" + item for item in empty_array_reasons(java))
    elif kind == "java-403-dotnet-200":
        reasons.extend("java:" + item for item in problem_reasons(java, 403))
        if dotnet.get("status") != 200:
            reasons.append("dotnet:status")
        if dotnet.get("status") == 403:
            reasons.append("dotnet:403-not-new-policy")
    elif kind == "java-403-dotnet-open":
        reasons.extend("java:" + item for item in problem_reasons(java, 403))
        lead.append("dotnet-status:" + str(dotnet.get("status")))
        if dotnet.get("status") == 403:
            reasons.append("dotnet:403-not-new-policy")
    elif kind == "java-500":
        detail = case.get("detail")
        needles = case.get("needles") or []
        reasons.extend("java:" + item for item in server_error_reasons(java, needles, detail))
        if case.get("approvedDotnet200"):
            if dotnet.get("status") != 200:
                reasons.append("dotnet:status")
            if "P2-SO-OTHER" not in (dotnet.get("text") or ""):
                reasons.append("dotnet:missing-order")
            lead.append("approved:legacy-cross-tenant-200")
        else:
            reasons.extend("dotnet:" + item for item in server_error_reasons(dotnet, needles, detail))
    elif kind == "list-live":
        reasons.extend(list_reasons(java, dotnet, [ORDER_PARTIAL, ORDER_EMPTY], True, [ORDER_PARTIAL, ORDER_EMPTY, ORDER_OTHER], [ORDER_DELETED]))
        reasons.extend(pair_reasons(java, dotnet, ORDER_PARTIAL, "Processing", "P2-SO-PARTIAL", "P2 Customer A", PARTIAL_MONEY, PARTIAL_ITEM))
        reasons.extend(pair_reasons(java, dotnet, ORDER_EMPTY, "Draft", "P2-SO-EMPTY", "P2 Customer A", EMPTY_MONEY, None))
        lead.extend(pair_lead(java, dotnet, ORDER_PARTIAL))
        lead.extend(pair_lead(java, dotnet, ORDER_EMPTY))
    elif kind == "list-window":
        reasons.extend(list_reasons(java, dotnet, [ORDER_PARTIAL], True, [ORDER_PARTIAL, ORDER_OTHER], [ORDER_EMPTY, ORDER_DELETED]))
        reasons.extend(pair_reasons(java, dotnet, ORDER_PARTIAL, "Processing", "P2-SO-PARTIAL", "P2 Customer A", PARTIAL_MONEY, PARTIAL_ITEM))
        lead.extend(pair_lead(java, dotnet, ORDER_PARTIAL))
    elif kind == "fulfill-partial":
        add_reasons, add_lead = compare_fulfillment(java, dotnet, "Processing", "P2-SO-PARTIAL", ORDER_PARTIAL)
        reasons.extend(add_reasons)
        lead.extend(add_lead)
    elif kind == "fulfill-empty":
        add_reasons, add_lead = compare_fulfillment(java, dotnet, "Draft", "P2-SO-EMPTY", ORDER_EMPTY)
        reasons.extend(add_reasons)
        lead.extend(add_lead)
    else:
        reasons.append("kind")
    return not reasons, reasons, lead


def problem_json_charset(media):
    if not isinstance(media, str):
        return False
    parts = [part.strip() for part in media.split(";") if part.strip()]
    if not parts or parts[0].lower() != "application/problem+json":
        return False
    charset = None
    for part in parts[1:]:
        if "=" not in part:
            return False
        name, value = part.split("=", 1)
        if name.strip().lower() == "charset":
            charset = value.strip().strip('"').lower()
    return charset == "utf-8"


def validation_reasons(record):
    if record.get("error"):
        return ["transport"]
    reasons = []
    if record.get("status") != 400:
        reasons.append("status")
    if not problem_json_charset(record.get("mediaType")):
        reasons.append("media")
    if (record.get("values") or {}).get("title") != "One or more validation errors occurred.":
        reasons.append("title")
    return reasons


def empty_array_reasons(record):
    if record.get("error"):
        return ["transport"]
    reasons = []
    if record.get("status") != 200:
        reasons.append("status")
    if not json_utf8(record.get("mediaType")):
        reasons.append("media")
    if (record.get("text") or "").strip() != "[]":
        reasons.append("body")
    return reasons


def server_error_reasons(record, needles, detail):
    reasons = problem_reasons(record, 500)
    if set(record.get("fields") or []) != set(PROBLEM_FIELDS):
        reasons.append("fields")
    values = record.get("values") or {}
    if values.get("title") != "服务器内部错误":
        reasons.append("title")
    if values.get("detail") != detail:
        reasons.append("detail")
    reasons.extend(leak_reasons(record, needles))
    return reasons


def list_reasons(java, dotnet, java_exact, exact, dotnet_present, dotnet_absent):
    reasons = []
    if java.get("error") or dotnet.get("error"):
        return ["transport"]
    if java.get("status") != 200 or dotnet.get("status") != 200:
        reasons.append("status")
    if "success" in (java.get("fields") or []) or "data" in (java.get("fields") or []):
        reasons.append("java:wrapped-list")
    if not json_utf8(java.get("mediaType")) or not json_utf8(dotnet.get("mediaType")):
        reasons.append("media")
    if not list_membership(java, java_exact, exact):
        reasons.append("java:ids")
    found = set(dotnet.get("fixtureIds") or [])
    if not set(dotnet_present) <= found:
        reasons.append("dotnet:missing")
    if found & set(dotnet_absent):
        reasons.append("dotnet:present")
    return reasons


def pair_reasons(java, dotnet, order_id, status, number, customer, money, item):
    reasons, _lead = compare_order(
        order_by_id(java, order_id), order_by_id(dotnet, order_id), status, number, customer, money
    )
    if item is not None:
        java_order = order_by_id(java, order_id) or {}
        items = java_order.get("items") or []
        if len(items) != 1:
            reasons.append("item-count")
        elif items[0].get("quantity") != item["quantity"]:
            reasons.append("item-quantity")
        else:
            for key in ITEM_MONEY:
                if not money_ok(items[0].get(key), item[key]):
                    reasons.append("item:" + key)
        dotnet_items = (order_by_id(dotnet, order_id) or {}).get("items") or []
        if len(dotnet_items) != 1:
            reasons.append("dotnet:item-count")
    else:
        java_items = (order_by_id(java, order_id) or {}).get("items")
        dotnet_items = (order_by_id(dotnet, order_id) or {}).get("items")
        if java_items != [] or dotnet_items != []:
            reasons.append("empty-items")
    return reasons


def pair_lead(java, dotnet, order_id):
    _reasons, lead = compare_order(
        order_by_id(java, order_id),
        order_by_id(dotnet, order_id),
        "Draft",
        "x",
        "x",
        {},
    )
    return [order_id[:8] + ":" + item for item in lead]


def cases():
    window = "/api/SalesOrder?startDate=2024-06-15T00%3A00%3A00&endDate=2024-06-15T23%3A59%3A59"
    inverted = "/api/SalesOrder?startDate=2024-12-31T00%3A00%3A00&endDate=2024-01-01T00%3A00%3A00"
    illegal = "/api/SalesOrder?startDate=not-a-date"
    partial = "/api/SalesOrder/" + ORDER_PARTIAL + "/fulfillment"
    empty = "/api/SalesOrder/" + ORDER_EMPTY + "/fulfillment"
    deleted = "/api/SalesOrder/" + ORDER_DELETED + "/fulfillment"
    other = "/api/SalesOrder/" + ORDER_OTHER + "/fulfillment"
    unknown = "/api/SalesOrder/" + UNKNOWN_ID + "/fulfillment"
    return [
        {"name": "list-approved", "path": "/api/SalesOrder", "identity": "approved-a", "kind": "list-live"},
        {"name": "list-window", "path": window, "identity": "approved-a", "kind": "list-window"},
        {"name": "list-illegal-date", "path": illegal, "identity": "approved-a", "kind": "both-400"},
        {"name": "list-inverted", "path": inverted, "identity": "approved-a", "kind": "both-empty"},
        {"name": "list-anonymous", "path": "/api/SalesOrder", "identity": "anonymous", "kind": "both-401"},
        {"name": "list-bad-sig", "path": "/api/SalesOrder", "identity": "bad-sig", "kind": "both-401"},
        {"name": "list-hs384", "path": "/api/SalesOrder", "identity": "hs384", "kind": "java-401"},
        {"name": "list-unapproved", "path": "/api/SalesOrder", "identity": "tenant-b", "kind": "java-403-dotnet-200"},
        {"name": "fulfillment-partial", "path": partial, "identity": "approved-a", "kind": "fulfill-partial"},
        {"name": "fulfillment-empty", "path": empty, "identity": "approved-a", "kind": "fulfill-empty"},
        {"name": "fulfillment-deleted", "path": deleted, "identity": "approved-a", "kind": "java-500", "detail": "订单不存在: " + ORDER_DELETED, "needles": ["P2-SO-DELETED"]},
        {"name": "fulfillment-unknown", "path": unknown, "identity": "approved-a", "kind": "java-500", "detail": "订单不存在: " + UNKNOWN_ID, "needles": []},
        {"name": "fulfillment-cross", "path": other, "identity": "approved-a", "kind": "java-500", "detail": "订单不存在: " + ORDER_OTHER, "needles": ["P2-SO-OTHER", "P2 Customer B", TENANT_B], "approvedDotnet200": True},
        {"name": "fulfillment-anonymous", "path": partial, "identity": "anonymous", "kind": "both-401"},
        {"name": "fulfillment-unapproved", "path": partial, "identity": "tenant-b", "kind": "java-403-dotnet-open"},
    ]


def deny_calls():
    return [
        ("anonymous-list", "/api/SalesOrder", "anonymous", 401),
        ("anonymous-fulfillment", "/api/SalesOrder/" + ORDER_PARTIAL + "/fulfillment", "anonymous", 401),
        ("bad-sig-list", "/api/SalesOrder", "bad-sig", 401),
        ("hs384-list", "/api/SalesOrder", "hs384", 401),
        ("unapproved-list", "/api/SalesOrder", "tenant-b", 403),
        ("unapproved-fulfillment", "/api/SalesOrder/" + ORDER_PARTIAL + "/fulfillment", "tenant-b", 403),
        ("missing-name-list", "/api/SalesOrder", "missing-name", 403),
        ("missing-tenant-list", "/api/SalesOrder", "missing-tenant", 403),
    ]


def sql_n(value):
    return "N'" + value.replace("'", "''") + "'"


def sql_guid(value):
    return "'" + value + "'"


def build_sql():
    lines = [
        "SET NOCOUNT ON;",
        "USE ErpP2Synthetic;",
        "DELETE FROM dbo.SalesOrderItems WHERE SalesOrderId IN (" + ",".join(sql_guid(item) for item in (ORDER_PARTIAL, ORDER_EMPTY, ORDER_DELETED, ORDER_OTHER)) + ");",
        "DELETE FROM dbo.SalesOrders WHERE Id IN (" + ",".join(sql_guid(item) for item in (ORDER_PARTIAL, ORDER_EMPTY, ORDER_DELETED, ORDER_OTHER)) + ");",
        "DELETE FROM dbo.Customers WHERE Id IN (" + sql_guid(CUSTOMER_A) + "," + sql_guid(CUSTOMER_B) + ");",
        "DELETE FROM dbo.Products WHERE Id IN (" + sql_guid(PRODUCT_A) + "," + sql_guid(PRODUCT_B) + ");",
    ]
    lines.append(
        "INSERT INTO dbo.Customers (Id, CustomerCode, CustomerName, CreditLimit, CurrentBalance, Level, Status, CreatedAt, IsDeleted, TenantId) VALUES ("
        + sql_guid(CUSTOMER_A) + ", N'P2-CUST-A', N'P2 Customer A', 0, 0, 3, 0, '2024-06-01T00:00:00', CAST(0 AS bit), " + sql_guid(TENANT_A) + ");"
    )
    lines.append(
        "INSERT INTO dbo.Customers (Id, CustomerCode, CustomerName, CreditLimit, CurrentBalance, Level, Status, CreatedAt, IsDeleted, TenantId) VALUES ("
        + sql_guid(CUSTOMER_B) + ", N'P2-CUST-B', N'P2 Customer B', 0, 0, 3, 0, '2024-06-01T00:00:00', CAST(0 AS bit), " + sql_guid(TENANT_B) + ");"
    )
    lines.append(
        "INSERT INTO dbo.Products (Id, ProductCode, ProductName, CostPrice, StandardPrice, MinPrice, Weight, IsActive, SafetyStockLevel, LeadTimeDays, CreatedAt, IsDeleted, TenantId) VALUES ("
        + sql_guid(PRODUCT_A) + ", N'P2-PROD-A', N'P2 Product A', 30.00, 50.25, 0, 0, 1, 0, 0, '2024-06-01T00:00:00', CAST(0 AS bit), " + sql_guid(TENANT_A) + ");"
    )
    lines.append(
        "INSERT INTO dbo.Products (Id, ProductCode, ProductName, CostPrice, StandardPrice, MinPrice, Weight, IsActive, SafetyStockLevel, LeadTimeDays, CreatedAt, IsDeleted, TenantId) VALUES ("
        + sql_guid(PRODUCT_B) + ", N'P2-PROD-B', N'P2 Product B', 1.00, 3.00, 0, 0, 1, 0, 0, '2024-06-01T00:00:00', CAST(0 AS bit), " + sql_guid(TENANT_B) + ");"
    )
    lines.append(
        "INSERT INTO dbo.SalesOrders (Id, OrderNumber, CustomerId, OrderDate, DeliveryDate, Status, TotalAmount, DiscountAmount, TaxAmount, NetAmount, GrossMargin, SalesPerson, Notes, CreatedAt, UpdatedAt, IsDeleted, TenantId) VALUES ("
        + sql_guid(ORDER_PARTIAL) + ", N'P2-SO-PARTIAL', " + sql_guid(CUSTOMER_A)
        + ", '2024-06-15T08:30:00', NULL, 3, 100.50, 10.00, 9.05, 99.55, 20.10, NULL, N'partial', '2024-06-15T08:00:00', '2024-06-15T10:00:00', CAST(0 AS bit), "
        + sql_guid(TENANT_A) + ");"
    )
    lines.append(
        "INSERT INTO dbo.SalesOrders (Id, OrderNumber, CustomerId, OrderDate, DeliveryDate, Status, TotalAmount, DiscountAmount, TaxAmount, NetAmount, GrossMargin, SalesPerson, Notes, CreatedAt, UpdatedAt, IsDeleted, TenantId) VALUES ("
        + sql_guid(ORDER_EMPTY) + ", N'P2-SO-EMPTY', " + sql_guid(CUSTOMER_A)
        + ", '0001-01-01T00:00:00', '9999-12-31T23:59:59', 0, 9999999999999999.99, 0.00, 0.01, 9999999999999999.99, -9999999999999999.99, N'boundary', NULL, '0001-01-01T00:00:00', NULL, CAST(0 AS bit), "
        + sql_guid(TENANT_A) + ");"
    )
    lines.append(
        "INSERT INTO dbo.SalesOrders (Id, OrderNumber, CustomerId, OrderDate, DeliveryDate, Status, TotalAmount, DiscountAmount, TaxAmount, NetAmount, GrossMargin, SalesPerson, Notes, CreatedAt, UpdatedAt, IsDeleted, TenantId) VALUES ("
        + sql_guid(ORDER_DELETED) + ", N'P2-SO-DELETED', " + sql_guid(CUSTOMER_A)
        + ", '2024-06-15T12:00:00', NULL, 7, 1.00, 0.00, 0.00, 1.00, 0.00, NULL, N'deleted', '2024-06-15T12:00:00', NULL, CAST(1 AS bit), "
        + sql_guid(TENANT_A) + ");"
    )
    lines.append(
        "INSERT INTO dbo.SalesOrders (Id, OrderNumber, CustomerId, OrderDate, DeliveryDate, Status, TotalAmount, DiscountAmount, TaxAmount, NetAmount, GrossMargin, SalesPerson, Notes, CreatedAt, UpdatedAt, IsDeleted, TenantId) VALUES ("
        + sql_guid(ORDER_OTHER) + ", N'P2-SO-OTHER', " + sql_guid(CUSTOMER_B)
        + ", '2024-06-15T09:00:00', NULL, 2, 3.00, 0.00, 0.00, 3.00, 1.00, N'other', NULL, '2024-06-15T09:00:00', NULL, CAST(0 AS bit), "
        + sql_guid(TENANT_B) + ");"
    )
    lines.append(
        "INSERT INTO dbo.SalesOrderItems (Id, SalesOrderId, ProductId, Quantity, UnitPrice, Discount, LineTotal, CostPrice, GrossMargin, CreatedAt, IsDeleted, TenantId) VALUES ("
        + sql_guid(ITEM_PARTIAL) + ", " + sql_guid(ORDER_PARTIAL) + ", " + sql_guid(PRODUCT_A)
        + ", 2, 50.25, 5.00, 80.00, 30.00, 20.00, '2024-06-15T08:00:00', CAST(0 AS bit), " + sql_guid(TENANT_A) + ");"
    )
    lines.append(
        "INSERT INTO dbo.SalesOrderItems (Id, SalesOrderId, ProductId, Quantity, UnitPrice, Discount, LineTotal, CostPrice, GrossMargin, CreatedAt, IsDeleted, TenantId) VALUES ("
        + sql_guid(ITEM_OTHER) + ", " + sql_guid(ORDER_OTHER) + ", " + sql_guid(PRODUCT_B)
        + ", 1, 3.00, 0.00, 3.00, 1.00, 2.00, '2024-06-15T09:00:00', CAST(0 AS bit), " + sql_guid(TENANT_B) + ");"
    )
    return "\n".join(lines) + "\n"


def reduced(record):
    return {
        "status": record.get("status"),
        "mediaType": record.get("mediaType"),
        "bodyBytes": record.get("bodyBytes"),
        "bearerChallenge": record.get("bearerChallenge"),
        "error": record.get("error"),
        "idCount": record.get("idCount"),
        "fixtureIds": record.get("fixtureIds"),
        "fields": record.get("fields"),
        "values": record.get("values"),
    }


def cmd_self_check():
    os.environ["P2_JWT_SECRET"] = "synthetic-p2-self-check-secret-0123456789"
    os.environ["P2_JWT_ISSUER"] = "erp-p2-synthetic"
    os.environ["P2_JWT_AUDIENCE"] = "erp-p2-synthetic"
    os.environ["P2_ALLOWED_IDENTITIES"] = APPROVED_NAME + "@" + TENANT_A
    errors = []
    token = issue(require_secret(), "approved-a")
    header = b64json(token.split(".")[0])
    payload = b64json(token.split(".")[1])
    if header.get("alg") != "HS256":
        errors.append("alg")
    if payload.get(NAME_CLAIM) != APPROVED_NAME or payload.get("TenantId") != TENANT_A:
        errors.append("approved-claims")
    if "unique_name" in payload:
        errors.append("unique-name")
    if identity_pair("tenant-b") in allowlist():
        errors.append("tenant-b-approved")
    if identity_pair("approved-a") not in allowlist():
        errors.append("tenant-a-missing")
    if identity_pair("missing-name") is not None or identity_pair("missing-tenant") is not None:
        errors.append("incomplete-subject")
    sql = build_sql()
    for marker in (
        "P2-SO-PARTIAL", "P2-SO-EMPTY", "P2-SO-DELETED", "P2-SO-OTHER",
        "9999999999999999.99", "-9999999999999999.99", "0001-01-01T00:00:00",
        "9999-12-31T23:59:59", TENANT_A, TENANT_B, "CAST(1 AS bit)",
    ):
        if marker not in sql:
            errors.append("sql:" + marker)
    if sql.lower().count("cast(1 as bit)") != 1:
        errors.append("deleted-flag")
    lowered = sql.lower()
    if "password" in lowered or "xp_" in lowered or "localhost" in lowered or "http://" in lowered:
        errors.append("sql-unsafe")
    names = [case["name"] for case in cases()]
    required = [
        "list-approved", "list-window", "list-illegal-date", "list-anonymous", "list-unapproved",
        "fulfillment-partial", "fulfillment-empty", "fulfillment-deleted", "fulfillment-cross",
        "fulfillment-anonymous", "fulfillment-unapproved",
    ]
    for name in required:
        if name not in names:
            errors.append("case:" + name)
    if [item[0] for item in deny_calls()] != [
        "anonymous-list", "anonymous-fulfillment", "bad-sig-list", "hs384-list",
        "unapproved-list", "unapproved-fulfillment", "missing-name-list", "missing-tenant-list",
    ]:
        errors.append("deny-calls")
    if any(case["kind"] != "java-500" for case in cases() if case["name"] in ("fulfillment-deleted", "fulfillment-unknown", "fulfillment-cross")):
        errors.append("status-500")
    by_name = {case["name"]: case for case in cases()}
    if by_name["list-inverted"]["kind"] != "both-empty":
        errors.append("inverted")
    if by_name["fulfillment-deleted"]["detail"] != "订单不存在: " + ORDER_DELETED:
        errors.append("deleted-detail")
    if by_name["fulfillment-cross"].get("approvedDotnet200") is not True:
        errors.append("cross-approved")
    if by_name["fulfillment-cross"]["detail"] != "订单不存在: " + ORDER_OTHER:
        errors.append("cross-detail")
    if FROZEN_STEP_NAMES["Completed"] != ["订单创建", "订单确认", "生产中"]:
        errors.append("completed-steps")
    if "已发货" in FROZEN_STEP_NAMES["Completed"] or "已发货" in FROZEN_STEP_NAMES["Cancelled"] or "已发货" not in FROZEN_STEP_NAMES["Shipped"]:
        errors.append("ship-steps")
    if FROZEN_STEP_NAMES["Cancelled"] != ["订单创建"] or FROZEN_STEP_NAMES["Rejected"] != ["订单创建"]:
        errors.append("terminal-steps")
    if FROZEN_STEP_NAMES["Delivered"] != ["订单创建", "订单确认", "生产中", "已发货"]:
        errors.append("delivered-steps")
    if not money_ok("9999999999999999.99", EMPTY_MONEY["totalAmount"]) or money_ok("1.001", "1.00"):
        errors.append("money")
    if errors:
        emit({"selfCheck": "FAIL", "errors": errors})
        return 1
    emit({
        "selfCheck": "PASS",
        "cases": len(names),
        "denyCalls": len(deny_calls()),
        "namedOrders": 3,
        "crossTenantRow": 1,
        "approved": APPROVED_NAME + "@" + TENANT_A,
        "unapproved": OTHER_NAME + "@" + TENANT_B,
        "frozenSteps": FROZEN_STEP_NAMES,
        "g2": "UNVERIFIED",
    })
    return 0


def cmd_plan():
    names = [case["name"] for case in cases()]
    emit({"plan": "PASS", "cases": len(names), "names": names, "g2": "UNVERIFIED"})
    return 0


def cmd_emit_sql():
    print(build_sql(), end="")
    return 0


def join_url(base, path):
    return base.rstrip("/") + path


def cmd_once(url, identity):
    emit(capture(url, identity, 90 if "/fulfillment" not in url and "?" not in url else 30))
    return 0


def cmd_deny(base):
    failed = []
    for name, path, identity, status in deny_calls():
        record = capture(join_url(base, path), identity, 30)
        if status == 401:
            reasons = auth_reasons(record)
        elif status == 403:
            reasons = problem_reasons(record, 403)
        else:
            reasons = ["deny-status"]
        if reasons:
            failed.append({"name": name, "reasons": reasons, "status": record.get("status"), "error": record.get("error")})
    emit({"deny": "PASS" if not failed else "FAIL", "count": len(deny_calls()), "failed": len(failed), "items": failed})
    return 1 if failed else 0


def cmd_cross(base):
    record = capture(join_url(base, "/api/SalesOrder/" + ORDER_OTHER + "/fulfillment"), "approved-a", 30)
    reasons = server_error_reasons(record, ["P2-SO-OTHER", "P2 Customer B", TENANT_B], "订单不存在: " + ORDER_OTHER)
    emit({
        "cross": "PASS" if not reasons else "FAIL",
        "status": record.get("status"),
        "fields": record.get("fields"),
        "title": (record.get("values") or {}).get("title"),
        "detail": (record.get("values") or {}).get("detail"),
        "reasons": reasons,
        "error": record.get("error"),
    })
    return 1 if reasons else 0


def cmd_allow(base):
    list_record = capture(join_url(base, "/api/SalesOrder"), "approved-a", 90)
    fulfill_record = capture(join_url(base, "/api/SalesOrder/" + ORDER_PARTIAL + "/fulfillment"), "approved-a", 30)
    ok = list_record.get("status") == 200 and fulfill_record.get("status") == 200
    emit({
        "allow": "PASS" if ok else "FAIL",
        "listStatus": list_record.get("status"),
        "fulfillmentStatus": fulfill_record.get("status"),
        "listError": list_record.get("error"),
        "fulfillmentError": fulfill_record.get("error"),
    })
    return 0 if ok else 1


def cmd_batch(dotnet_base, java_base, jsonl_path):
    failed = 0
    lead = []
    with open(jsonl_path, "w", encoding="utf-8") as handle:
        for case in cases():
            timeout = 90 if case["path"] == "/api/SalesOrder" else 30
            dotnet = capture(join_url(dotnet_base, case["path"]), case["identity"], timeout)
            java = capture(join_url(java_base, case["path"]), case["identity"], timeout)
            ok, reasons, case_lead = evaluate(case, dotnet, java)
            if not ok:
                failed += 1
            lead.extend(case["name"] + ":" + item for item in case_lead)
            handle.write(json.dumps({
                "name": case["name"],
                "ok": ok,
                "reasons": reasons,
                "lead": case_lead,
                "dotnet": reduced(dotnet),
                "java": reduced(java),
            }, ensure_ascii=False, default=str) + "\n")
    emit({"batch": "PASS" if failed == 0 else "FAIL", "count": len(cases()), "failed": failed, "lead": lead, "g2": "UNVERIFIED"})
    return 1 if failed else 0


def main():
    command = sys_argv(1)
    if command == "self-check":
        raise SystemExit(cmd_self_check())
    if command == "plan":
        raise SystemExit(cmd_plan())
    if command == "emit-sql":
        raise SystemExit(cmd_emit_sql())
    if command == "once":
        raise SystemExit(cmd_once(sys_argv(2), sys_argv(3)))
    if command == "deny":
        raise SystemExit(cmd_deny(sys_argv(2)))
    if command == "cross":
        raise SystemExit(cmd_cross(sys_argv(2)))
    if command == "allow":
        raise SystemExit(cmd_allow(sys_argv(2)))
    if command == "batch":
        raise SystemExit(cmd_batch(sys_argv(2), sys_argv(3), sys_argv(4)))
    raise SystemExit("usage: self-check | plan | emit-sql | once | deny | cross | allow | batch")


def sys_argv(index):
    import sys
    if len(sys.argv) <= index:
        raise SystemExit("missing argument")
    return sys.argv[index]


if __name__ == "__main__":
    main()
