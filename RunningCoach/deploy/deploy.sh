#!/usr/bin/env bash
# Pulls the Running Coach image that .env names from GitHub Container Registry and starts it (README.md, "Deploy to
# Hetzner"). runningcoach-deploy.timer runs the script every 5 minutes, so a new build of main is live a few minutes
# after GitHub Actions has pushed it. Compose only recreates a container whose image or configuration has changed.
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

docker compose -f compose.prod.yml pull --quiet app
docker compose -f compose.prod.yml up -d --remove-orphans
docker image prune -f > /dev/null
