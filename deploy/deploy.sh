#!/usr/bin/env bash
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
env_file=${GATEFLOW_ENV_FILE:-"$root/.env.production"}
[[ -f "$env_file" ]] || { echo "Missing private environment file: $env_file" >&2; exit 1; }
command -v docker >/dev/null && docker compose version >/dev/null
command -v python3 >/dev/null || { echo 'python3 is required to validate deployment settings.' >&2; exit 1; }
python3 "$root/deploy/validate-env.py" "$env_file"
docker compose --env-file "$env_file" -f "$root/compose.production.yaml" up -d --build --wait --wait-timeout 600
docker compose --env-file "$env_file" -f "$root/compose.production.yaml" ps
