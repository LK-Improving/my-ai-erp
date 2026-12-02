"""Isolated master-data read probe. Synthetic tokens only. No production hosts."""

import hashlib
import hmac
import json
import os
import time
import urllib.error
import urllib.request

NAME_CLAIM = "http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name"


def b64url(raw):
    import base64
    return base64.urlsafe_b64encode(raw).rstrip(b"=")


def sign(secret, header, payload):
    data = b64url(json.dumps(header, separators=(",", ":")).encode()) + b"." + b64url(
        json.dumps(payload, separators=(",", ":")).encode()
    )
    signature = hmac.new(secret.encode("utf-8"), data, hashlib.sha256).digest()
    return (data + b"." + b64url(signature)).decode()


def issue(identity):
    if identity == "anonymous":
        return None
    now = int(time.time())
    payload = {
        "iss": os.environ["MD_JWT_ISSUER"],
        "aud": os.environ["MD_JWT_AUDIENCE"],
        "exp": now + 3600,
        NAME_CLAIM: "pilot.reader",
        "TenantId": "demo-tenant",
        "sub": "not-used",
    }
    secret = os.environ["MD_JWT_SECRET"]
    if identity == "stranger":
        payload[NAME_CLAIM] = "stranger"
    elif identity != "approved":
        raise SystemExit("unknown identity " + identity)
    return sign(secret, {"alg": "HS256", "typ": "JWT"}, payload)


def header_value(headers, name):
    for key, value in headers.items():
        if key.lower() == name.lower():
            return value
    return None


def fetch(url, identity, method="GET"):
    token = None if identity == "none" else issue(identity)
    data = b"" if method in ("POST", "PUT", "PATCH", "DELETE") else None
    request = urllib.request.Request(url, data=data, method=method)
    if token:
        request.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            body = response.read()
            status = response.status
            headers = dict(response.headers)
    except urllib.error.HTTPError as error:
        body = error.read()
        status = error.code
        headers = dict(error.headers)
    except Exception as error:
        return {"status": 0, "error": type(error).__name__, "sha256": "", "upstream": None}
    text = body.decode("utf-8", "replace")
    parsed = None
    if text:
        try:
            parsed = json.loads(text, parse_float=str, parse_int=str)
        except json.JSONDecodeError:
            parsed = None
    return {
        "status": status,
        "bytes": len(body),
        "sha256": hashlib.sha256(body).hexdigest(),
        "upstream": header_value(headers, "X-Erp-Upstream"),
        "www": header_value(headers, "WWW-Authenticate"),
        "json": parsed,
        "text": text[:500],
    }


def items_of(payload):
    if isinstance(payload, list):
        return payload
    if isinstance(payload, dict) and isinstance(payload.get("items"), list):
        return payload["items"]
    return None


def project(row, fields):
    return {field: row.get(field) for field in fields}


def same_number(left, right):
    if left is None or right is None:
        return left is right
    return str(left) == str(right) or format(float(left), ".2f") == format(float(right), ".2f")


def compare_lists(dotnet_rows, java_rows, fields, numeric):
    def key(row):
        return str(row.get("id"))

    left = {key(row): row for row in dotnet_rows}
    right = {key(row): row for row in java_rows}
    missing = sorted(set(left) - set(right))
    extra = sorted(set(right) - set(left))
    differed = []
    for item_id in sorted(set(left) & set(right)):
        for field in fields:
            a = left[item_id].get(field)
            b = right[item_id].get(field)
            if field in numeric:
                if not same_number(a, b):
                    differed.append(item_id + "." + field)
            elif a != b:
                differed.append(item_id + "." + field)
    return {"missing": missing, "extra": extra, "differed": differed}


def post_text(url, text):
    request = urllib.request.Request(url, data=text.encode("utf-8"), method="POST")
    request.add_header("Content-Type", "text/plain")
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            body = response.read()
            status = response.status
    except urllib.error.HTTPError as error:
        body = error.read()
        status = error.code
    except Exception as error:
        print(json.dumps({"ok": False, "error": type(error).__name__}, ensure_ascii=False))
        raise SystemExit(1)
    print(json.dumps({"ok": status == 200, "status": status, "body": body.decode("utf-8", "replace")[:200]}, ensure_ascii=False))
    if status != 200:
        raise SystemExit(1)


