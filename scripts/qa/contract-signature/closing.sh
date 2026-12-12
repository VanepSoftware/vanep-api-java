#!/usr/bin/env bash
# PR 5 of VAN-32: refusals, deadlines and what the admin can do, against the real Autentique sandbox.
# Nobody signs. The same sent contract is reopened between the scenarios, so only one document is created.
# It takes about 20 minutes, because Autentique accepts 10 requests per minute.
#
#   closing.sh   see environment.sh for what it needs
set -euo pipefail
# shellcheck source=environment.sh
source "$(dirname "$0")/environment.sh"

# refuse <token> <body>
refuse() { request POST "/api/contracts/$CONTRACT/refuse" "$1" "$2"; }
admin_deletes() { request DELETE "/api/contracts/$CONTRACT" "$ADMIN"; }
admin_moves_to() { request PATCH "/api/contracts/$CONTRACT" "$ADMIN" "{\"status\": \"$1\"}"; }
outcome() { echo "$(contract_status)/$(column cancel_reason)"; }

wait_for_provider_cancellation() {
  wait_until "the cancellation at Autentique" 180 "select count(*) = 0 from jobs where type = 'CANCEL_SIGNATURE_DOCUMENT'"
  check "$1" "the cancellation reached Autentique" 0 "$(sql "select count(*) from failed_jobs where type = 'CANCEL_SIGNATURE_DOCUMENT'")"
}

# blocked_again: yes when the signing deadline changed since $LAST_BLOCK
blocked_again() {
  provider_document | jq -r --arg last "$LAST_BLOCK" 'if .deadline_at > $last then "yes" else "no" end'
}

count_missing_answers() { grep -c contract_signature_document_missing "$WORK/api.log" || true; }

count_notices() {
  sql "select (select count(*) from notification) || '/' || (select count(*) from jobs where type = 'CANCEL_SIGNATURE_DOCUMENT')"
}

send_contract

table "PR 5 — misuse of the refusal changes nothing"
refuse "" '{"reason": "NO_LONGER_NEEDED"}'
expect M1 "no token" 401
refuse invalid '{"reason": "NO_LONGER_NEEDED"}'
expect M2 "an invalid token" 401
refuse "$STRANGER" '{"reason": "NO_LONGER_NEEDED"}'
expect M3 "another client" 403
refuse "$ADMIN" '{"reason": "NO_LONGER_NEEDED"}'
expect M4 "the admin is not a party" 403
request POST /api/contracts/unknown/refuse "$CLIENT" '{"reason": "NO_LONGER_NEEDED"}'
expect M5 "an unknown contract" 403
refuse "$CLIENT" '{}'
expect M6 "no reason" 400
refuse "$CLIENT" '{"reason": "BORED"}'
expect M7 "an unknown reason" 400
refuse "$CLIENT" '{"reason": 1'
expect M8 "malformed JSON" 400
refuse "$CLIENT" '{"reason": "NO_SEATS"}'
expect M9 "the client with a reason of the driver" 422 '.code == "contract.refusal.reason_not_allowed"'
refuse "$DRIVER" '{"reason": "FOUND_ANOTHER_TRANSPORT"}'
expect M10 "the driver with a reason of the client" 422 '.code == "contract.refusal.reason_not_allowed"'
refuse "$CLIENT" '{"reason": "OTHER", "note": "  "}'
expect M11 "another reason without a note" 422 '.code == "contract.refusal.note_required"'
refuse "$CLIENT" "{\"reason\": \"OTHER\", \"note\": \"$(printf 'a%.0s' {1..281})\"}"
expect M12 "a note one character past the limit" 400
check M13 "the contract is unchanged" "AWAITING_SIGNATURES/" "$(outcome)"

table "PR 5 — each party refuses"
refuse "$CLIENT" "{\"reason\": \"OTHER\", \"note\": \"$(printf 'a%.0s' {1..280})\"}"
expect R1 "the client refuses, with a note at the limit" 200 \
  '.status == "CANCELLED" and .signature.cancelReason == "CLIENT_REFUSED" and .signature.refusalReason == "OTHER" and .signature.refusalNote == null'
request GET "/api/contracts/$CONTRACT" "$DRIVER"
expect R2 "the driver sees the reason and not the note" 200 '.signature.refusalReason == "OTHER" and .signature.refusalNote == null'
request GET "/api/contracts/$CONTRACT" "$ADMIN"
expect R3 "the admin reads the note" 200 '.signature.refusalNote | length == 280'
wait_for_provider_cancellation R4
check R5 "Autentique no longer takes signatures" yes "$(blocked_at_provider)"
refuse "$DRIVER" '{"reason": "NO_SEATS"}'
expect R6 "a refused contract is not refused again" 409 '.code == "contract.signature.not_awaiting"'
request POST /api/clients/me/service-requests "$CLIENT" "$(sql "select json_build_object('driverToken', d.token, 'desiredStartDate', current_date + 7,
    'items', json_build_array(json_build_object('dependentToken', k.token, 'days', json_agg(json_build_object(
      'weekday', s.weekday, 'needsOutbound', true, 'needsReturn', true)))))
  from contract c join client_driver l on l.id = c.client_driver_id join driver d on d.id = l.driver_id
  join contract_item i on i.contract_id = c.id join dependent k on k.id = i.dependent_id
  join dependent_school_day s on s.dependent_id = k.id
  where c.token = '$CONTRACT' group by d.token, k.token limit 1")"
