#!/usr/bin/env python3
"""Local stand-in for the API gateway's assessment translation (dev only, no signature check).

Forwards to the backend. It remembers the session_token -> attempt_id pairs returned by the
exchange/refresh responses and, for private assessment routes, injects X-Principal-Type=assessment, X-Attempt-Id and X-Assessment-Scopes.
"""
import base64, json, sys, urllib.request, urllib.error
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

BACKEND = sys.argv[2] if len(sys.argv) > 2 else "http://127.0.0.1:8094"
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8095
PRIVATE = "/api/practical-challenge/assessment/"
SCOPES = "assessment.ingest,assessment.git,assessment.ai,assessment.submit"
HOP = {"host", "connection", "content-length", "transfer-encoding"}

TOKENS = {}    # session_token -> attempt_id
SESSIONS = {}  # session_id -> attempt_id

def learn(path, data):
    try:
        j = json.loads(data)
    except Exception:
        return
    if path.endswith("/public/assessment/sessions") and j.get("attempt_id"):
        print("exchange repo.url:", (j.get("repo") or {}).get("url"), file=sys.stderr, flush=True)
        SESSIONS[j["session_id"]] = j["attempt_id"]
        TOKENS[j["session_token"]] = j["attempt_id"]
    elif "/token/refresh" in path and j.get("session_token"):
        sid = path.split("/public/assessment/sessions/")[1].split("/")[0]
        if sid in SESSIONS:
            TOKENS[j["session_token"]] = SESSIONS[sid]

def claims(auth):
    try:
        part = auth.split(" ", 1)[1].split(".")[1]
        return json.loads(base64.urlsafe_b64decode(part + "=" * (-len(part) % 4)))
    except Exception:
        return {}

class H(BaseHTTPRequestHandler):
    def handle_any(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", 0) or 0))
        headers = {k: v for k, v in self.headers.items() if k.lower() not in HOP}
        for k in [k for k in headers if k.lower().startswith(("x-principal", "x-attempt", "x-assessment-scopes", "x-user", "x-service"))]:
            del headers[k]  # a caller cannot smuggle identity headers
        auth = next((v for k, v in headers.items() if k.lower() == "authorization"), None)
        if self.path.startswith(PRIVATE) and auth:
            token = auth.split(" ", 1)[-1]
            attempt = TOKENS.get(token)
            if attempt:
                headers.update({"X-Principal-Type": "assessment", "X-Attempt-Id": str(attempt),
                                "X-Assessment-Scopes": SCOPES})
        req = urllib.request.Request(BACKEND + self.path, data=body or None, headers=headers, method=self.command)
        try:
            r = urllib.request.urlopen(req, timeout=30)
        except urllib.error.HTTPError as e:
            r = e
        data = r.read()
        if self.command == "POST" and "/public/assessment/sessions" in self.path:
            learn(self.path, data)
        self.send_response(r.status if hasattr(r, "status") else r.code)
        for k, v in r.headers.items():
            if k.lower() not in HOP:
                self.send_header(k, v)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)
    do_GET = do_POST = do_PUT = do_DELETE = do_PATCH = handle_any
    def log_message(self, *a): pass

ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
