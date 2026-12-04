#!/usr/bin/env bash
# PR 4 of VAN-32: a person signs one contract as both parties, in the real Autentique sandbox.
# It builds its own throwaway environment, prints the signing links, waits for the signatures, checks
# everything that follows and removes what it created, the Autentique document included.
#
#   QA_CLIENT_EMAIL=... QA_DRIVER_EMAIL=... QA_TUNNEL_DOMAIN=... scripts/qa/contract-signature/signing.sh
#
# QA_TUNNEL_DOMAIN is the ngrok domain registered in both Autentique webhook endpoints. The API token and
# the webhook secrets come from the environment or, when missing, from .env. Needs docker, ngrok, jq,
# python3, Java 25 and the packaged jar (QA_JAR). Ports 8080, 5439, 6390 and 8099 must be free.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$SCRIPT_DIR/../../.." && pwd)"
JAR="${QA_JAR:-$REPO/target/vanep-0.0.1-SNAPSHOT.jar}"
BASE_URL="http://localhost:8080"
QA_DB_CONTAINER="vanep-qa-signing-db"
REDIS_CONTAINER="vanep-qa-signing-redis"
SIGNING_TIMEOUT_SECONDS=1200
COMPARE_AFTER_SECONDS="${QA_COMPARE_AFTER_SECONDS:-300}"
# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"

setting() { sed -n "s/^$1=//p" "$REPO/.env" 2>/dev/null | tr -d "\"'\r"; }
: "${QA_CLIENT_EMAIL:?}" "${QA_DRIVER_EMAIL:?}" "${QA_TUNNEL_DOMAIN:?}"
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
  docker rm -f "$QA_DB_CONTAINER" "$REDIS_CONTAINER" >/dev/null 2>&1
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

