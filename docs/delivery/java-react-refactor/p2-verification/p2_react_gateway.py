"""Same-origin static host and path router for the P2 React/Java pilot.

Forwards /api bytes to the isolated .NET or Java service. Does not invent
responses. Harness control is only /__p2/health and /__p2/mode.
"""

import hashlib
import hmac
import json
import os
import threading
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

NAME_CLAIM = "http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name"
ROLE_CLAIM = "http://schemas.microsoft.com/ws/2008/06/identity/claims/role"
TENANT_A = "11111111-1111-4111-8111-111111111111"
APPROVED_NAME = "pilot.reader"

DIST = os.environ.get("P2_DIST", "/dist")
LOG_PATH = os.environ.get("P2_GATEWAY_LOG", "/work/gateway.jsonl")
JAVA_ORIGIN = os.environ.get("P2_JAVA_ORIGIN", "http://p2-java:8080")
DOTNET_ORIGIN = os.environ.get("P2_DOTNET_ORIGIN", "http://p0-api")
STATE = {"mode": os.environ.get("P2_GATEWAY_MODE", "legacy")}
LOCK = threading.Lock()
HOP = {
    "connection",
    "keep-alive",
    "proxy-authenticate",
    "proxy-authorization",
    "te",
    "trailers",
    "transfer-encoding",
    "upgrade",
    "content-length",
    "host",
}


def b64url(raw):
    import base64

    return base64.urlsafe_b64encode(raw).rstrip(b"=")


def b64json(segment):
    import base64

    pad = "=" * ((4 - len(segment) % 4) % 4)
    return json.loads(base64.urlsafe_b64decode(segment + pad))


def sign(secret, header, payload):
    data = b64url(json.dumps(header, separators=(",", ":")).encode()) + b"." + b64url(
        json.dumps(payload, separators=(",", ":")).encode()
    )
    signature = hmac.new(secret.encode("utf-8"), data, hashlib.sha256).digest()
    return (data + b"." + b64url(signature)).decode()


def issue(secret, name):
    import time

    now = int(time.time())
    payload = {
        "iss": os.environ.get("P2_JWT_ISSUER", "erp-p2-synthetic"),
        "aud": os.environ.get("P2_JWT_AUDIENCE", "erp-p2-synthetic"),
        "exp": now + 3600,
        NAME_CLAIM: name,
        "TenantId": TENANT_A,
        ROLE_CLAIM: "Admin",
        "permission": "*",
        "sub": "not-used",
    }
    return sign(secret, {"alg": "HS256", "typ": "JWT"}, payload)


def append_log(record):
    os.makedirs(os.path.dirname(LOG_PATH), exist_ok=True)
    line = json.dumps(record, ensure_ascii=False, separators=(",", ":"))
    with LOCK:
        with open(LOG_PATH, "a", encoding="utf-8") as handle:
            handle.write(line + "\n")


def choose_upstream(path):
    mode = STATE["mode"]
    if mode == "pilot" and (
        path.startswith("/api/SalesDashboard/")
        or path == "/api/SalesOrder"
        or path.startswith("/api/SalesOrder/")
    ):
        return "java"
    return "dotnet"


def safe_file(url_path):
    rel = urllib.parse.unquote(url_path).lstrip("/")
    if not rel:
        rel = "index.html"
    candidate = os.path.normpath(os.path.join(DIST, rel))
    root = os.path.normpath(DIST)
    if candidate != root and not candidate.startswith(root + os.sep):
        return None
    if os.path.isfile(candidate):
        return candidate
    return None


