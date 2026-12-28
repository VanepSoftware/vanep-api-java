#!/usr/bin/env bash
# Rule 55 run for VAN-143 (staging domains): boots the packaged jar with the server's profiles
# (docker,staging) against a throwaway PostgreSQL and Redis. Needs Docker, Java, openssl, curl, jq.
# Never points at the shared dev database.
#   ./mvnw -DskipTests package && scripts/qa/van-143/qa.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
export QA_DB_CONTAINER=vanep-van143-qa-db
REDIS_CONTAINER=vanep-van143-qa-redis
DB_PORT="${QA_DB_PORT:-55432}"
REDIS_PORT_QA="${QA_REDIS_PORT:-56379}"
API_PORT="${QA_API_PORT:-8081}"
export BASE_URL="http://localhost:$API_PORT"
# shellcheck source=../lib.sh
source "$ROOT/scripts/qa/lib.sh"

API=https://api-staging.vanep.com.br
SITE=https://staging.vanep.com.br
WEB_CALLBACK="$API/login/oauth2/code/vanep"
SITE_CALLBACK="$SITE/api/auth/callback/vanep"
OLD_CALLBACK=https://www.vanep.com.br/api/auth/callback/vanep
MOBILE_CALLBACK=com.vanep.vanepmobile://oauth2redirect

JAR=$(ls "$ROOT"/target/vanep-*.jar | head -1)
WORK="$(mktemp -d)"
LOG="$WORK/api.log"
API_PID=""

stop_api() {
  if [[ -n $API_PID ]]; then
    kill "$API_PID" 2>/dev/null || true
    wait "$API_PID" 2>/dev/null || true
    API_PID=""
  fi
}

cleanup() {
  stop_api
  docker rm -f "$QA_DB_CONTAINER" "$REDIS_CONTAINER" >/dev/null 2>&1 || true
  rm -rf "$WORK" "$BODY_FILE"
}
trap cleanup EXIT

openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$WORK/private.pem" 2>/dev/null
openssl rsa -in "$WORK/private.pem" -pubout -out "$WORK/public.pem" 2>/dev/null
PRIVATE_KEY=$(base64 <"$WORK/private.pem" | tr -d '\n')
PUBLIC_KEY=$(base64 <"$WORK/public.pem" | tr -d '\n')
PEPPER=$(openssl rand -hex 32)
CHAT_KEY=$(openssl rand -hex 32)
REMEMBER_KEY=$(openssl rand -hex 32)
CLIENT_SECRET=$(openssl rand -hex 32)

docker run -d --rm --name "$QA_DB_CONTAINER" -p "127.0.0.1:$DB_PORT:5432" -e POSTGRES_USER=vanep \
  -e POSTGRES_PASSWORD=vanep -e POSTGRES_DB=vanep postgres:17-alpine >/dev/null
docker run -d --rm --name "$REDIS_CONTAINER" -p "127.0.0.1:$REDIS_PORT_QA:6379" redis:8-alpine >/dev/null
until docker exec "$QA_DB_CONTAINER" pg_isready -h 127.0.0.1 -U vanep -d vanep >/dev/null 2>&1; do
  sleep 1
done

# start_api <public key> <web redirect uris>
start_api() {
  : >"$LOG"
  (
    cd "$WORK"
    exec env -i PATH="$PATH" HOME="$HOME" \
      SERVER_PORT="$API_PORT" SPRING_PROFILES_ACTIVE=docker,staging \
      SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:$DB_PORT/vanep" \
      POSTGRES_DB=vanep POSTGRES_USER=vanep POSTGRES_PASSWORD=vanep \
      REDIS_DOCKER_HOST=127.0.0.1 REDIS_PORT="$REDIS_PORT_QA" LOGGING_FILE_NAME="$WORK/app.log" \
      VANEP_PASSWORD_PEPPER="$PEPPER" VANEP_CHAT_ENCRYPTION_KEY="$CHAT_KEY" \
      VANEP_REMEMBER_ME_KEY="$REMEMBER_KEY" VANEP_OAUTH_CLIENT_SECRET="$CLIENT_SECRET" \
      VANEP_OAUTH_JWK_PRIVATE_KEY="$PRIVATE_KEY" VANEP_OAUTH_JWK_PUBLIC_KEY="$1" \
      VANEP_OAUTH_ISSUER="$API" VANEP_APP_BASE_URL="$API" VANEP_DEEPLINK_BASE_URL="$SITE" \
      VANEP_OAUTH_REDIRECT_URIS="$2" VANEP_OAUTH_POST_LOGOUT_REDIRECT_URIS="$SITE" \
      GOOGLE_CLIENT_ID=qa GOOGLE_CLIENT_SECRET=qa VANEP_MAIL_ENABLED=false \
      VANEP_RATE_LIMIT_ENABLED=false VANEP_SEED_ENABLED=true MEDIA_STORAGE_ROOT="$WORK/media" \
      java -jar "$JAR" >"$LOG" 2>&1
  ) &
  API_PID=$!
}

