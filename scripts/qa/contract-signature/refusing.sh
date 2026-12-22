#!/usr/bin/env bash
# PR 5 of VAN-32: a person signs as the client, the driver refuses, and the person then tries to sign as
# the driver, in the real Autentique sandbox. No webhook arrives and the sweep is off, so the API only
# learns about the client's signature by asking before it accepts a refusal.
#
#   refusing.sh   see environment.sh for what it needs
set -euo pipefail

ATTEMPT_SECONDS="${QA_ATTEMPT_SECONDS:-300}"
# shellcheck source=environment.sh
source "$(dirname "$0")/environment.sh"

refuse() { request POST "/api/contracts/$CONTRACT/refuse" "$1" "{\"reason\": \"$2\"}"; }

send_contract

cat <<LINK

== SIGN NOW, ONLY AS THE CLIENT (up to $((SIGNING_TIMEOUT_SECONDS / 60)) min)
client: $(column signature_client_url)

LINK
DEADLINE=$((SECONDS + SIGNING_TIMEOUT_SECONDS))
until [[ $(signed_at_provider "$QA_CLIENT_EMAIL") == yes ]]; do
  (( SECONDS < DEADLINE )) || fail "the client's signature" "within $SIGNING_TIMEOUT_SECONDS s" "timeout"
  sleep 20 # Autentique accepts 10 requests per minute.
done
echo "The client signed."

table "PR 5 — a refusal never beats a signature"
check R1 "Vanep has not heard of the signature yet" "" "$(column signature_client_signed_at)"
refuse "$CLIENT" NO_LONGER_NEEDED
expect R2 "the client can no longer refuse" 409 '.code == "contract.refusal.already_signed"'
request GET "/api/contracts/$CONTRACT" "$CLIENT"
expect R3 "the denied refusal recorded the signature" 200 \
  '.status == "AWAITING_SIGNATURES" and .signature.status == "AWAITING_DRIVER" and .signature.clientSignedAt != null'
DRIVER_LINK=$(column signature_driver_url)
refuse "$DRIVER" NO_SEATS
expect R4 "the driver refuses" 200 '.status == "CANCELLED" and .signature.cancelReason == "DRIVER_REFUSED"'
wait_until "the cancellation at Autentique" 180 "select count(*) = 0 from jobs where type = 'CANCEL_SIGNATURE_DOCUMENT'"
check R5 "Autentique no longer takes signatures" yes "$(blocked_at_provider)"

cat <<LINK

== NOW TRY TO SIGN AS THE DRIVER: it must not work ($((ATTEMPT_SECONDS / 60)) min; in a terminal, Enter ends the wait)
driver: $DRIVER_LINK

LINK
if [[ -t 0 ]]; then read -r -t "$ATTEMPT_SECONDS" || true; else sleep "$ATTEMPT_SECONDS"; fi

table "PR 5 — what happens at Autentique after the refusal changes nothing"
check L1 "the driver did not manage to sign" no "$(signed_at_provider "$QA_DRIVER_EMAIL")"
webhook qa-late document.finished "{\"object\": \"document\", \"id\": \"$PROVIDER_ID\", \"sandbox\": true}" "${AUTENTIQUE_WEBHOOK_SECRETS%%,*}"
expect L2 "late news is accepted" 200
wait_until "late event" 60 "select processed_at is not null from signature_webhook_event where event_id = 'qa-late'"
check L3 "the contract is still refused, without the driver's signature" "CANCELLED/DRIVER_REFUSED/" \
  "$(contract_status)/$(column cancel_reason)/$(column signature_driver_signed_at)"

echo
echo "PASSED: $PASSED"