def routed():
    method = sys_argv(2).upper()
    gateway = fetch(sys_argv(3), sys_argv(6, "approved"), method)
    direct = fetch(sys_argv(4), sys_argv(6, "approved"), method)
    expect = sys_argv(5)
    expect_status = sys_argv(7, "")
    compare_body = sys_argv(8, "bytes") != "status"
    same_body = gateway.get("sha256") == direct.get("sha256")
    ok = (
        gateway.get("upstream") == expect
        and gateway.get("status") == direct.get("status")
        and gateway.get("status") != 0
        and (not compare_body or gateway.get("status") != 200 or same_body)
    )
    if expect_status not in ("", "-") and str(gateway.get("status")) != expect_status:
        ok = False
    print(json.dumps({
        "ok": ok,
        "upstream": gateway.get("upstream"),
        "status": gateway.get("status"),
        "direct": direct.get("status"),
        "bytes": gateway.get("bytes"),
        "sameBody": same_body,
        "text": "" if gateway.get("status") == 200 else (gateway.get("text") or "")[:180],
    }))
    if not ok:
        raise SystemExit(1)


def main():
    command = sys_argv(1)
    if command == "once":
        print(json.dumps(fetch(sys_argv(2), sys_argv(3)), ensure_ascii=False))
        return
    if command == "mode":
        post_text(sys_argv(2), sys_argv(3))
        return
    if command == "routed":
        routed()
        return
    if command != "compare":
        raise SystemExit("unknown command")
    dotnet_url = sys_argv(2)
    java_url = sys_argv(3)
    kind = sys_argv(4)
    fields = sys_argv(5).split(",")
    raw_numeric = sys_argv(6, "")
    numeric = set() if raw_numeric in ("", "-") else set(filter(None, raw_numeric.split(",")))
    dotnet = fetch(dotnet_url, "approved")
    java = fetch(java_url, "approved")
    result = {"dotnet": dotnet["status"], "java": java["status"], "kind": kind}
    if dotnet["status"] != 200 or java["status"] != 200:
        result["ok"] = False
        result["dotnetText"] = dotnet.get("text")
        result["javaText"] = java.get("text")
        print(json.dumps(result, ensure_ascii=False))
        raise SystemExit(1)
    left = items_of(dotnet["json"])
    right = items_of(java["json"])
    if left is None or right is None:
        result["ok"] = False
        result["shape"] = "not-a-list"
        print(json.dumps(result, ensure_ascii=False))
        raise SystemExit(1)
    diff = compare_lists(left, right, fields, numeric)
    result.update(diff)
    result["dotnetCount"] = len(left)
    result["javaCount"] = len(right)
    if kind == "page":
        result["total"] = [dotnet["json"].get("total"), java["json"].get("total")]
        result["totalMatch"] = str(dotnet["json"].get("total")) == str(java["json"].get("total"))
        dotnet_keys = set(dotnet["json"])
        java_keys = set(java["json"])
        result["dotnetOnlyKeys"] = sorted(dotnet_keys - java_keys)
        result["javaOnlyKeys"] = sorted(java_keys - dotnet_keys)
        sample = left[0] if left else {}
        java_sample = right[0] if right else {}
        result["dotnetOnlyItemKeys"] = sorted(set(sample) - set(java_sample))
    result["ok"] = not diff["missing"] and not diff["extra"] and not diff["differed"]
    if kind == "page":
        result["ok"] = result["ok"] and result["totalMatch"]
    print(json.dumps(result, ensure_ascii=False))
    if not result["ok"]:
        raise SystemExit(1)


def sys_argv(index, default=""):
    import sys
    if index >= len(sys.argv):
        return default
    return sys.argv[index]


if __name__ == "__main__":
    main()