expect R7 "the client asks the same driver again for the same child" 201
check R8 "the request of the refused contract stays converted" 1 \
  "$(sql "select count(*) from service_request r join contract c on c.client_driver_id = r.client_driver_id
    where c.token = '$CONTRACT' and r.status = 'CONVERTED'")"
wait_for_rate_limit
reopen
check R9 "the driver refuses twice at once, before the client signs, and only one counts" "200 409" \
  "$(in_parallel POST "$DRIVER" '{"reason": "NO_SEATS"}' "/api/contracts/$CONTRACT/refuse" "/api/contracts/$CONTRACT/refuse")"
check R10 "the refusal is the driver's" "CANCELLED/DRIVER_REFUSED" "$(outcome)"
wait_for_provider_cancellation R11
wait_for_rate_limit

table "PR 5 — the admin with signing on"
reopen
admin_moves_to SIGNED
expect A1 "the admin does not sign for the parties" 409 '.code == "contract.signature.required"'
admin_deletes
expect A2 "a contract out for signature is not deleted" 409 '.code == "contract.signature.cancel_first"'
request GET "/api/contracts/$CONTRACT" "$ADMIN"
expect A3 "the contract is still there" 200 '.status == "AWAITING_SIGNATURES"'
admin_moves_to CANCELLED
expect A4 "the admin cancels" 200 '.status == "CANCELLED" and .signature.cancelReason == "ADMIN_CANCELLED"'
wait_for_provider_cancellation A5
admin_moves_to CANCELLED
expect A6 "a cancelled contract is not cancelled again" 409 '.code == "contract.status.invalid_transition"'
admin_deletes
expect A7 "the cancelled contract is deleted" 204
admin_deletes
expect A8 "a deleted contract is not deleted again" 404
request POST "/api/contracts/$CONTRACT/restore" "$ADMIN"
expect A9 "the deleted contract is restored for the next scenarios" 200 '.status == "CANCELLED"'

table "PR 5 — the answer of the sending was lost"
wait_for_rate_limit
reopen
SENDING="signature_provider, signature_provider_document_id, signature_sandbox, signature_client_signature_id,
  signature_driver_signature_id, signature_client_url, signature_driver_url, signature_sent_at"
LAST_BLOCK=$(provider_document | jq -r .deadline_at)
sql "create table qa_sending as select $SENDING from contract_document;
  update contract_document set ($SENDING) = (null, null, null, null, null, null, null, null)"
admin_moves_to CANCELLED
expect L1 "a contract whose document Vanep does not know is cancelled" 200 '.status == "CANCELLED"'
wait_for_provider_cancellation L2
sql "update contract_document set ($SENDING) = (select $SENDING from qa_sending)"
check L3 "the document was found at Autentique and blocked again" yes "$(blocked_again)"

table "PR 5 — each party has its own deadline (2 min here)"
wait_for_rate_limit
restart_api EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_DEADLINE=PT2M
reopen
sleep 60
check D1 "in time, the contract waits for the client" "AWAITING_SIGNATURES/" "$(outcome)"
wait_until "the client's deadline" 120 "select status = 'CANCELLED' from contract where token = '$CONTRACT'"
check D2 "the client's deadline cancels it" "CANCELLED/SIGNATURE_EXPIRED" "$(outcome)"
wait_for_provider_cancellation D3
reopen "1 hour" "0 seconds"
sleep 60
check D4 "long after the sending, the driver still has their own time" "AWAITING_SIGNATURES/" "$(outcome)"
wait_until "the driver's deadline" 120 "select status = 'CANCELLED' from contract where token = '$CONTRACT'"
check D5 "the driver's deadline cancels it" "CANCELLED/SIGNATURE_EXPIRED" "$(outcome)"
wait_for_provider_cancellation D6

table "PR 5 — Autentique does not answer"
restart_api EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_SWEEP_INTERVAL=PT15S AUTENTIQUE_API_URL=http://localhost:1
reopen
refuse "$CLIENT" '{"reason": "NO_LONGER_NEEDED"}'
expect N1 "nobody refuses" 503 '.code == "contract.signature.provider_unavailable"'
admin_moves_to CANCELLED
expect N2 "the admin does not cancel" 503 '.code == "contract.signature.provider_unavailable"'
reopen "49 hours"
wait_until "two sweeps" 60 "select signature_last_reconciled_at > signature_sent_at + interval '49 hours 20 seconds' from contract_document"
check N3 "an overdue contract is kept and tried again" "AWAITING_SIGNATURES/" "$(outcome)"
wait_for_rate_limit
restart_api EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_SWEEP_INTERVAL=PT15S
wait_until "the next sweep" 60 "select status = 'CANCELLED' from contract where token = '$CONTRACT'"
check N4 "the sweep cancels it once Autentique answers" "CANCELLED/SIGNATURE_EXPIRED" "$(outcome)"
wait_for_provider_cancellation N5

