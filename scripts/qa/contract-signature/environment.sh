# shellcheck shell=bash
# The throwaway environment of signing.sh, refusing.sh, closing.sh and notifying.sh: one contract sent to the real
# Autentique sandbox. Source it after `set -euo pipefail`. It removes everything on exit, the Autentique
# document included.
#
# It needs QA_CLIENT_EMAIL and QA_DRIVER_EMAIL. The API token and the webhook secrets come from the
# environment or, when missing, from .env. Needs docker, jq, python3, Java 25 and the packaged jar (QA_JAR).
# Ports 8080, 5439, 6390 and 8099 must be free.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$SCRIPT_DIR/../../.." && pwd)"
JAR="${QA_JAR:-$REPO/target/vanep-0.0.1-SNAPSHOT.jar}"
BASE_URL="http://localhost:8080"
QA_DB_CONTAINER="vanep-qa-signing-db"
REDIS_CONTAINER="vanep-qa-signing-redis"
MAIL_CONTAINER="vanep-qa-signing-mail"
SIGNING_TIMEOUT_SECONDS=1200
# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"

setting() { sed -n "s/^$1=//p" "$REPO/.env" 2>/dev/null | tr -d "\"'\r"; }
: "${QA_CLIENT_EMAIL:?}" "${QA_DRIVER_EMAIL:?}"
AUTENTIQUE_URL="${AUTENTIQUE_API_URL:-https://api.autentique.com.br/v2/graphql}"
AUTENTIQUE_API_TOKEN="${AUTENTIQUE_API_TOKEN:-$(setting AUTENTIQUE_API_TOKEN)}"
AUTENTIQUE_WEBHOOK_SECRETS="${AUTENTIQUE_WEBHOOK_SECRETS:-$(setting AUTENTIQUE_WEBHOOK_SECRETS)}"
[[ -n $AUTENTIQUE_API_TOKEN && -n $AUTENTIQUE_WEBHOOK_SECRETS ]] || { echo "missing Autentique settings" >&2; exit 2; }
[[ -f $JAR ]] || { echo "missing $JAR: run ./mvnw package" >&2; exit 2; }
for port in 8080 5439 6390 8099; do
  ! nc -z localhost "$port" 2>/dev/null || { echo "port $port is in use" >&2; exit 2; }
done

WORK="$(mktemp -d)"
API_PID=""
TUNNEL_PID=""
PLACES_PID=""
CONTRACT=""

autentique() {
  curl -s "$AUTENTIQUE_URL" -H 'Content-Type: application/json' \
    -H @<(printf 'Authorization: Bearer %s' "$AUTENTIQUE_API_TOKEN") --data-binary "$1"
}

stop() { [[ -z $1 ]] || { kill "$1" 2>/dev/null && wait "$1" 2>/dev/null; } || true; }

cleanup() {
  local exit_code=$? found id
  set +e
  stop "$TUNNEL_PID"
  stop "$API_PID"
  stop "$PLACES_PID"
  if [[ -n $CONTRACT ]]; then
    found=$(autentique '{"query": "{ documents(limit: 60, page: 1, showSandbox: true) { data { id name } } }"}' \
      | jq -r --arg token "$CONTRACT" '.data.documents.data[] | select(.name | contains($token)) | .id')
    for id in $found; do
      echo "Autentique document $id deleted: $(autentique "{\"query\": \"mutation { deleteDocument(id: \\\"$id\\\") }\"}" | jq -r .data.deleteDocument)"
    done
  fi
  docker rm -f "$QA_DB_CONTAINER" "$REDIS_CONTAINER" "$MAIL_CONTAINER" >/dev/null 2>&1
  if (( exit_code == 0 )); then
    rm -rf "$WORK"
  else
    echo "The API log and the downloaded files were kept in $WORK. Delete them after reading: they have personal data." >&2
  fi
}
trap cleanup EXIT
trap 'exit 130' INT TERM

# wait_until <what> <seconds> <query that answers t>
wait_until() {
  local deadline=$((SECONDS + $2))
  until [[ $(sql "$3" 2>/dev/null || true) == t ]]; do
    (( SECONDS < deadline )) || fail "$1" "within $2 s" "timeout"
    sleep 2
  done
}

