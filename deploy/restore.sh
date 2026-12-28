#!/usr/bin/env bash
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
env_file=${GATEFLOW_ENV_FILE:-"$root/.env.production"}
[[ $# -eq 2 && "$1" == '--confirm-overwrite' && -s "$2" ]] || { echo "Usage: $0 --confirm-overwrite /secure/path/backup.sql" >&2; exit 2; }
echo 'Restoring overwrites database tables. Stop application services and take a fresh backup first.' >&2
running=$(docker compose --env-file "$env_file" -f "$root/compose.production.yaml" ps --status running --services)
if printf '%s\n' "$running" | grep -Eq '^(management|gateway|analytics)$'; then
  echo 'Stop management, gateway and analytics before restoring.' >&2
  exit 1
fi
docker compose --env-file "$env_file" -f "$root/compose.production.yaml" exec -T mysql \
  sh -c 'exec env MYSQL_PWD="$MYSQL_PASSWORD" mysql -u"$MYSQL_USER" "$MYSQL_DATABASE"' < "$2"
echo 'Restore finished. Restart the application services and verify migrations and health.'
