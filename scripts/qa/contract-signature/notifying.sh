#!/usr/bin/env bash
# PR 6 of VAN-32: every push and e-mail of the signing, with one contract in the real Autentique sandbox.
# The e-mails only reach a throwaway Mailpit, and the pushes stop at a Firebase account that does not exist.
#
#   notifying.sh cancelled   nobody signs; about 5 min
#   notifying.sh signed      a person signs as the client and, when asked, as the driver
#
# See environment.sh for what both need. Ports 1036 and 8036 must also be free.
set -euo pipefail

MODE="${1:-}"
[[ $MODE == cancelled || $MODE == signed ]] || { echo "usage: $0 cancelled|signed" >&2; exit 2; }
# shellcheck source=environment.sh
source "$(dirname "$0")/environment.sh"
MAILPIT="http://localhost:8036/api/v1"
NOTE="qa-private-note"

role_of() { [[ $1 == "$QA_CLIENT_EMAIL" ]] && echo client || echo driver; }

emails_to() { curl -s --get "$MAILPIT/search" --data-urlencode "query=to:\"$1\""; }

# push_to <email> <type>: "<how many>|<title>|<body>|<contract token>|<push jobs tried>"
push_to() {
  sql "select count(distinct n.id), min(n.title), min(n.body), min(n.data ->> 'contractToken'),
      (select count(*) from jobs j where j.type = 'SEND_PUSH' and j.attempts > 0
        and j.payload ->> 'notificationToken' = min(n.token))
    from notification n join users u on u.id = n.user_id where u.email = '$1' and n.type = '$2'"
}

# check_push <id> <email> <type> <title> <body>
check_push() {
  wait_until "$1: the push to be tried" 60 "select exists (select 1 from jobs j
    join notification n on n.token = j.payload ->> 'notificationToken' join users u on u.id = n.user_id
    where j.type = 'SEND_PUSH' and j.attempts > 0 and n.type = '$3' and u.email = '$2')"
  RESP_BODY=$(push_to "$2" "$3")
  [[ $RESP_BODY == "1|$4|$5|$CONTRACT|1" ]] || fail "$1" "one push: $4|$5" "$RESP_BODY"
  pass "$1" "the $(role_of "$2") gets one push: $4" "$5"
}

# check_email <id> <email> <title> <body>
check_email() {
  local tries=0 html
  until [[ $(emails_to "$2" | jq .messages_count) != 0 ]]; do
    (( ++tries < 60 )) || fail "$1" "an e-mail" "none"
    sleep 1
  done
  RESP_BODY=$(emails_to "$2" | jq -r '"\(.messages_count)|\(.messages[0].Subject)"')
  [[ $RESP_BODY == "1|$3" ]] || fail "$1" "one e-mail: $3" "$RESP_BODY"
  html=$(curl -s "$MAILPIT/message/$(emails_to "$2" | jq -r '.messages[0].ID')" | jq -r .HTML)
  [[ $html == *"$4"* ]] || fail "$1" "$4" "$html"
  ! grep -qiE "autentique|$NOTE" <<<"$html" || fail "$1" "neither the provider nor the note" "$html"
  pass "$1" "the $(role_of "$2") gets one e-mail: $3" "$4"
}

# check_both <id> <type> <title> <what follows the name of the other party>
check_both() {
  check_push "$1.1" "$QA_CLIENT_EMAIL" "$2" "$3" "O contrato com $DRIVER_NAME $4"
  check_push "$1.2" "$QA_DRIVER_EMAIL" "$2" "$3" "O contrato com $CLIENT_NAME $4"
  check_email "$1.3" "$QA_CLIENT_EMAIL" "$3" "O contrato com $DRIVER_NAME $4"
  check_email "$1.4" "$QA_DRIVER_EMAIL" "$3" "O contrato com $CLIENT_NAME $4"
}
check_cancelled() { check_both "$1" CONTRACT_CANCELLED "Contrato cancelado" "foi cancelado. Motivo: $2."; }

# check_only <id> <email of who is told> <name of who refused> <what follows that name>
# A refusal is told to the other party only: whoever refused did it in the app.
check_only() {
  check_push "$1.1" "$2" CONTRACT_CANCELLED "Contrato cancelado" "O contrato com $3 $4"
  check_email "$1.2" "$2" "Contrato cancelado" "O contrato com $3 $4"
  sleep 5
  check "$1.3" "and whoever refused is told nothing" 1/1 "$(count_notices)"
}

count_notices() { echo "$(count notification)/$(curl -s "$MAILPIT/messages" | jq .total)"; }

forget_notices() {
  wait_until "the queued e-mails" 60 "select count(*) = 0 from jobs where type = 'SEND_EMAIL'"
  sql "delete from jobs where type = 'SEND_PUSH'; delete from notification"
  curl -s -X DELETE "$MAILPIT/messages" >/dev/null
}

refuse() { request POST "/api/contracts/$CONTRACT/refuse" "$1" "$2"; }

docker run -d --rm --name "$MAIL_CONTAINER" -p 127.0.0.1:1036:1025 -p 127.0.0.1:8036:8025 axllent/mailpit:v1.27 >/dev/null
"$SCRIPT_DIR/../fcm-push/fake-service-account.sh" >"$WORK/firebase.json"
send_contract VANEP_MAIL_ENABLED=true MAIL_HOST=localhost MAIL_PORT=1036 FIREBASE_CREDENTIALS_PATH="$WORK/firebase.json" \
  EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_RECONCILE_AFTER="$([[ $MODE == signed ]] && echo PT1M || echo PT6H)"
