#!/usr/bin/env python3
"""Create a private production environment once; never print generated secrets."""
import os
import secrets
import sys
from pathlib import Path

path = Path(sys.argv[1]) if len(sys.argv) == 2 else Path('.env.production')
if len(sys.argv) > 2:
    sys.exit('Usage: python3 deploy/init-env.py [new-env-file]')
values = {
    'GATEKEEPER_DB_NAME': 'gatekeeper_management',
    'GATEKEEPER_DB_USERNAME': 'gatekeeper',
    'GATEKEEPER_DB_PASSWORD': secrets.token_hex(32),
    'GATEKEEPER_DB_ROOT_PASSWORD': secrets.token_hex(32),
    'GATEKEEPER_JWT_SECRET': secrets.token_hex(32),
    'GATEKEEPER_PLATFORM_PASSWORD': secrets.token_hex(32),
    'GATEKEEPER_GATEWAY_USERNAME': 'gateway-service',
    'GATEKEEPER_GATEWAY_PASSWORD': secrets.token_hex(32),
    'GATEKEEPER_PRODUCTION_UPSTREAM_ALLOWLIST': '',
    'GATEKEEPER_HTTP_PORT': '8088',
}
try:
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
except FileExistsError:
    sys.exit('Environment file already exists; it was not changed.')
with os.fdopen(fd, 'w', encoding='utf-8', newline='\n') as file:
    for key, value in values.items():
        file.write(f'{key}={value}\n')
print(f'Created {path} with private permissions. Keep it secret and back it up securely.')
