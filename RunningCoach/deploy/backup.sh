#!/usr/bin/env bash
# Backs up NextStep's databases to the Storage Box (README.md, "Backups"). runningcoach-backup.timer runs the script
# every night. pg_dump writes each database (the event store and the encrypted API keys) to a file first, so a failed
# dump never becomes a snapshot: nextstep_admin, nextstep_athlete, nextstep_coach and runningcoach (the single app's
# database from before the split, kept as a backup). restic then encrypts the dumps, sends them to the repository and
# keeps 14 daily, 8 weekly and 12 monthly snapshots. RabbitMQ is not backed up: the apps' outboxes are in the databases.
#
# restic finds the repository and its password in RESTIC_REPOSITORY and RESTIC_PASSWORD_FILE; the defaults match the
# setup in README.md. If BACKUP_PING_URL is set (e.g. a check at healthchecks.io), the script calls it after each
# backup, so a missing backup raises an alarm there.
set -euo pipefail
cd "$(dirname "$0")"

export RESTIC_REPOSITORY="${RESTIC_REPOSITORY:-sftp:storagebox:runningcoach}"
export RESTIC_PASSWORD_FILE="${RESTIC_PASSWORD_FILE:-$PWD/restic-password}"

# A fixed folder, so the files have the same path in every snapshot (README.md, "Restore").
dumps="$PWD/backup-dumps"
rm -rf "$dumps"; mkdir -m 700 "$dumps"
trap 'rm -rf "$dumps"' EXIT

databases=$(docker compose -f compose.prod.yml exec -T postgres psql -U runningcoach -d postgres -qAt \
  -c "SELECT datname FROM pg_database WHERE datname = 'runningcoach' OR datname LIKE 'nextstep\_%' ORDER BY 1")
for database in $databases; do
  docker compose -f compose.prod.yml exec -T postgres \
    pg_dump --username=runningcoach --format=custom "$database" > "$dumps/$database.dump"
done
restic backup --quiet --tag runningcoach "$dumps"
restic forget --quiet --tag runningcoach --keep-daily 14 --keep-weekly 8 --keep-monthly 12 --prune

if [[ -n "${BACKUP_PING_URL:-}" ]]; then
  curl -fsS -m 10 --retry 3 "$BACKUP_PING_URL" > /dev/null
fi