CLIENT_NAME=$(column "terms_snapshot -> 'client' ->> 'name'")
DRIVER_NAME=$(column "terms_snapshot -> 'driver' ->> 'name'")
for party in CLIENT DRIVER; do
  request POST /api/devices "${!party}" "{\"fcmToken\": \"qa-$party\", \"platform\": \"ANDROID\"}"
  [[ $RESP_STATUS == 204 ]] || fail "registering the device" 204 "$RESP_STATUS"
done
forget_notices

if [[ $MODE == cancelled ]]; then
  table "PR 6 and 7 — the parties learn that the contract fell, and why"
  refuse "$CLIENT" "{\"reason\": \"OTHER\", \"note\": \"$NOTE\"}"
  expect C1 "the client refuses with a note" 200
  check_only C1 "$QA_DRIVER_EMAIL" "$CLIENT_NAME" "foi cancelado."
  refuse "$DRIVER" '{"reason": "NO_SEATS"}'
  expect C2 "a second refusal is denied" 409
  sleep 5
  check C2.1 "and tells nobody again" 1/1 "$(count_notices)"
  wait_for_rate_limit
  forget_notices
  reopen
  refuse "$DRIVER" '{"reason": "NO_SEATS"}'
  expect C3 "the driver refuses" 200
  check_only C3 "$QA_CLIENT_EMAIL" "$DRIVER_NAME" "foi cancelado. Motivo: não há mais vaga na van."
  wait_for_rate_limit
  forget_notices
  reopen "49 hours"
  wait_until "the sweep" 60 "select status = 'CANCELLED' from contract where token = '$CONTRACT'"
  check_cancelled C4 "o prazo para assinar terminou"
  wait_for_rate_limit

  table "PR 6 — a notice that fails never holds the contract"
  forget_notices
  reopen
  docker stop "$MAIL_CONTAINER" >/dev/null
  request PATCH "/api/contracts/$CONTRACT" "$ADMIN" '{"status": "CANCELLED"}'
  expect E1 "the admin cancels while no e-mail can be sent" 200 '.status == "CANCELLED"'
  for party in CLIENT DRIVER; do
    email=QA_${party}_EMAIL other=$([[ $party == CLIENT ]] && echo "$DRIVER_NAME" || echo "$CLIENT_NAME")
    check_push "E2.$party" "${!email}" CONTRACT_CANCELLED "Contrato cancelado" \
      "O contrato com $other foi cancelado. Motivo: decisão da equipe Vanep."
  done
  wait_until "the failed e-mails" 60 "select count(*) = 2 from failed_jobs where type = 'SEND_EMAIL'"
  check E3 "both e-mails wait for a new attempt" 2 "$(sql "select count(*) from failed_jobs where type = 'SEND_EMAIL' and not permanent")"
else
  SIGNED_DEADLINE=$((SECONDS + SIGNING_TIMEOUT_SECONDS))
  cat <<LINK

== SIGN NOW, ONLY AS THE CLIENT (up to $((SIGNING_TIMEOUT_SECONDS / 60)) min for both signatures)
client: $(column signature_client_url)

LINK
  wait_until "the client's signature" $((SIGNED_DEADLINE - SECONDS)) \
    "select signature_client_signed_at is not null from contract_document"

  table "PR 6 — the driver learns that it is their turn"
  STUDENTS=$(sql "select string_agg(split_part(item ->> 'dependentName', ' ', 1), ' e ') from contract_document,
    jsonb_array_elements(terms_snapshot -> 'items') item")
  TURN_ENDS=$(sql "select to_char((signature_client_signed_at + interval '48 hours') at time zone 'America/Sao_Paulo',
    'DD/MM \"às\" HH24:MI') from contract_document")
  check_push T1 "$QA_DRIVER_EMAIL" CONTRACT_AWAITING_DRIVER_SIGNATURE "Contrato aguardando sua assinatura" \
    "$CLIENT_NAME assinou o contrato de transporte de $STUDENTS. Revise e assine até $TURN_ENDS para confirmar a vaga."
  check T2 "no e-mail from Vanep, and nothing for the client" 1/0 "$(count_notices)"

  cat <<LINK

== NOW SIGN AS THE DRIVER
driver: $(column signature_driver_url)

LINK
  wait_until "the driver's signature" $((SIGNED_DEADLINE - SECONDS)) \
    "select signature_driver_signed_at is not null from contract_document"
  echo "The driver signed. The API waits a minute before it finishes the contract."
  wait_until "the signed contract" 240 "select status = 'SIGNED' from contract where token = '$CONTRACT'"

  table "PR 6 — both parties learn that the contract is signed"
  STARTS_ON=$(sql "select to_char((terms_snapshot -> 'terms' ->> 'startsOn')::date, 'DD/MM/YYYY') from contract_document")
  check_both S1 CONTRACT_SIGNED "Contrato assinado" "foi assinado pelas duas partes. O transporte começa em $STARTS_ON."
  webhook qa-late document.finished "{\"object\": \"document\", \"id\": \"$PROVIDER_ID\", \"sandbox\": true}" "${AUTENTIQUE_WEBHOOK_SECRETS%%,*}"
  wait_until "late event" 60 "select processed_at is not null from signature_webhook_event where event_id = 'qa-late'"
  sleep 5
  check S2 "a repeated event tells nobody again" 3/2 "$(count_notices)"

  table "PR 6 — the slot was taken by another contract"
  forget_notices
  take_slot
  forget_signatures
  webhook qa-slot document.finished "{\"object\": \"document\", \"id\": \"$PROVIDER_ID\", \"sandbox\": true}" "${AUTENTIQUE_WEBHOOK_SECRETS%%,*}"
  wait_until "the cancellation" 120 "select status = 'CANCELLED' from contract where token = '$CONTRACT'"
  check_cancelled L1 "a vaga já foi preenchida por outro contrato"
fi

echo
echo "PASSED: $PASSED"
