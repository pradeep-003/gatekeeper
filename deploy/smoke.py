#!/usr/bin/env python3
"""Exercise an isolated local validation stack; never prints tokens or passwords."""
import json
import secrets
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ENV_FILE = ROOT / ".env.validation"
BASE = "http://127.0.0.1:18088"
UPSTREAM = "http://172.30.212.10:8090"
COMPOSE = ["docker", "compose", "-p", "gateflow-validation", "--env-file", str(ENV_FILE),
           "-f", str(ROOT / "compose.production.yaml"), "-f", str(ROOT / "deploy/compose.validation.yaml"),
           "--profile", "validation"]

def request(method, path, body=None, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=15) as response:
            raw = response.read()
            return response.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as error:
        return error.code, None

def expect(condition, label):
    if not condition:
        raise RuntimeError("Failed: " + label)
    print("PASS: " + label, flush=True)

def wait_for(fn, label, seconds=90):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        try:
            value = fn()
            if value:
                print("PASS: " + label, flush=True)
                return value
        except (OSError, TimeoutError, ValueError):
            pass
        time.sleep(2)
    raise RuntimeError("Timed out: " + label)

def main():
    settings = dict(line.split("=", 1) for line in ENV_FILE.read_text().splitlines() if line and not line.startswith("#"))
    admin_password = settings["GATEKEEPER_PLATFORM_PASSWORD"]
    tenant_password = settings["GATEKEEPER_VALIDATION_TENANT_PASSWORD"]
    suffix = uuid.uuid4().hex[:10]
    slug = "validation-" + suffix
    username = "validation-" + suffix
    status, auth = request("POST", "/management/api/auth/login", {"username": "platform-admin", "password": admin_password})
    expect(status == 200 and auth["role"] == "PLATFORM_ADMIN", "platform JWT login")
    platform = auth["token"]
    status, org = request("POST", "/management/api/platform/organizations", {"name": "Validation " + suffix, "slug": slug}, platform)
    expect(status in (200, 201), "organization creation")
    oid = org["id"]
    status, _ = request("PATCH", f"/management/api/platform/organizations/{oid}/status", {"status": "ACTIVE"}, platform)
    expect(status == 200, "organization activation")
    status, _ = request("POST", f"/management/api/platform/organizations/{oid}/tenant-admin", {"username": username, "password": tenant_password, "enabled": True}, platform)
    expect(status in (200, 201), "tenant administrator creation")
    status, auth = request("POST", "/management/api/auth/login", {"username": username, "password": tenant_password})
    expect(status == 200 and auth["role"] == "TENANT_ADMIN", "tenant JWT login")
    tenant = auth["token"]
    expect(request("GET", "/management/api/platform/organizations", token=tenant)[0] == 403, "role-based isolation")
    other_slug = "other-" + suffix
    status, other = request("POST", "/management/api/platform/organizations", {"name": "Other " + suffix, "slug": other_slug}, platform)
    expect(status in (200, 201), "second organization creation")
    other_id = other["id"]
    expect(request("PATCH", f"/management/api/platform/organizations/{other_id}/status", {"status": "ACTIVE"}, platform)[0] == 200, "second organization activation")
    other_password = secrets.token_urlsafe(32)
    expect(request("POST", f"/management/api/platform/organizations/{other_id}/tenant-admin", {"username": other_slug, "password": other_password, "enabled": True}, platform)[0] in (200, 201), "second tenant creation")
    status, other_auth = request("POST", "/management/api/auth/login", {"username": other_slug, "password": other_password})
    expect(status == 200, "second tenant login")
    route = {"routeId": "demo", "name": "Demo upstream", "pathPattern": f"/{slug}/demo/**",
             "targetBaseUrl": UPSTREAM, "targetPathPrefix": "/", "responseTimeoutMs": 3000,
             "requestsPerMinute": 2, "idempotencyEnabled": False, "active": True,
             "allowedMethods": ["GET", "POST"], "headerRules": []}
    status, created = request("POST", "/management/api/tenant/routes", route, tenant)
    expect(status in (200, 201), "route creation")
    rid = created["id"]
    gateway_path = f"/gateway/{slug}/demo/items"
    wait_for(lambda: request("GET", gateway_path, token=tenant)[0] == 200, "gateway forwarding and Kafka route synchronization")
    expect(request("GET", gateway_path, token=other_auth["token"])[0] == 404, "cross-tenant gateway isolation")
    expect(request("GET", gateway_path, token=tenant)[0] == 200, "second request under Redis limit")
    expect(request("GET", gateway_path, token=tenant)[0] == 429, "Redis rate limit")
    def metrics_ready():
        code, value = request("GET", "/analytics/api/analytics/overview", token=tenant)
        return value if code == 200 and value["totalRequests"] >= 3 and value["rateLimitedRequests"] >= 1 else None
    before = wait_for(metrics_ready, "Kafka analytics events persisted to MySQL")
    route["requestsPerMinute"] = 100
    status, _ = request("PUT", f"/management/api/tenant/routes/{rid}", route, tenant)
    expect(status == 200, "route update")
    status, _ = request("PATCH", f"/management/api/tenant/routes/{rid}/status", {"active": False}, tenant)
    expect(status == 200, "route disabled")
    status, _ = request("PATCH", f"/management/api/tenant/routes/{rid}/status", {"active": True}, tenant)
    expect(status == 200, "route re-enabled")
    marker = "private-payload-" + uuid.uuid4().hex
    wait_for(lambda: request("POST", gateway_path, {"marker": marker}, tenant)[0] == 201, "POST forwarding after route update")
    logs = subprocess.run(COMPOSE + ["logs", "--no-color", "frontend", "gateway", "management", "analytics", "validation-upstream"],
                          check=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True).stdout
    expect(all(secret not in logs for secret in (marker, tenant, tenant_password, admin_password)), "passwords, token and request payload absent from container logs")
    subprocess.run(COMPOSE + ["restart", "management", "gateway", "analytics"], check=True, stdout=subprocess.DEVNULL)
    wait_for(lambda: request("GET", "/management/health")[0] == 200 and request("GET", "/analytics/health")[0] == 200, "services after container restart", 180)
    wait_for(lambda: request("GET", f"/management/api/tenant/routes/{rid}", token=tenant)[0] == 200, "route persisted after restart", 120)
    wait_for(lambda: (lambda result: result[0] == 200 and result[1]["totalRequests"] >= before["totalRequests"])(request("GET", "/analytics/api/analytics/overview", token=tenant)), "analytics persisted after restart", 120)
    (ROOT / ".gatekeeper-validation.json").write_text(json.dumps({"username": username, "slug": slug, "organizationId": oid, "routeId": rid}), encoding="utf-8")
    print("Validation account and route identifiers saved in ignored .gatekeeper-validation.json.", flush=True)

if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"Validation failed: {type(exc).__name__}", file=sys.stderr)
        sys.exit(1)