def mime_of(path):
    ext = os.path.splitext(path)[1].lower()
    return {
        ".html": "text/html; charset=utf-8",
        ".js": "text/javascript; charset=utf-8",
        ".css": "text/css; charset=utf-8",
        ".json": "application/json",
        ".svg": "image/svg+xml",
        ".png": "image/png",
        ".jpg": "image/jpeg",
        ".woff": "font/woff",
        ".woff2": "font/woff2",
        ".map": "application/json",
        ".ico": "image/x-icon",
        ".txt": "text/plain; charset=utf-8",
    }.get(ext, "application/octet-stream")


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        return

    def do_GET(self):
        self.route()

    def do_HEAD(self):
        self.route(head=True)

    def do_POST(self):
        self.route()

    def do_PUT(self):
        self.route()

    def do_PATCH(self):
        self.route()

    def do_DELETE(self):
        self.route()

    def do_OPTIONS(self):
        self.route()

    def route(self, head=False):
        parsed = urllib.parse.urlsplit(self.path)
        path = parsed.path or "/"
        if path == "/__p2/health":
            self.send_json(200, {"ok": True, "mode": STATE["mode"]})
            return
        if path == "/__p2/mode":
            self.set_mode()
            return
        if path.startswith("/api/") or path == "/api":
            self.proxy(path, parsed.query, head)
            return
        self.static(path, head)

    def set_mode(self):
        length = int(self.headers.get("Content-Length", "0") or "0")
        raw = self.rfile.read(length).decode("utf-8", "replace").strip() if length else ""
        if raw not in ("legacy", "pilot"):
            self.send_json(400, {"ok": False})
            return
        STATE["mode"] = raw
        append_log({"kind": "mode", "mode": raw})
        self.send_json(200, {"ok": True, "mode": raw})

    def send_json(self, status, payload):
        body = json.dumps(payload, separators=(",", ":")).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)

    def static(self, path, head):
        target = safe_file(path)
        fallback = False
        if target is None:
            _, ext = os.path.splitext(path)
            if ext:
                self.send_error(404, "missing asset")
                return
            target = safe_file("/index.html")
            fallback = True
            if target is None:
                self.send_error(404, "missing index")
                return
        with open(target, "rb") as handle:
            body = handle.read()
        self.send_response(200)
        self.send_header("Content-Type", mime_of(target if not fallback else "/index.html"))
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        self.end_headers()
        if not head:
            self.wfile.write(body)

    def proxy(self, path, query, head):
        upstream = choose_upstream(path)
        origin = JAVA_ORIGIN if upstream == "java" else DOTNET_ORIGIN
        url = origin + path + (("?" + query) if query else "")
        length = int(self.headers.get("Content-Length", "0") or "0")
        data = self.rfile.read(length) if length and not head else None
        headers = {}
        for key, value in self.headers.items():
            if key.lower() in HOP or key.lower() in ("authorization", "cookie", "accept-encoding"):
                if key.lower() == "authorization":
                    headers["Authorization"] = value
                continue
            headers[key] = value
        request = urllib.request.Request(url, data=data, headers=headers, method=self.command)
        status = 502
        resp_headers = []
        body = b""
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                status = response.status
                body = b"" if head else response.read()
                resp_headers = list(response.headers.items())
        except urllib.error.HTTPError as error:
            status = error.code
            body = b"" if head else error.read()
            resp_headers = list(error.headers.items())
        except Exception as error:
            body = json.dumps({"gateway": "upstream-failed", "upstream": upstream}).encode()
            append_log({
                "kind": "api",
                "method": self.command,
                "path": path,
                "query": query,
                "status": 502,
                "upstream": upstream,
                "bytes": len(body),
                "error": type(error).__name__,
            })
            self.send_response(502)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("X-Erp-Upstream", upstream)
            self.send_header("Cache-Control", "no-store")
            self.send_header("Connection", "close")
            self.end_headers()
            if not head:
                self.wfile.write(body)
            return
        append_log({
            "kind": "api",
            "method": self.command,
            "path": path,
            "query": query,
            "status": status,
            "upstream": upstream,
            "bytes": len(body),
        })
        self.send_response(status)
        sent = set()
        for key, value in resp_headers:
            lower = key.lower()
            if lower in HOP or lower in ("server", "date", "x-erp-upstream"):
                continue
            self.send_header(key, value)
            sent.add(lower)
        if "content-type" not in sent:
            self.send_header("Content-Type", "application/octet-stream")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("X-Erp-Upstream", upstream)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        self.end_headers()
        if not head:
            self.wfile.write(body)


def cmd_mint():
    secret = os.environ.get("P2_JWT_SECRET", "")
    if len(secret.encode("utf-8")) < 32:
        raise SystemExit("P2_JWT_SECRET must be at least 32 UTF-8 bytes")
    approved = issue(secret, APPROVED_NAME)
    stranger = issue(secret, "stranger")
    approved_payload = b64json(approved.split(".")[1])
    stranger_payload = b64json(stranger.split(".")[1])
    if approved_payload.get(NAME_CLAIM) != APPROVED_NAME or approved_payload.get("TenantId") != TENANT_A:
        raise SystemExit("approved claims mismatch")
    if stranger_payload.get(NAME_CLAIM) != "stranger" or stranger_payload.get("TenantId") != TENANT_A:
        raise SystemExit("stranger claims mismatch")
    out = os.environ.get("P2_TOKEN_FILE", "/work/tokens.json")
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with open(out, "w", encoding="utf-8") as handle:
        json.dump({"approved": approved, "stranger": stranger}, handle, separators=(",", ":"))
    print(json.dumps({
        "mint": "PASS",
        "approvedName": APPROVED_NAME,
        "strangerName": "stranger",
        "tenant": TENANT_A,
        "bytes": os.path.getsize(out),
    }, separators=(",", ":")))


def cmd_serve():
    port = int(os.environ.get("P2_GATEWAY_PORT", "8080"))
    server = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    print(json.dumps({"listen": port, "mode": STATE["mode"]}, separators=(",", ":")), flush=True)
    server.serve_forever()


def main():
    import sys

    command = sys.argv[1] if len(sys.argv) > 1 else "serve"
    if command == "mint":
        cmd_mint()
        return
    if command == "serve":
        cmd_serve()
        return
    raise SystemExit("usage: mint | serve")


if __name__ == "__main__":
    main()
