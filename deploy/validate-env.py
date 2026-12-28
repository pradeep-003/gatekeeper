#!/usr/bin/env python3
"""Validate deployment settings without printing credentials."""
import re
import sys
from pathlib import Path

values = {}
for line in Path(sys.argv[1]).read_text(encoding="utf-8-sig").splitlines():
    line = line.strip()
    if not line or line.startswith("#"):
        continue
    if "=" not in line:
        sys.exit("Invalid environment entry")
    key, value = line.split("=", 1)
    if key in values or not re.fullmatch(r"[A-Z][A-Z0-9_]*", key):
        sys.exit("Duplicate or invalid environment key")
    values[key] = value

keys = ("GATEKEEPER_DB_PASSWORD", "GATEKEEPER_DB_ROOT_PASSWORD", "GATEKEEPER_JWT_SECRET",
        "GATEKEEPER_PLATFORM_PASSWORD", "GATEKEEPER_GATEWAY_PASSWORD")
secrets = [values.get(key, "") for key in keys]
for key, value in zip(keys, secrets):
    minimum = 32 if key == "GATEKEEPER_JWT_SECRET" else 16
    if len(value) < minimum or not re.fullmatch(r"[A-Za-z0-9_-]+", value):
        sys.exit(f"{key} must have at least {minimum} unquoted URL-safe characters")
if len(set(secrets)) != len(secrets):
    sys.exit("Database, JWT, platform and gateway secrets must be distinct")
if not re.fullmatch(r"[A-Za-z0-9_]+", values.get("GATEKEEPER_DB_NAME", "")):
    sys.exit("Invalid database name")
if not re.fullmatch(r"[A-Za-z0-9_]+", values.get("GATEKEEPER_DB_USERNAME", "")):
    sys.exit("Invalid database user")
if values.get("GATEKEEPER_DB_USERNAME") == "root":
    sys.exit("Application database user must not be root")
print("Environment settings passed format and distinctness checks.")
