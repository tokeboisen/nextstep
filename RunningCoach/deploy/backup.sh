#!/usr/bin/env bash
# Backs up the Running Coach database to the Storage Box (README.md, "Backups"). runningcoach-backup.timer runs the
# script every night. pg_dump writes the whole database (the event store and the encrypted API keys) to a file first,
# so a failed dump never becomes a snapshot. restic then encrypts the dump, sends it to the repository and keeps 14
# daily, 8 weekly and 12 monthly snapshots.
#
# restic finds the repository and its password in RESTIC_REPOSITORY and RESTIC_PASSWORD_FILE; the defaults match the
# setup in README.md. If BACKUP_PING_URL is set (e.g. a check at healthchecks.io), the script calls it after each
# backup, so a missing backup raises an alarm there.
set -euo pipefail
cd "$(dirname "$0")"

export RESTIC_REPOSITORY="${RESTIC_REPOSITORY:-sftp:storagebox:runningcoach}"
export RESTIC_PASSWORD_FILE="${RESTIC_PASSWORD_FILE:-$PWD/restic-password}"

dump="$(mktemp)"
trap 'rm -f "$dump"' EXIT

docker compose -f compose.prod.yml exec -T postgres \
  pg_dump --username=runningcoach --format=custom runningcoach > "$dump"
restic backup --quiet --tag runningcoach --stdin --stdin-filename runningcoach.dump < "$dump"
restic forget --quiet --tag runningcoach --keep-daily 14 --keep-weekly 8 --keep-monthly 12 --prune

if [[ -n "${BACKUP_PING_URL:-}" ]]; then
  curl -fsS -m 10 --retry 3 "$BACKUP_PING_URL" > /dev/null
fi