# start_api <VANEP_SEED_ENABLED> <AUTENTIQUE_API_URL>
start_api() {
  (cd "$WORK" && exec env -i PATH="$PATH" HOME="$HOME" SPRING_PROFILES_ACTIVE=local SERVER_PORT=8080 \
    POSTGRES_HOST=localhost POSTGRES_PORT=5439 POSTGRES_DB=vanep POSTGRES_USER=vanep POSTGRES_PASSWORD=vanep \
    REDIS_HOST=localhost REDIS_PORT=6390 MEDIA_STORAGE_ROOT="$WORK/media" VANEP_MAIL_ENABLED=false \
    MANAGEMENT_HEALTH_MAIL_ENABLED=false EXPIRY_SWEEP_ENABLED=false VANEP_RATE_LIMIT_ENABLED=false \
    GOOGLE_PLACES_BASE_URL=http://localhost:8099 GOOGLE_PLACES_API_KEY=qa GOOGLE_PLACES_RATE_LIMIT_ENABLED=false \
    VIACEP_BASE_URL=http://localhost:1 VANEP_OAUTH_CLIENT_SECRET=qa GOOGLE_CLIENT_ID=qa GOOGLE_CLIENT_SECRET=qa \
    VANEP_SIGNATURE_ENABLED=true AUTENTIQUE_SANDBOX=true AUTENTIQUE_API_TOKEN="$AUTENTIQUE_API_TOKEN" \
    AUTENTIQUE_WEBHOOK_SECRETS="$AUTENTIQUE_WEBHOOK_SECRETS" VANEP_SEED_ENABLED="$1" AUTENTIQUE_API_URL="$2" \
    "${JAVA_HOME:+$JAVA_HOME/bin/}java" -jar "$JAR") >>"$WORK/api.log" 2>&1 &
  API_PID=$!
  local tries=0
  until curl -sf "$BASE_URL/actuator/health" >/dev/null; do
    (( ++tries < 90 )) && kill -0 "$API_PID" 2>/dev/null || fail "API start" "healthy" "see $WORK/api.log"
    sleep 2
  done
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

sha() { shasum -a 256 "$1" | cut -d' ' -f1; }

# download <label>: both final files as Autentique serves them now
download() {
  local links kind
  links=$(autentique "{\"query\": \"{ document(id: \\\"$PROVIDER_ID\\\") { files { signed certified } } }\"}")
  for kind in signed certified; do
    curl -s -o "$WORK/$1-$kind.pdf" -w "$1 $kind: HTTP %{http_code}, %{size_download} bytes\n" \
      "$(jq -r ".data.document.files.$kind" <<<"$links")"
  done
}

column() { sql "select $1 from contract_document where signature_provider_document_id = '$PROVIDER_ID'"; }
contract_status() { sql "select status from contract where token = '$CONTRACT'"; }
signed_files() { sql "select count(*) from media_file where object_key ~ '^contract/$CONTRACT/(signed|pades)/'"; }

# open_document <path> <token>: downloads a PDF route and answers "<status>/<sha>"
open_document() {
  local status
  status=$(curl -s -o "$WORK/route.pdf" -w '%{http_code}' "$BASE_URL/api/contracts/$CONTRACT/$1" -H "Authorization: Bearer $2")
  echo "$status/$(sha "$WORK/route.pdf")"
}

echo "Preparing the throwaway environment (about 2 min)..."
docker run -d --rm --name "$QA_DB_CONTAINER" -p 5439:5432 -e POSTGRES_USER=vanep -e POSTGRES_PASSWORD=vanep \
  -e POSTGRES_DB=vanep postgres:17-alpine >/dev/null
docker run -d --rm --name "$REDIS_CONTAINER" -p 6390:6379 redis:8-alpine >/dev/null
python3 "$SCRIPT_DIR/../service-request-proposal/places-stub.py" 8099 >/dev/null 2>&1 &
PLACES_PID=$!
wait_until "database" 60 "select true"
sleep 3 # The image restarts Postgres once after creating the database.

# The provider is unreachable until the seeded e-mails are replaced, so it never writes to them.
start_api true http://localhost:1
wait_until "seeded contract" 240 "select count(*) = 1 from contract_document where signature_send_job_token is not null"
stop "$API_PID"
CONTRACT=$(sql "select c.token from contract c join contract_document d on d.contract_id = c.id")
PARTY="select p.user_id from contract c join client_driver l on l.id = c.client_driver_id"
sql "update users set email = '$QA_CLIENT_EMAIL' where id = ($PARTY join client p on p.id = l.client_id where c.token = '$CONTRACT');
  update users set email = '$QA_DRIVER_EMAIL' where id = ($PARTY join driver p on p.id = l.driver_id where c.token = '$CONTRACT')"
start_api false "$AUTENTIQUE_URL"
ngrok http --url="$QA_TUNNEL_DOMAIN" 8080 --log=stdout >"$WORK/tunnel.log" 2>&1 &
TUNNEL_PID=$!
sql "update jobs set run_at = now() where type = 'SEND_CONTRACT_FOR_SIGNATURE'"
wait_until "sending" 180 "select signature_sent_at is not null from contract_document"
PROVIDER_ID=$(sql "select signature_provider_document_id from contract_document")
CLIENT=$(login "$QA_CLIENT_EMAIL")
DRIVER=$(login "$QA_DRIVER_EMAIL")
ADMIN=$(login "$ADMIN_EMAIL")
STRANGER=$(login "$(sql "select u.email from client p join users u on u.id = p.user_id
  where u.email like '%@seed.vanep.com.br' order by u.id limit 1")")
SECRET="${AUTENTIQUE_WEBHOOK_SECRETS%%,*}"
LAST_SECRET="${AUTENTIQUE_WEBHOOK_SECRETS##*,}"
RECORDED="select count(*) from signature_webhook_event where event_id like 'qa-%'"
SIGNATURE_DATA='{"object": "signature", "document": "qa-unknown", "user": {"cpf": "11144477735"}}'

table "PR 4 — the webhook only trusts Autentique"
webhook qa-1 signature.accepted "$SIGNATURE_DATA" forged
expect W1 "a wrong signature is refused" 401 '.code == "webhook.signature.invalid"'
webhook qa-1 signature.accepted "$SIGNATURE_DATA" none
expect W2 "a missing signature is refused" 401
check W3 "nothing was recorded nor queued" "0/0" \
  "$(sql "$RECORDED")/$(sql "select count(*) from jobs where type = 'RECONCILE_CONTRACT_SIGNATURE'")"
webhook qa-1 signature.accepted "$SIGNATURE_DATA" "$SECRET"
expect W4 "the first secret is accepted, even with a stale app token" 200
webhook qa-1 signature.accepted "$SIGNATURE_DATA" "$SECRET"
expect W5 "the same event again is accepted" 200
check W6 "the repeated event was recorded once" 1 "$(sql "$RECORDED")"
webhook qa-2 document.finished '{"object": "document", "id": "qa-unknown", "sandbox": true}' "$LAST_SECRET"
expect W7 "the last secret is accepted" 200
webhook qa-3 document.finished '{"object": "document", "id": "qa-unknown", "sandbox": false}' "$SECRET"
expect W8 "a production event is answered" 200
webhook qa-4 signature.viewed "$SIGNATURE_DATA" "$SECRET"
expect W9 "an event of another type is answered" 200
check W10 "neither was recorded" 2 "$(sql "$RECORDED")"
wait_until "unknown document" 30 "select bool_and(processed_at is not null) from signature_webhook_event"
check W11 "an unknown document changes nothing" "AWAITING_SIGNATURES" "$(contract_status)"
webhook qa-5 signature.accepted "{\"object\": \"signature\", \"document\": \"$PROVIDER_ID\"}" "$SECRET"
wait_until "early event" 60 "select processed_at is not null from signature_webhook_event where event_id = 'qa-5'"
check W12 "an event of a signature nobody made changes nothing" "AWAITING_SIGNATURES/" \
  "$(contract_status)/$(column signature_client_signed_at)"
request GET "/api/contracts/$CONTRACT/document/signed" "$CLIENT"
expect W13 "there is no signed PDF yet" 409 '.code == "contract.signature.not_signed"'
webhook qa-1 signature.accepted "$SIGNATURE_DATA" none "https://$QA_TUNNEL_DOMAIN"
expect W14 "the tunnel reaches the webhook" 401 '.code == "webhook.signature.invalid"'
ORIGINAL=$(open_document document "$CLIENT")

cat <<LINKS

== SIGN NOW, the client first (up to $((SIGNING_TIMEOUT_SECONDS / 60)) min)
1. client: $(column signature_client_url)
2. driver: $(column signature_driver_url)

LINKS
DEADLINE=$((SECONDS + SIGNING_TIMEOUT_SECONDS))
wait_until "the client's signature" $((DEADLINE - SECONDS)) \
  "select signature_client_signed_at is not null from contract_document where signature_provider_document_id = '$PROVIDER_ID'"
echo "The client signed."
wait_until "the driver's signature" $((DEADLINE - SECONDS)) \
  "select signature_driver_signed_at is not null from contract_document where signature_provider_document_id = '$PROVIDER_ID'"
echo "The driver signed. The API waits a minute before it stores the final files; meanwhile, right now:"
download now
wait_until "the signed contract" 240 "select status = 'SIGNED' from contract where token = '$CONTRACT'"

table "PR 4 — both signatures make the contract SIGNED"
wait_until "every event processed" 120 "select bool_and(processed_at is not null) from signature_webhook_event"
check F1 "the link is ACTIVE" ACTIVE \
  "$(sql "select l.status from client_driver l join contract c on c.client_driver_id = l.id where c.token = '$CONTRACT'")"
check F2 "Autentique sent an event per signature and one at the end" "document.finished 1, signature.accepted 2" \
  "$(sql "select string_agg(event_type || ' ' || total, ', ' order by event_type) from (select event_type, count(*) total
    from signature_webhook_event where event_id not like 'qa-%' group by event_type) t")"
check F3 "both files are stored" 2 "$(signed_files)"
check F4 "the signed PDF on disk has the recorded hash" "$(column signed_pdf_sha256)" "$(sha "$WORK/media/contract/$CONTRACT"/signed/*.pdf)"
check F5 "the PAdES file has an embedded digital signature" yes \
  "$(grep -qa /ByteRange "$WORK/media/contract/$CONTRACT"/pades/*.pdf && echo yes || echo no)"
request GET "/api/contracts/$CONTRACT" "$CLIENT"
expect F6 "the client sees the contract signed" 200 ".status == \"SIGNED\" and .signature.status == \"SIGNED\"
  and .signature.clientSignedAt != null and .signature.driverSignedAt != null
  and .signature.signedPdfSha256 == \"$(column signed_pdf_sha256)\""
for caller in CLIENT DRIVER ADMIN; do
  check "F7.$caller" "opens the signed PDF" "200/$(column signed_pdf_sha256)" "$(open_document document/signed "${!caller}")"
done
request GET "/api/contracts/$CONTRACT/document/signed" "$STRANGER"
expect F8 "another client is refused" 403
request GET "/api/contracts/$CONTRACT/document/signed" ""
expect F9 "no token is refused" 401
request GET "/api/contracts/$CONTRACT/document/pades" "$ADMIN"
expect F10 "no route serves the PAdES file" 404
check F11 "the original PDF is the same" "$ORIGINAL" "$(open_document document "$CLIENT")"
check F12 "what the webhooks carry about the signers is not in the log" 0 "$(grep -ciE 'geolocation|11144477735' "$WORK/api.log" || true)"
webhook qa-6 document.finished "{\"object\": \"document\", \"id\": \"$PROVIDER_ID\", \"sandbox\": true}" "$SECRET"
wait_until "late event" 60 "select processed_at is not null from signature_webhook_event where event_id = 'qa-6'"
check F13 "a late event stores nothing again" "2/SIGNED" "$(signed_files)/$(contract_status)"

echo
echo "Waiting $COMPARE_AFTER_SECONDS s to compare the stored files with the ones Autentique serves later..."
sleep "$COMPARE_AFTER_SECONDS"
download later
for kind in signed certified; do
  echo "$kind right after the last signature: $(cmp -s "$WORK/now-$kind.pdf" "$WORK/later-$kind.pdf" && echo same as later || echo different from later)"
done
table "PR 4 — the stored files are the final ones"
check C1 "the signed PDF" "$(sha "$WORK/later-signed.pdf")" "$(sha "$WORK/media/contract/$CONTRACT"/signed/*.pdf)"
check C2 "the PAdES file" "$(sha "$WORK/later-certified.pdf")" "$(sha "$WORK/media/contract/$CONTRACT"/pades/*.pdf)"

# The same signed document again, as if another contract of the same child had finished first.
table "PR 4 — the slot was taken by another contract"
sql "with schedule as (insert into schedule default values returning id),
  origin as (select c.*, i.id as item_id, i.schedule_id from contract c join contract_item i on i.contract_id = c.id where c.token = '$CONTRACT' limit 1),
  slots as (insert into schedule_slot (schedule_id, weekday, leg, shift, pickup_time)
    select schedule.id, s.weekday, s.leg, s.shift, s.pickup_time from schedule, schedule_slot s where s.schedule_id = (select schedule_id from origin)),
  other as (insert into contract (token, client_driver_id, status, starts_on, ends_on, total_amount, installments, due_day)
    select 'qaslottaken', client_driver_id, 'SIGNED', starts_on, ends_on, total_amount, installments, due_day from origin returning id)
  insert into contract_item (token, contract_id, dependent_id, school_id, pickup_city_id, pickup_street, schedule_id, snapshot)
    select 'qaslottaken', other.id, i.dependent_id, i.school_id, i.pickup_city_id, i.pickup_street, schedule.id, i.snapshot
    from other, schedule, contract_item i where i.id = (select item_id from origin)"
sql "update contract set status = 'AWAITING_SIGNATURES' where token = '$CONTRACT';
  update contract_document set signature_client_signed_at = null, signature_driver_signed_at = null, signature_finished_at = null,
    signed_pdf_media_id = null, signed_pdf_sha256 = null, pades_media_id = null where signature_provider_document_id = '$PROVIDER_ID'"
webhook qa-7 document.finished "{\"object\": \"document\", \"id\": \"$PROVIDER_ID\", \"sandbox\": true}" "$SECRET"
wait_until "the cancellation" 120 "select status = 'CANCELLED' from contract where token = '$CONTRACT'"
request GET "/api/contracts/$CONTRACT" "$CLIENT"
expect S1 "the second contract is cancelled for the taken slot" 200 '.status == "CANCELLED" and .signature.cancelReason == "SLOT_TAKEN"'
check S2 "its signed PDF is kept and opens" "200/$(column signed_pdf_sha256)" "$(open_document document/signed "$CLIENT")"

echo
echo "PASSED: $PASSED"
