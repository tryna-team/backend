#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

if [[ ! -f .env.local ]]; then
  echo 'local.env.example을 .env.local로 복사하고 개발용 API 키를 설정하세요.' >&2
  exit 1
fi
compose() {
  docker compose --env-file .env.local -f compose.local.yaml "$@"
}
compose build
compose up -d --wait --wait-timeout 300 postgres valkey neo4j
compose run --rm graph-init
compose up -d --wait --wait-timeout 300