# start_api [VARIABLE=value...]: the last value of a variable wins
# The logins last the whole script: closing.sh alone takes more than the default 15 min.
start_api() {
  (cd "$WORK" && exec env -i PATH="$PATH" HOME="$HOME" SPRING_PROFILES_ACTIVE=local SERVER_PORT=8080 \
    POSTGRES_HOST=localhost POSTGRES_PORT=5439 POSTGRES_DB=vanep POSTGRES_USER=vanep POSTGRES_PASSWORD=vanep \
    REDIS_HOST=localhost REDIS_PORT=6390 MEDIA_STORAGE_ROOT="$WORK/media" VANEP_MAIL_ENABLED=false \
    MANAGEMENT_HEALTH_MAIL_ENABLED=false EXPIRY_SWEEP_ENABLED=false VANEP_RATE_LIMIT_ENABLED=false \
    GOOGLE_PLACES_BASE_URL=http://localhost:8099 GOOGLE_PLACES_API_KEY=qa GOOGLE_PLACES_RATE_LIMIT_ENABLED=false \
    VIACEP_BASE_URL=http://localhost:1 VANEP_OAUTH_CLIENT_SECRET=qa GOOGLE_CLIENT_ID=qa GOOGLE_CLIENT_SECRET=qa \
    VANEP_SIGNATURE_ENABLED=true AUTENTIQUE_SANDBOX=true AUTENTIQUE_API_TOKEN="$AUTENTIQUE_API_TOKEN" \
    AUTENTIQUE_WEBHOOK_SECRETS="$AUTENTIQUE_WEBHOOK_SECRETS" VANEP_SEED_ENABLED=false \
    VANEP_OAUTH_ACCESS_TOKEN_TTL_MINUTES=60 \
    AUTENTIQUE_API_URL="$AUTENTIQUE_URL" "$@" \
    "${JAVA_HOME:+$JAVA_HOME/bin/}java" -jar "$JAR") >>"$WORK/api.log" 2>&1 &
  API_PID=$!
  local tries=0
  until curl -sf "$BASE_URL/actuator/health" >/dev/null; do
    (( ++tries < 90 )) && kill -0 "$API_PID" 2>/dev/null || fail "API start" "healthy" "see $WORK/api.log"
    sleep 2
  done
}

restart_api() {
  stop "$API_PID"
  start_api "$@"
}