table "PR 5 and 7 — signing off stops new sendings only; what was sent goes on"
restart_api VANEP_SIGNATURE_ENABLED=false EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_SWEEP_INTERVAL=PT15S
reopen
request GET "/api/contracts/$CONTRACT/signature-link" "$CLIENT"
expect O1 "a contract sent before keeps its link" 200 '.url != null'
admin_deletes
expect O3 "a contract sent before is not deleted" 409 '.code == "contract.signature.cancel_first"'
admin_moves_to SIGNED
expect O4 "the admin does not sign a contract sent before" 409 '.code == "contract.signature.required"'
LAST_BLOCK=$(provider_document | jq -r .deadline_at)
admin_moves_to CANCELLED
expect O5 "the admin cancels a contract sent before" 200 '.signature.cancelReason == "ADMIN_CANCELLED"'
wait_for_provider_cancellation O6
check O7 "Autentique blocked the document again" yes "$(blocked_again)"
wait_for_rate_limit
reopen "49 hours"
wait_until "the sweep" 60 "select status = 'CANCELLED' from contract where token = '$CONTRACT'"
check O2 "a contract sent before still expires" "CANCELLED/SIGNATURE_EXPIRED" "$(outcome)"
wait_for_provider_cancellation O10
wait_for_rate_limit
reopen
refuse "$CLIENT" '{"reason": "NO_LONGER_NEEDED"}'
expect O11 "a contract sent before can still be refused" 200 '.signature.cancelReason == "CLIENT_REFUSED"'
wait_for_provider_cancellation O12
reopen
sql "update contract_document set ($SENDING) = (null, null, null, null, null, null, null, null), signature_send_job_token = null"
NOTICES=$(count_notices)
admin_moves_to CANCELLED
expect O8 "the admin cancels a contract never sent" 200 '.status == "CANCELLED" and .signature.cancelReason == null'
sleep 10
check O9 "nobody is told and nothing is cancelled at Autentique" "$NOTICES" "$(count_notices)"
sql "update contract_document set ($SENDING) = (select $SENDING from qa_sending)"

table "PR 5 — the document is gone from Autentique"
wait_for_rate_limit
restart_api EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_SWEEP_INTERVAL=PT15S
check G1 "the document is deleted there" true \
  "$(autentique "{\"query\": \"mutation { deleteDocument(id: \\\"$PROVIDER_ID\\\") }\"}" | jq -r .data.deleteDocument)"
reopen "49 hours"
wait_until "one sweep" 60 "select signature_document_missing_at is not null from contract_document"
MISSING=$(count_missing_answers)
sleep 40
check G2 "the sweep does not cancel it" "AWAITING_SIGNATURES/" "$(outcome)"
check G3 "the next rounds do not ask Autentique again" "$MISSING" "$(count_missing_answers)"
sql "update contract_document set signature_document_missing_at = now() - interval '7 hours'"
wait_until "the sweep after the interval" 60 "select signature_document_missing_at > now() - interval '1 minute' from contract_document"
check G4 "after the interval, they ask once more" "$((MISSING + 1))" "$(count_missing_answers)"
refuse "$CLIENT" '{"reason": "NO_LONGER_NEEDED"}'
expect G5 "nobody refuses it" 503 '.code == "contract.signature.provider_unavailable"'
admin_moves_to CANCELLED
expect G6 "the admin cancels it" 200 '.signature.cancelReason == "ADMIN_CANCELLED"'
wait_for_provider_cancellation G7

table "PR 4 — production with signing off and no webhook secret"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$WORK/jwk.pem" 2>/dev/null
restart_api SPRING_PROFILES_ACTIVE=prod SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5439/vanep \
  SPRING_DATASOURCE_USERNAME=vanep SPRING_DATASOURCE_PASSWORD=vanep SPRING_DATA_REDIS_HOST=localhost \
  SPRING_DATA_REDIS_PORT=6390 VANEP_SIGNATURE_ENABLED=false AUTENTIQUE_SANDBOX=false \
  AUTENTIQUE_API_TOKEN= AUTENTIQUE_WEBHOOK_SECRETS= VANEP_REMEMBER_ME_KEY="$(openssl rand -hex 32)" \
  VANEP_PASSWORD_PEPPER="$(openssl rand -hex 32)" VANEP_CHAT_ENCRYPTION_KEY="$(openssl rand -hex 32)" \
  VANEP_OAUTH_JWK_PRIVATE_KEY="$(cat "$WORK/jwk.pem")" \
  VANEP_OAUTH_JWK_PUBLIC_KEY="$(openssl pkey -in "$WORK/jwk.pem" -pubout)"
EVENTS=$(sql "select count(*) from signature_webhook_event")
webhook qa-production signature.accepted "{\"object\": \"signature\", \"document\": \"$PROVIDER_ID\", \"sandbox\": false}" none
expect P1 "an event without a signature" 401 '.code == "webhook.signature.invalid"'
check P2 "nothing is recorded" "$EVENTS" "$(sql "select count(*) from signature_webhook_event")"

echo
echo "PASSED: $PASSED"
