#!/usr/bin/env python3
"""Bounded smoke checks against the loopback-only production proxy."""
import argparse
import getpass
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path


class NoRedirects(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, newurl):
        return None


OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirects())


def origin(value):
    parsed = urllib.parse.urlsplit(value)
    if (parsed.scheme != 'http' or parsed.hostname not in ('127.0.0.1', 'localhost', '::1')
            or parsed.username or parsed.password or parsed.path not in ('', '/') or parsed.query or parsed.fragment):
        raise ValueError('Base must be a loopback HTTP origin without a path or credentials')
    return value.rstrip('/')


def valid_path(path):
    return (bool(re.fullmatch(r'/[A-Za-z0-9_~./-]+', path)) and '//' not in path
            and all(part not in ('.', '..') for part in path.split('/')))


def owned_route(routes, path):
    for route in routes:
        pattern = route.get('pathPattern', '')
        prefix = pattern[:-3] if pattern.endswith('/**') else None
        if (route.get('active') and 'GET' in route.get('allowedMethods', [])
                and (pattern == path or (prefix is not None and (path == prefix or path.startswith(prefix + '/'))))):
            return True
    return False


def call(base, method, path, body=None, token=None):
    headers = {'Accept': 'application/json'}
    data = None
    if body is not None:
        data = json.dumps(body).encode('utf-8')
        headers['Content-Type'] = 'application/json'
    if token:
        headers['Authorization'] = 'Bearer ' + token
    request = urllib.request.Request(base + path, data=data, headers=headers, method=method)
    try:
        with OPENER.open(request, timeout=20) as response:
            return response.status, response.read(1024 * 1024 + 1), response.headers.get('X-Request-Id')
    except urllib.error.HTTPError as error:
        return error.code, b'', None


def json_call(base, method, path, body=None, token=None):
    status, data, _ = call(base, method, path, body, token)
    return status, json.loads(data) if data else None


def check(condition, label):
    if not condition:
        raise RuntimeError(label)
    print('PASS: ' + label, flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base', default='http://127.0.0.1:8088')
    parser.add_argument('--env-file', default='.env.production')
    parser.add_argument('--tenant', action='store_true', help='Prompt for tenant credentials and test tenant access')
    parser.add_argument('--gateway-path', help='Optional owned active GET route path, without query parameters')
    parser.add_argument('--confirm-live-request', action='store_true', help='Allow one real gateway request and analytics event')
    args = parser.parse_args()
    base = origin(args.base)
    if args.gateway_path and (not args.tenant or not args.confirm_live_request or not valid_path(args.gateway_path)):
        parser.error('--gateway-path requires --tenant, --confirm-live-request and a simple path without a query')
    settings = {}
    for line in Path(args.env_file).read_text(encoding='utf-8-sig').splitlines():
        if line and not line.lstrip().startswith('#') and '=' in line:
            key, value = line.split('=', 1)
            if key in settings:
                raise ValueError('Duplicate environment key')
            settings[key] = value
    for service in ('management', 'gateway', 'analytics'):
        status, health = json_call(base, 'GET', f'/{service}/health')
        key = 'serviceStatus' if service == 'management' else 'appStatus'
        check(status == 200 and health.get(key) == 'UP' and (service != 'management' or health.get('dbStatus') == 'UP'), service + ' health')
    status, auth = json_call(base, 'POST', '/management/api/auth/login', {
        'username': 'platform-admin', 'password': settings['GATEKEEPER_PLATFORM_PASSWORD']})
    check(status == 200 and auth.get('role') == 'PLATFORM_ADMIN', 'platform login')
    platform = auth['token']
    status, organizations = json_call(base, 'GET', '/management/api/platform/organizations', token=platform)
    check(status == 200 and isinstance(organizations, list), 'platform organization access')
    status, _, _ = call(base, 'GET', '/management/api/platform/organizations')
    check(status == 401, 'unauthenticated platform access rejected')
    if not args.tenant:
        print('Tenant and live forwarding checks not requested.', flush=True)
        return
    username = input('Tenant username: ').strip()
    password = getpass.getpass('Tenant password: ')
    status, auth = json_call(base, 'POST', '/management/api/auth/login', {'username': username, 'password': password})
    check(status == 200 and auth.get('role') == 'TENANT_ADMIN', 'tenant login')
    tenant = auth['token']
    check(call(base, 'GET', '/management/api/platform/organizations', token=tenant)[0] == 403, 'tenant role isolation')
    status, routes = json_call(base, 'GET', '/management/api/tenant/routes', token=tenant)
    check(status == 200 and isinstance(routes, list), 'tenant route access')
    status, before = json_call(base, 'GET', '/analytics/api/analytics/overview', token=tenant)
    check(status == 200 and isinstance(before, dict), 'tenant analytics access')
    if not args.gateway_path:
        print('Live forwarding check not requested.', flush=True)
        return
    check(owned_route(routes, args.gateway_path), 'selected path belongs to an active tenant GET route')
    status, _, request_id = call(base, 'GET', '/gateway' + args.gateway_path, token=tenant)
    check(200 <= status < 300 and bool(request_id), 'gateway forwarded one request')
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        status, recent = json_call(base, 'GET', '/analytics/api/analytics/recent', token=tenant)
        if status == 200 and isinstance(recent, list) and any(event.get('requestId') == request_id for event in recent):
            check(True, 'matching gateway request appeared in tenant analytics')
            return
        time.sleep(3)
    raise RuntimeError('analytics event not observed within 60 seconds')


if __name__ == '__main__':
    try:
        main()
    except (OSError, ValueError, KeyError, TypeError, AttributeError, RuntimeError, json.JSONDecodeError) as exc:
        # Do not print exception messages: they can contain URLs or environment values.
        print(f'Smoke check failed ({type(exc).__name__}).', file=sys.stderr)
        sys.exit(1)
