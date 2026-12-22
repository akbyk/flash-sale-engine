#!/usr/bin/env bash
# Stops the local infrastructure and DELETES its data. Other Docker projects are not touched.
# To stop it and keep the data: docker compose -f deploy/docker-compose.yml stop
set -euo pipefail
cd "$(dirname "$0")/.."

docker compose -f deploy/docker-compose.yml down --volumes
