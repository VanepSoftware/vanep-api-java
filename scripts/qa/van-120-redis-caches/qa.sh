#!/usr/bin/env bash
# Running-API QA for VAN-120 (constitution rule 55): caches and counters in Redis, and the
# API keeps working when Redis is down. Needs the compose stack up (`make up`, profile redis).
# It stops/starts the `redis` container and restarts `vanep`, so run it on dev only.
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
SEED_PASSWORD="${SEED_PASSWORD:-password}"
ADMIN_EMAIL="${ADMIN_EMAIL:-admin@vanep.com.br}"
MOBILE_CLIENT_ID="${MOBILE_CLIENT_ID:-vanep-mobile}"
MAX_ATTEMPTS="${MAX_ATTEMPTS:-5}"
CEP="${CEP:-70040010}"
RATE_CAPACITY="${RATE_CAPACITY:-30}"
RUN_ID="$(date +%s)"

PASSED=0
RESP_STATUS=""
RESP_BODY=""
RESP_TIME=""
BODY_FILE="$(mktemp)"

cleanup() {
  rm -f "$BODY_FILE"
  docker compose start redis >/dev/null 2>&1 || true
}
trap cleanup EXIT

redis_cli() {
  docker compose exec -T redis redis-cli --no-auth-warning "$@"
}