wait_ready() {
  # "Started" is logged before the seed runners, so wait for the last seeded record too.
  for _ in $(seq 90); do
    if grep -q 'Started VanepApplication' "$LOG" && [[ -n $(sql "select 1 from users limit 1") ]] &&
      curl -sf "$BASE_URL/.well-known/oauth-authorization-server" >/dev/null 2>&1; then
      sleep 5
      return
    fi
    kill -0 "$API_PID" 2>/dev/null || break
    sleep 2
  done
  tail -40 "$LOG" >&2
  echo "API did not become ready" >&2
  exit 1
}

authorize_status() {
  curl -s -o /dev/null -w '%{http_code}' -G "$BASE_URL/oauth2/authorize" \
    --data-urlencode response_type=code --data-urlencode "client_id=$1" \
    --data-urlencode "redirect_uri=$2" --data-urlencode scope=openid --data-urlencode state=qa \
    --data-urlencode code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM \
    --data-urlencode code_challenge_method=S256
}

table "boot guard"
start_api "" "$WEB_CALLBACK"
for _ in $(seq 90); do
  kill -0 "$API_PID" 2>/dev/null || break
  sleep 2
done
alive=no
kill -0 "$API_PID" 2>/dev/null && alive=yes
check B1 "private key without public key does not boot" no "$alive"
reason=no
grep -q 'vanep.oauth.jwk.public-key (par RSA' "$LOG" && reason=yes
check B2 "log names the missing public key" yes "$reason"
stop_api

table "docker,staging with staging URLs"
start_api "$PUBLIC_KEY" "$WEB_CALLBACK,$SITE_CALLBACK"
wait_ready
check S1 "configured JWK is loaded, not the dev one" yes \
  "$(grep -q 'JWK RSA carregada' "$LOG" && echo yes || echo no)"
check S2 "discovery issuer" "$API" \
  "$(curl -s "$BASE_URL/.well-known/oauth-authorization-server" | jq -r .issuer)"
modulus=$(openssl rsa -pubin -in "$WORK/public.pem" -modulus -noout | cut -d= -f2)
served=$(curl -s "$BASE_URL/oauth2/jwks" | jq -r '.keys[0].n' | tr '_-' '/+')
while ((${#served} % 4)); do served="$served="; done
served=$(base64 -d <<<"$served" | xxd -p -u | tr -d '\n')
check S3 "JWKS serves the configured public key" yes \
  "$([[ $served == "$modulus" ]] && echo yes || echo no)"
TOKEN=$(login "$ADMIN_EMAIL")
check S4 "access token iss" "$API" "$(claims "$TOKEN" | jq -r .iss)"
check S5 "site callback accepted (login redirect)" 302 "$(authorize_status vanep-frontend "$SITE_CALLBACK")"
check S6 "API callback accepted (login redirect)" 302 "$(authorize_status vanep-frontend "$WEB_CALLBACK")"
check S7 "production-looking www callback rejected" 400 "$(authorize_status vanep-frontend "$OLD_CALLBACK")"
check S8 "mobile custom-scheme callback accepted" 302 "$(authorize_status vanep-mobile "$MOBILE_CALLBACK")"
check S9 "unknown client rejected" 400 "$(authorize_status nobody "$SITE_CALLBACK")"
stop_api

table "restart on the same database with other redirect URIs"
start_api "$PUBLIC_KEY" "$OLD_CALLBACK"
wait_ready
check R1 "new env value applies without touching the database" 302 \
  "$(authorize_status vanep-frontend "$OLD_CALLBACK")"
check R2 "previous value is no longer accepted" 400 \
  "$(authorize_status vanep-frontend "$SITE_CALLBACK")"
check R3 "no registered client table exists" 0 \
  "$(sql "select count(*) from information_schema.tables where table_name = 'oauth2_registered_client'")"
stop_api

echo
echo "$PASSED checks passed"
