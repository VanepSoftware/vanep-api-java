#!/usr/bin/env bash
# Throwaway environment for VAN-33 (contract-activation): a disposable Postgres 17 container plus
# the API from the current branch, seeded on an empty schema. Never points at the shared dev database.
#   local-env.sh start   start Postgres + API (reuses target/vanep-0.0.1-SNAPSHOT.jar if present)
#   local-env.sh stop    stop the API and drop the container (all data is lost)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
DB_CONTAINER="${QA_DB_CONTAINER:-vanep-van33-qa-db}"
DB_PORT="${QA_DB_PORT:-5439}"
API_PORT="${QA_API_PORT:-8085}"
BASE_URL="http://localhost:$API_PORT"
STATE_DIR="${TMPDIR:-/tmp}/vanep-van33-qa"
JAR="$STATE_DIR/api.jar"
LOG="$STATE_DIR/api.log"
PID_FILE="$STATE_DIR/api.pid"

start() {
  mkdir -p "$STATE_DIR"
  if [[ ! -f "$ROOT/target/vanep-0.0.1-SNAPSHOT.jar" ]]; then
    (cd "$ROOT" && ./mvnw -q -DskipTests package)
  fi
  cp "$ROOT/target/vanep-0.0.1-SNAPSHOT.jar" "$JAR"
  docker rm -f "$DB_CONTAINER" >/dev/null 2>&1 || true
  docker run -d --rm --name "$DB_CONTAINER" -e POSTGRES_USER=vanep -e POSTGRES_PASSWORD=vanep \
    -e POSTGRES_DB=vanep -p "127.0.0.1:$DB_PORT:5432" postgres:17-alpine >/dev/null
  until docker exec "$DB_CONTAINER" pg_isready -U vanep -d vanep >/dev/null 2>&1; do sleep 1; done
  (
    cd "$ROOT"
    set -a
    # shellcheck disable=SC1091
    . ./.env
    set +a
    SPRING_PROFILES_ACTIVE=local SERVER_PORT="$API_PORT" POSTGRES_PORT="$DB_PORT" \
      POSTGRES_USER=vanep POSTGRES_PASSWORD=vanep POSTGRES_DB=vanep \
      VANEP_MAIL_ENABLED=false VANEP_REDIS_ENABLED=false SPRING_CACHE_TYPE=simple \
      VANEP_SEED_ENABLED=true VANEP_SIGNATURE_ENABLED=false \
      WORKER_ENABLED=true EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT2S \
      VANEP_OAUTH_ISSUER= MEDIA_STORAGE_ROOT="$STATE_DIR/media" \
      VANEP_DEEPLINK_BASE_URL=https://www.vanep.com.br \
      nohup java -jar "$JAR" >"$LOG" 2>&1 &
    echo $! >"$PID_FILE"
  )
  until grep -qE 'Seed: trips created|Started VanepApplication|APPLICATION FAILED' "$LOG"; do sleep 2; done
  if grep -q 'APPLICATION FAILED' "$LOG"; then
    echo "API failed to start, see $LOG" >&2
    tail -n 60 "$LOG" >&2
    exit 1
  fi
  # Wait until actuator health is UP (all seeders finished).
  for _ in $(seq 1 30); do
    if curl -sf "$BASE_URL/actuator/health" >/dev/null 2>&1; then
      break
    fi
    sleep 1
  done
  echo "API up on $BASE_URL (throwaway Postgres $DB_CONTAINER on 127.0.0.1:$DB_PORT), log: $LOG"
}

stop() {
  if [[ -f $PID_FILE ]]; then
    kill "$(cat "$PID_FILE")" 2>/dev/null || true
    rm -f "$PID_FILE"
  fi
  docker rm -f "$DB_CONTAINER" >/dev/null 2>&1 || true
  rm -rf "$STATE_DIR"
  echo "stopped and cleaned up"
}

case "${1:-}" in
  start) start ;;
  stop) stop ;;
  *) echo "usage: $0 start|stop" >&2; exit 2 ;;
esac
