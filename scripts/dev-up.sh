#!/usr/bin/env bash
# Starts local Redis, PostgreSQL and Redpanda, and waits until all three are ready.
set -euo pipefail
cd "$(dirname "$0")/.."

docker compose -f deploy/docker-compose.yml up -d --wait

cat <<'INFO'

Ready:
  Redis       localhost:6379
  PostgreSQL  localhost:5432, database flashsale (users: orders, payment, sale_control)
  Redpanda    localhost:19092 (Kafka API)
INFO
