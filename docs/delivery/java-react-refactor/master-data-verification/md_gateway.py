"""Isolated path router for the master-data read pilot.

Forwards bytes to the .NET or Java service on the internal network.
Does not invent business responses. No host port is published by this file.
"""

import json
import os
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import urllib.error
import urllib.parse
import urllib.request

JAVA_ORIGIN = os.environ.get("MD_JAVA_ORIGIN", "http://p1-java:8080")
DOTNET_ORIGIN = os.environ.get("MD_DOTNET_ORIGIN", "http://p0-api")
STATE = {"mode": os.environ.get("MD_GATEWAY_MODE", "legacy")}
LOCK = threading.Lock()
LIST_GETS = {
    "/api/Customer",
    "/api/Product",
    "/api/Supplier",
    "/api/Department",
}
SALES_GETS = {
    "/api/SalesDashboard/latest",
    "/api/SalesOrder",
}
DIST = os.environ.get("MD_DIST", "")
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


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


OPENER = urllib.request.build_opener(NoRedirect)


def java_get(method, path):
    if method != "GET":
        return False
    mode = STATE["mode"]
    if mode == "lists" and path in LIST_GETS:
        return True
    if mode != "pilot":
        return False
    if path in LIST_GETS or path in SALES_GETS:
        return True
    return path.startswith("/api/SalesOrder/")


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
        if path == "/__md/health" and self.command == "GET":
            self.send_json(200, {"ok": True, "mode": STATE["mode"]})
            return
        if path == "/__md/mode" and self.command == "POST":
            self.set_mode()
            return
        if path.startswith("/api/") or path == "/api":
            self.proxy(path, parsed.query, head)
            return
        if DIST:
            self.static(path, head)
            return
        self.proxy(path, parsed.query, head)

    def set_mode(self):
        length = int(self.headers.get("Content-Length", "0") or "0")
        raw = self.rfile.read(length).decode("utf-8", "replace").strip() if length else ""
        if raw not in ("legacy", "pilot", "lists"):
            self.send_json(400, {"ok": False})
            return
        with LOCK:
            STATE["mode"] = raw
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

    def proxy(self, path, query, head):
        upstream = "java" if java_get(self.command, path) else "dotnet"
        origin = JAVA_ORIGIN if upstream == "java" else DOTNET_ORIGIN
        url = origin + path + (("?" + query) if query else "")
        length = int(self.headers.get("Content-Length", "0") or "0")
        data = self.rfile.read(length) if length and not head else None
        headers = {}
        for key, value in self.headers.items():
            lower = key.lower()
            if lower in HOP or lower in ("cookie", "accept-encoding"):
                continue
            if lower == "authorization":
                headers["Authorization"] = value
                continue
            headers[key] = value
        request = urllib.request.Request(url, data=data, headers=headers, method=self.command)
        status = 502
        resp_headers = []
        body = b""
        try:
            with OPENER.open(request, timeout=60) as response:
                status = response.status
                body = b"" if head else response.read()
                resp_headers = list(response.headers.items())
        except urllib.error.HTTPError as error:
            status = error.code
            body = b"" if head else error.read()
            resp_headers = list(error.headers.items())
        except Exception:
            body = b'{"gateway":"upstream-failed"}'
            self._send(502, body, [], upstream, head)
            return
        self._send(status, body, resp_headers, upstream, head)

    def _send(self, status, body, resp_headers, upstream, head):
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

    def static(self, path, head):
        rel = urllib.parse.unquote(path).lstrip("/") or "index.html"
        root = os.path.normpath(DIST)
        candidate = os.path.normpath(os.path.join(root, rel))
        if candidate != root and not candidate.startswith(root + os.sep):
            self.send_error(404, "bad path")
            return
        fallback = False
        if not os.path.isfile(candidate):
            if os.path.splitext(rel)[1]:
                self.send_error(404, "missing asset")
                return
            candidate = os.path.join(root, "index.html")
            fallback = True
            if not os.path.isfile(candidate):
                self.send_error(404, "missing index")
                return
        with open(candidate, "rb") as handle:
            body = handle.read()
        self.send_response(200)
        self.send_header("Content-Type", mime_of("/index.html" if fallback else candidate))
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        self.end_headers()
        if not head:
            self.wfile.write(body)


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


def main():
    import sys

    command = sys.argv[1] if len(sys.argv) > 1 else "serve"
    if command != "serve":
        raise SystemExit("usage: serve")
    port = int(os.environ.get("MD_GATEWAY_PORT", "8088"))
    server = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    print(json.dumps({"listen": port, "mode": STATE["mode"]}, separators=(",", ":")), flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