# webhook <event id> <type> <data> <secret, or none to send no signature> [url]
webhook() {
  local body signature args
  body="{\"id\": \"qa\", \"object\": \"webhook\", \"event\": {\"id\": \"$1\", \"type\": \"$2\", \"data\": $3}}"
  args=(-s -o "$BODY_FILE" -w '%{http_code}' -X POST "${5:-$BASE_URL}/api/webhooks/autentique"
    -H 'Content-Type: application/json' -H 'Authorization: Bearer stale' --data-binary "$body")
  if [[ $4 != none ]]; then
    signature=$(BODY="$body" SECRET="$4" python3 -c 'import hashlib, hmac, os
print(hmac.new(os.environ["SECRET"].encode(), os.environ["BODY"].encode(), hashlib.sha256).hexdigest())')
    args+=(-H "x-autentique-signature: $signature")
  fi
  RESP_STATUS=$(curl "${args[@]}")
  RESP_BODY=$(cat "$BODY_FILE")
}

column() { sql "select $1 from contract_document where signature_provider_document_id = '$PROVIDER_ID'"; }
contract_status() { sql "select status from contract where token = '$CONTRACT'"; }

# send_contract [VARIABLE=value...]: the API runs with these settings from the sending on
send_contract() {
  local party="select p.user_id from contract c join client_driver l on l.id = c.client_driver_id"
  echo "Preparing the throwaway environment (about 2 min)..."
  docker run -d --rm --name "$QA_DB_CONTAINER" -p 5439:5432 -e POSTGRES_USER=vanep -e POSTGRES_PASSWORD=vanep \
    -e POSTGRES_DB=vanep postgres:17-alpine >/dev/null
  docker run -d --rm --name "$REDIS_CONTAINER" -p 6390:6379 redis:8-alpine >/dev/null
  python3 "$SCRIPT_DIR/../service-request-proposal/places-stub.py" 8099 >/dev/null 2>&1 &
  PLACES_PID=$!
  wait_until "database" 60 "select true"
  sleep 3 # The image restarts Postgres once after creating the database.

  # The provider is unreachable until the seeded e-mails are replaced, so it never writes to them.
  start_api VANEP_SEED_ENABLED=true AUTENTIQUE_API_URL=http://localhost:1
  wait_until "seeded contract" 240 "select count(*) = 1 from contract_document where signature_send_job_token is not null"
  CONTRACT=$(sql "select c.token from contract c join contract_document d on d.contract_id = c.id")
  stop "$API_PID"
  sql "update users set email = '$QA_CLIENT_EMAIL' where id = ($party join client p on p.id = l.client_id where c.token = '$CONTRACT');
    update users set email = '$QA_DRIVER_EMAIL' where id = ($party join driver p on p.id = l.driver_id where c.token = '$CONTRACT')"
  start_api "$@"
  sql "update jobs set run_at = now() where type = 'SEND_CONTRACT_FOR_SIGNATURE'"
  wait_until "sending" 180 "select signature_sent_at is not null from contract_document"
  PROVIDER_ID=$(sql "select signature_provider_document_id from contract_document")
  CLIENT=$(login "$QA_CLIENT_EMAIL")
  DRIVER=$(login "$QA_DRIVER_EMAIL")
  ADMIN=$(login "$ADMIN_EMAIL")
  # shellcheck disable=SC2034
  STRANGER=$(login "$(sql "select u.email from client p join users u on u.id = p.user_id
    where u.email like '%@seed.vanep.com.br' order by u.id limit 1")")
}

# What Autentique knows about the document now, as JSON.
provider_document() {
  autentique "{\"query\": \"{ document(id: \\\"$PROVIDER_ID\\\") { deadline_at signatures { email action { name } signed { created_at } } } }\"}" \
    | jq -c .data.document
}

# signed_at_provider <email>: yes or no
signed_at_provider() {
  provider_document | jq -r --arg email "$1" \
    'if any(.signatures[]; .action != null and .email == $email and .signed != null) then "yes" else "no" end'
}

# blocked_at_provider: yes when the signing deadline is in the past
blocked_at_provider() {
  provider_document | jq -r 'if (.deadline_at | sub("\\.[0-9]+"; "") | fromdate) <= now then "yes" else "no" end'
}

wait_for_rate_limit() { sleep 61; }

# reopen [sent ago] [client signed ago]: as if the contract had just been sent
reopen() {
  local client_signed_at=null
  if [[ -n ${2-} ]]; then client_signed_at="now() - interval '$2'"; fi
  sql "update contract set status = 'AWAITING_SIGNATURES' where token = '$CONTRACT';
    update contract_document set cancel_reason = null, cancelled_at = null, refusal_reason = null, refusal_note = null,
      signature_last_reconciled_at = null, signature_client_signed_at = $client_signed_at,
      signature_sent_at = now() - interval '${1:-0 seconds}' where signature_provider_document_id = '$PROVIDER_ID'"
}

# Another contract of the same child is signed first.
take_slot() {
  sql "with schedule as (insert into schedule default values returning id),
    origin as (select c.*, i.id as item_id, i.schedule_id from contract c join contract_item i on i.contract_id = c.id where c.token = '$CONTRACT' limit 1),
    slots as (insert into schedule_slot (schedule_id, weekday, leg, shift, pickup_time)
      select schedule.id, s.weekday, s.leg, s.shift, s.pickup_time from schedule, schedule_slot s where s.schedule_id = (select schedule_id from origin)),
    other as (insert into contract (token, client_driver_id, status, starts_on, ends_on, total_amount, installments, due_day)
      select 'qaslottaken', client_driver_id, 'SIGNED', starts_on, ends_on, total_amount, installments, due_day from origin returning id)
    insert into contract_item (token, contract_id, dependent_id, school_id, pickup_city_id, pickup_street, schedule_id, snapshot)
      select 'qaslottaken', other.id, i.dependent_id, i.school_id, i.pickup_city_id, i.pickup_street, schedule.id, i.snapshot
      from other, schedule, contract_item i where i.id = (select item_id from origin)"
}

# As if Vanep had not heard of the signatures of the document yet.
forget_signatures() {
  sql "update contract set status = 'AWAITING_SIGNATURES' where token = '$CONTRACT';
    update contract_document set signature_client_signed_at = null, signature_driver_signed_at = null, signature_finished_at = null,
      signed_pdf_media_id = null, signed_pdf_sha256 = null, pades_media_id = null where signature_provider_document_id = '$PROVIDER_ID'"
}
