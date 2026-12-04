#!/usr/bin/env bash
# PR 4 and PR 5 of VAN-32: a person signs one contract as both parties, in the real Autentique sandbox.
# It prints the signing links, waits for the signatures and checks everything that follows.
#
#   signing.sh webhook   Autentique announces the signatures; also needs ngrok and QA_TUNNEL_DOMAIN, the
#                        domain registered in both Autentique webhook endpoints
#   signing.sh sweep     no webhook ever arrives: only the sweep finds the signatures
#
# See environment.sh for what both need.
set -euo pipefail

MODE="${1:-webhook}"
[[ $MODE == webhook || $MODE == sweep ]] || { echo "unknown mode $MODE" >&2; exit 2; }
[[ $MODE == sweep ]] || : "${QA_TUNNEL_DOMAIN:?}"
COMPARE_AFTER_SECONDS="${QA_COMPARE_AFTER_SECONDS:-300}"
# shellcheck source=environment.sh
source "$(dirname "$0")/environment.sh"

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

signed_files() { sql "select count(*) from media_file where object_key ~ '^contract/$CONTRACT/(signed|pades)/'"; }

# open_document <path> <token>: downloads a PDF route and answers "<status>/<sha>"
open_document() {
  local status
  status=$(curl -s -o "$WORK/route.pdf" -w '%{http_code}' "$BASE_URL/api/contracts/$CONTRACT/$1" -H "Authorization: Bearer $2")
  echo "$status/$(sha "$WORK/route.pdf")"
}

if [[ $MODE == webhook ]]; then
  send_contract
  ngrok http --url="$QA_TUNNEL_DOMAIN" 8080 --log=stdout >"$WORK/tunnel.log" 2>&1 &
  TUNNEL_PID=$!
else
  send_contract EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_RECONCILE_AFTER=PT1M
fi
SECRET="${AUTENTIQUE_WEBHOOK_SECRETS%%,*}"

if [[ $MODE == webhook ]]; then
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
fi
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
wait_until "every event processed" 120 "select count(*) = count(processed_at) from signature_webhook_event"
check F1 "the link is ACTIVE" ACTIVE \
  "$(sql "select l.status from client_driver l join contract c on c.client_driver_id = l.id where c.token = '$CONTRACT'")"
if [[ $MODE == webhook ]]; then
  check F2 "Autentique sent an event per signature and one at the end" "document.finished 1, signature.accepted 2" \
    "$(sql "select string_agg(event_type || ' ' || total, ', ' order by event_type) from (select event_type, count(*) total
      from signature_webhook_event where event_id not like 'qa-%' group by event_type) t")"
else
  check F2 "no webhook arrived: the sweep found the signatures" 0 "$(count signature_webhook_event)"
fi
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
