#!/usr/bin/env bash
# Pulls the NextStep image that .env names from GitHub Container Registry and starts Administration, Athlete and Coach
# (README.md, "Deploy to Hetzner"). runningcoach-deploy.timer runs the script every 5 minutes, so a new build of main is
# live a few minutes after GitHub Actions has pushed it. Compose only recreates a container whose image or configuration
# has changed.
#
# The first time, migrate-to-three-apps.py stops the single app from before the split and moves its data into the three
# apps' databases before they start; after that it does nothing. If it fails, nothing new is started.
#
#   deploy.sh                 starts the tag in .env (RUNNINGCOACH_IMAGE_TAG)
#   deploy.sh sha-<commit>    pins a fixed version, e.g. to roll back; the timer keeps it
#   deploy.sh latest          follows main again
set -euo pipefail
cd "$(dirname "$0")"

if [[ $# -gt 0 ]]; then
  if [[ ! $1 =~ ^(latest|sha-[0-9a-f]{7})$ ]]; then
    echo "Unknown tag '$1': use latest or sha-<the first 7 characters of the commit>" >&2
    exit 2
  fi
  if ! grep -q '^RUNNINGCOACH_IMAGE_TAG=' .env; then
    echo "RUNNINGCOACH_IMAGE_TAG is missing in .env (see .env.example)" >&2
    exit 1
  fi
  sed -i "s/^RUNNINGCOACH_IMAGE_TAG=.*/RUNNINGCOACH_IMAGE_TAG=$1/" .env
fi

set -a; . ./.env; set +a
project="${COMPOSE_PROJECT_NAME:-runningcoach}"

docker compose -f compose.prod.yml pull --quiet administration
docker compose -f compose.prod.yml up -d --wait postgres
NEXTSTEP_PG_CONTAINER="$project-postgres-1" NEXTSTEP_NETWORK="${project}_default" \
  NEXTSTEP_IMAGE="${RUNNINGCOACH_IMAGE:-ghcr.io/tokeboisen/running-coach}:${RUNNINGCOACH_IMAGE_TAG:-latest}" \
  python3 migrate-to-three-apps.py --if-needed --stop "$project-app-1"
docker compose -f compose.prod.yml up -d --remove-orphans
docker image prune -f > /dev/null