token_request() {
  local out
  out=$(curl -s -o "$BODY_FILE" -w '%{http_code} %{time_total}' -X POST "$BASE_URL/oauth2/token" \
    -d "grant_type=urn:vanep:params:oauth:grant-type:password" \
    --data-urlencode "username=$1" --data-urlencode "password=$2" -d "client_id=$MOBILE_CLIENT_ID")
  RESP_STATUS=${out%% *}
  RESP_TIME=${out##* }
  RESP_BODY=$(cat "$BODY_FILE")
}

get() {
  local out
  out=$(curl -s -o "$BODY_FILE" -w '%{http_code} %{time_total}' -H "Authorization: Bearer $2" "$BASE_URL$1")
  RESP_STATUS=${out%% *}
  RESP_TIME=${out##* }
  RESP_BODY=$(cat "$BODY_FILE")
}

pass() {
  PASSED=$((PASSED + 1))
  printf '| %s | %s | %s | PASS |\n' "$1" "$2" "$3"
}

fail() {
  echo "FAIL | $1 | $2" >&2
  echo "observed HTTP $RESP_STATUS (${RESP_TIME}s) | $RESP_BODY" >&2
  exit 1
}

expect_http() {
  local id=$1 scenario=$2 status=$3 assertion=$4
  if [[ $RESP_STATUS != "$status" ]] || ! jq -e "$assertion" <<<"$RESP_BODY" >/dev/null; then
    fail "$id" "$scenario: expected HTTP $status and $assertion"
  fi
  pass "$id" "$scenario" "HTTP $status (${RESP_TIME}s)"
}

expect_fast() {
  local id=$1 scenario=$2
  if ! awk -v t="$RESP_TIME" 'BEGIN { exit !(t < 1.5) }'; then
    fail "$id" "$scenario: expected under 1.5s"
  fi
  pass "$id" "$scenario" "${RESP_TIME}s"
}

expect_true() {
  local id=$1 scenario=$2 observed=$3
  shift 3
  if ! "$@"; then
    RESP_STATUS="-"
    RESP_BODY="$observed"
    fail "$id" "$scenario"
  fi
  pass "$id" "$scenario" "$observed"
}

fail_logins() {
  for _ in $(seq 1 "$MAX_ATTEMPTS"); do
    token_request "$1" "wrong-password"
  done
}

wait_for_api() {
  for _ in $(seq 1 60); do
    if [[ $(curl -s -o /dev/null -w '%{http_code}' "$BASE_URL/login") == 200 ]]; then
      return 0
    fi
    sleep 2
  done
  echo "SETUP FAIL | API did not come back" >&2
  exit 1
}

echo '| id | scenario | expected | result |'
echo '|---|---|---|---|'

# --- Redis up -----------------------------------------------------------------
redis_cli DEL "vanep:cache:viacep::$CEP" >/dev/null

token_request "$ADMIN_EMAIL" "$SEED_PASSWORD"
expect_http R1 "login with Redis up" 200 '.access_token | length > 0'
ADMIN=$(jq -r .access_token <<<"$RESP_BODY")

get "/api/cep/$CEP" "$ADMIN"
expect_http R2 "CEP lookup with Redis up" 200 '.cityName == "Brasília"'

TTL=$(redis_cli TTL "vanep:cache:viacep::$CEP")
expect_true R3 "ViaCEP answer cached in Redis with the 7-day TTL" "TTL=$TTL" \
  test "$TTL" -gt 600000

CACHED=$(redis_cli GET "vanep:cache:viacep::$CEP")
expect_true R4 "cache entry is plain JSON (no Java class names)" "$CACHED" \
  bash -c "jq -e '.ibge == \"5300108\"' <<<'$CACHED' >/dev/null && ! grep -q '@class' <<<'$CACHED'"

LOCKED_EMAIL="qa-van120-up-$RUN_ID@vanep.test"
fail_logins "$LOCKED_EMAIL"
token_request "$LOCKED_EMAIL" "wrong-password"
expect_http R5 "e-mail locked after $MAX_ATTEMPTS failures" 400 '.error == "account_locked"'

COUNT=$(redis_cli GET "vanep:login-attempts:$LOCKED_EMAIL")
LOCK_TTL=$(redis_cli TTL "vanep:login-attempts:$LOCKED_EMAIL")
expect_true R6 "lock counter lives in Redis with the 15-min TTL" "count=$COUNT ttl=$LOCK_TTL" \
  test "$COUNT" -ge "$MAX_ATTEMPTS" -a "$LOCK_TTL" -gt 800

UPPER_EMAIL=$(tr '[:lower:]' '[:upper:]' <<<"$LOCKED_EMAIL")
token_request "$UPPER_EMAIL" "wrong-password"
expect_http R7 "lock ignores e-mail case" 400 '.error == "account_locked"'

RATE_KEYS=$(redis_cli --scan --pattern 'vanep:rate-limit:viacep:*' | wc -l | tr -d ' ')
expect_true R8 "ViaCEP rate-limit counter lives in Redis" "keys=$RATE_KEYS" test "$RATE_KEYS" -ge 1

# --- Survives a deploy (container recreated) ----------------------------------
docker compose restart vanep >/dev/null 2>&1
wait_for_api

token_request "$LOCKED_EMAIL" "wrong-password"
expect_http D1 "lock survives an API restart" 400 '.error == "account_locked"'

token_request "$ADMIN_EMAIL" "$SEED_PASSWORD"
ADMIN=$(jq -r .access_token <<<"$RESP_BODY")
get "/api/cep/$CEP" "$ADMIN"
expect_http D2 "CEP served after restart" 200 '.cityName == "Brasília"'

# --- Redis down: nothing breaks -----------------------------------------------
docker compose stop redis >/dev/null 2>&1

token_request "$ADMIN_EMAIL" "$SEED_PASSWORD"
expect_http X1 "login with Redis down" 200 '.access_token | length > 0'
ADMIN=$(jq -r .access_token <<<"$RESP_BODY")

token_request "$ADMIN_EMAIL" "$SEED_PASSWORD"
expect_fast X2 "next login skips Redis (no timeout paid)"

get "/api/cep/$CEP" "$ADMIN"
expect_http X3 "CEP lookup with Redis down (straight to ViaCEP)" 200 '.cityName == "Brasília"'

DOWN_EMAIL="qa-van120-down-$RUN_ID@vanep.test"
fail_logins "$DOWN_EMAIL"
token_request "$DOWN_EMAIL" "wrong-password"
expect_http X4 "lockout still works with Redis down (memory)" 400 '.error == "account_locked"'

token_request "$DOWN_EMAIL-other" "wrong-password"
expect_http X5 "an unrelated e-mail is not locked" 400 '.error == "invalid_grant"'

WARNINGS=$(docker compose logs --since 5m vanep 2>&1 | grep -c 'Redis unavailable' || true)
expect_true X6 "outage logged" "warnings=$WARNINGS" test "$WARNINGS" -ge 1

# --- Redis back: the API returns to it on its own -----------------------------
docker compose start redis >/dev/null 2>&1
until [[ $(redis_cli PING 2>/dev/null) == PONG ]]; do sleep 1; done
sleep 31

BACK_EMAIL="qa-van120-back-$RUN_ID@vanep.test"
token_request "$BACK_EMAIL" "wrong-password"
expect_http B1 "login works after Redis comes back" 400 '.error == "invalid_grant"'

BACK_COUNT=$(redis_cli GET "vanep:login-attempts:$BACK_EMAIL")
expect_true B2 "counters are written to Redis again" "count=$BACK_COUNT" test "$BACK_COUNT" = 1

redis_cli DEL "vanep:cache:viacep::$CEP" >/dev/null
get "/api/cep/$CEP" "$ADMIN"
expect_http B3 "CEP lookup after Redis comes back" 200 '.cityName == "Brasília"'

BACK_TTL=$(redis_cli TTL "vanep:cache:viacep::$CEP")
expect_true B4 "cache is filled in Redis again" "TTL=$BACK_TTL" test "$BACK_TTL" -gt 600000

# --- Auth rate limit reaches the mobile password grant (fixed in this change) -----
# Last on purpose: it blocks this IP's password grant for the rest of the window.
RATE_EMAIL="qa-van120-rate-$RUN_ID@vanep.test"
ATTEMPTS=0
while ((ATTEMPTS <= RATE_CAPACITY)); do
  token_request "$RATE_EMAIL-$ATTEMPTS" "wrong-password"
  ATTEMPTS=$((ATTEMPTS + 1))
  [[ $RESP_STATUS == 429 ]] && break
done
expect_true L1 "password grant hits 429 within capacity + 1 requests" \
  "HTTP $RESP_STATUS after $ATTEMPTS requests" test "$RESP_STATUS" = 429

RATE_KEY=$(redis_cli --scan --pattern 'vanep:rate-limit:auth:*|/oauth2/token' | head -1)
expect_true L2 "token rate-limit counter lives in Redis" "$RATE_KEY" test -n "$RATE_KEY"

curl -s -o "$BODY_FILE" -w '%{http_code}' -X POST "$BASE_URL/oauth2/token" \
  -d "grant_type=refresh_token&refresh_token=unknown&client_id=$MOBILE_CLIENT_ID" >"$BODY_FILE.status"
RESP_STATUS=$(cat "$BODY_FILE.status")
RESP_BODY=$(cat "$BODY_FILE")
rm -f "$BODY_FILE.status"
expect_true L3 "refresh grant is not rate limited (web server shares one IP)" \
  "HTTP $RESP_STATUS" test "$RESP_STATUS" != 429

echo
echo "PASS: $PASSED scenarios"
