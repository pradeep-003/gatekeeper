#!/usr/bin/env bash
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
env_file=${GATEFLOW_ENV_FILE:-"$root/.env.production"}
[[ $# -eq 1 ]] || { echo "Usage: $0 /secure/path/backup.sql" >&2; exit 2; }
target=$1
[[ ! -e "$target" ]] || { echo 'Backup target already exists; refusing to overwrite.' >&2; exit 1; }
umask 077
tmp=$(mktemp "${target}.partial.XXXXXX")
trap 'rm -f -- "$tmp"' EXIT
docker compose --env-file "$env_file" -f "$root/compose.production.yaml" exec -T mysql \
  sh -c 'exec env MYSQL_PWD="$MYSQL_PASSWORD" mysqldump --single-transaction --routines --triggers --no-tablespaces -u"$MYSQL_USER" "$MYSQL_DATABASE"' > "$tmp"
[[ -s "$tmp" ]] || { echo 'Backup was empty.' >&2; exit 1; }
mv -- "$tmp" "$target"
trap - EXIT
echo "Backup created at $target. Encrypt and store it separately."
