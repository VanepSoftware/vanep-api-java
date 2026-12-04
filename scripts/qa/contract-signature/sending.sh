# shellcheck shell=bash
# PR 3 of VAN-32: the seeded contract goes to the real Autentique sandbox. Sourced by qa.sh.
# Each step runs against the API restarted with the settings below, on a fresh throwaway database:
#
#   step                 VANEP_SIGNATURE_ENABLED  AUTENTIQUE_API_URL    VANEP_SEED_ENABLED
#   sending-off          false                    (any)                 true
#   (drop and create the database again)
#   sending-down         true                     http://localhost:1    true
#   sending-up           true                     (default)             false
#   sending-forgotten    true                     http://localhost:1    false
#   sending-recovered    true                     (default)             false
#
# From sending-down on, it needs QA_CLIENT_EMAIL and QA_DRIVER_EMAIL: they replace the seeded e-mails
# before anything reaches the provider, and the seed must stay off so it does not bring them back.
# sending-recovered also needs AUTENTIQUE_API_TOKEN and deletes the document at the end.

CONTRACT=$(sql "select c.token from contract c join contract_document d on d.contract_id = c.id where c.deleted_at is null")
DOCUMENT_ID=$(sql "select d.id from contract_document d join contract c on c.id = d.contract_id where c.token = '$CONTRACT'")
LINK="/api/contracts/$CONTRACT/signature-link"
RETRY="/api/contracts/$CONTRACT/signature/retry"
PARTY="select u.email from contract c join client_driver l on l.id = c.client_driver_id"
CLIENT_EMAIL=$(sql "$PARTY join client p on p.id = l.client_id join users u on u.id = p.user_id where c.token = '$CONTRACT'")
DRIVER_EMAIL=$(sql "$PARTY join driver p on p.id = l.driver_id join users u on u.id = p.user_id where c.token = '$CONTRACT'")
SEND_JOBS="select count(*) from jobs where type = 'SEND_CONTRACT_FOR_SIGNATURE'"
CLIENT=$(login "$CLIENT_EMAIL")
DRIVER=$(login "$DRIVER_EMAIL")
ADMIN=$(login "$ADMIN_EMAIL")

column() { sql "select $1 from contract_document where id = $DOCUMENT_ID"; }

# wait_for <what> <expected> <query>
wait_for() {
  local tries=0
  until [[ $(sql "$3") == "$2" ]]; do
    (( ++tries < 90 )) || fail "$1" "$2" "$(sql "$3")"
    sleep 2
  done
}

autentique() {
  curl -s https://api.autentique.com.br/v2/graphql -H 'Content-Type: application/json' \
    -H @<(printf 'Authorization: Bearer %s' "$AUTENTIQUE_API_TOKEN") --data-binary "$1"
}

case $1 in
  sending-off)
    table "PR 3 — signing off keeps the phase 3 behaviour"
    wait_for "document READY" READY "select status from contract_document where id = $DOCUMENT_ID"
    check O1 "the printed contract asked for no sending" "0/" "$(sql "$SEND_JOBS")/$(column signature_send_job_token)"
    request GET "$LINK" "$CLIENT"
    expect O2 "the link is disabled" 409 '.code == "contract.signature.disabled"'
    request POST "$RETRY" "$ADMIN"
    expect O3 "the retry is disabled" 409 '.code == "contract.signature.disabled"'
    request PATCH "/api/contracts/$CONTRACT" "$ADMIN" '{"status": "SIGNED"}'
    expect O4 "the admin still moves the contract to SIGNED" 200 '.status == "SIGNED" and .signature.status == "SIGNED"'
    ;;
  sending-down)
    : "${QA_CLIENT_EMAIL:?}" "${QA_DRIVER_EMAIL:?}"
    table "PR 3 — the provider is unreachable"
    wait_for "first attempt" t "select coalesce(bool_or(attempts > 0), false) from jobs where type = 'SEND_CONTRACT_FOR_SIGNATURE'"
    check D1 "the seeded contract asked for its own sending, which waits in the queue" 1 "$(sql "$SEND_JOBS")"
    request GET "/api/contracts/$CONTRACT" "$CLIENT"
    expect D2 "the contract shows it was not sent" 200 '.signature.status == "NOT_SENT" and .signature.sentAt == null'
    request GET "$LINK" "$CLIENT"
    expect D3 "there is no link yet" 409 '.code == "contract.signature.not_sent"'
    request POST "$RETRY" "$ADMIN"
    expect D4 "the admin cannot send it twice" 409 '.code == "contract.signature.send_in_progress"'
    sql "update users set email = '$QA_CLIENT_EMAIL' where email = '$CLIENT_EMAIL';
      update users set email = '$QA_DRIVER_EMAIL' where email = '$DRIVER_EMAIL'"
    ;;
  sending-up)
    [[ $CLIENT_EMAIL == "${QA_CLIENT_EMAIL:?}" && $DRIVER_EMAIL == "${QA_DRIVER_EMAIL:?}" ]] \
      || fail "e-mails" "the approved ones" "others"
    table "PR 3 — the network is back"
    wait_for "sent" t "select signature_sent_at is not null from contract_document where id = $DOCUMENT_ID"
    check U1 "the contract was sent without anyone acting, in the sandbox" "AUTENTIQUE/t/0" \
      "$(column "signature_provider || '/' || signature_sandbox::text::char(1)")/$(sql "$SEND_JOBS")"
    request GET "/api/contracts/$CONTRACT" "$DRIVER"
    expect U2 "the contract awaits the client and shows no link" 200 \
      '.signature.status == "AWAITING_CLIENT" and (tostring | contains("http") | not)'
    request GET "$LINK" "$CLIENT"
    expect U3 "the client gets their link, with 48 h to sign" 200 \
      "(.url | startswith(\"https://\")) and .url == \"$(column signature_client_url)\"
        and (.deadlineAt | sub(\"\\\\.[0-9]+\"; \"\") | fromdate) - $(column 'floor(extract(epoch from signature_sent_at))') == 172800"
    request GET "$LINK" "$DRIVER"
    expect U4 "the driver waits" 409 '.code == "contract.signature.not_your_turn"'
    request GET "$LINK" "$ADMIN"
    expect U5 "the admin sees the link of the turn" 200 '.url != null'
    stranger=$(sql "select u.email from client p join users u on u.id = p.user_id
      where u.email like '%@seed.vanep.com.br' and u.email <> '$CLIENT_EMAIL' order by u.id limit 1")
    request GET "$LINK" "$(login "$stranger")"
    expect U6 "another client is refused" 403
    request GET "$LINK" ""
    expect U7 "no token is refused" 401
    request GET "$LINK" "invalid"
    expect U8 "an invalid token is refused" 401
    request GET "/api/contracts/unknown/signature-link" "$ADMIN"
    expect U9 "an unknown contract is not found" 404 '.code == "contract.not_found"'
    request POST "$RETRY" "$ADMIN"
    expect U10 "a sent contract is not sent again" 409 '.code == "contract.signature.already_sent"'
    request POST "$RETRY" "$CLIENT"
    expect U11 "a party cannot retry" 403
    sql "update contract_document set signature_client_signed_at = now() where id = $DOCUMENT_ID"
    request GET "$LINK" "$DRIVER"
    expect U12 "the driver gets their own link after the client signs" 200 ".url == \"$(column signature_driver_url)\""
    request GET "$LINK" "$CLIENT"
    expect U13 "the client's turn is over" 409 '.code == "contract.signature.not_your_turn"'
    ;;
  sending-forgotten)
    table "PR 3 — Vanep forgets the document and the network drops again"
    sql "create table if not exists qa_sent as select signature_provider_document_id from contract_document where id = $DOCUMENT_ID"
    sql "update contract_document set signature_provider = null, signature_provider_document_id = null, signature_sandbox = null,
      signature_client_signature_id = null, signature_driver_signature_id = null, signature_client_url = null,
      signature_driver_url = null, signature_sent_at = null, signature_client_signed_at = null where id = $DOCUMENT_ID"
    request POST "$RETRY" "$ADMIN"
    expect F1 "the admin asks for the sending" 202
    sql "update jobs set run_at = now(), attempts = max_attempts - 1 where type = 'SEND_CONTRACT_FOR_SIGNATURE'"
    wait_for "given up" 0 "$SEND_JOBS"
    check F2 "the queue gave up and the contract is still unsent" "1/" \
      "$(sql "select count(*) from failed_jobs where type = 'SEND_CONTRACT_FOR_SIGNATURE'")/$(column signature_provider_document_id)"
    ;;
  sending-recovered)
    : "${AUTENTIQUE_API_TOKEN:?}"
    table "PR 3 — the retry finds the document instead of creating another"
    request POST "$RETRY" "$ADMIN"
    expect R1 "the admin retries the failed sending" 202
    wait_for "sent" t "select signature_sent_at is not null from contract_document where id = $DOCUMENT_ID"
    check R2 "the same provider document was recorded again" "$(sql "select * from qa_sent")" "$(column signature_provider_document_id)"
    check R3 "the failure was cleared" 0 "$(sql "select count(*) from failed_jobs where type = 'SEND_CONTRACT_FOR_SIGNATURE'")"
    sleep 60 # Autentique accepts 10 requests per minute.
    list='{"query": "{ documents(limit: 60, page: 1, showSandbox: true) { data { id name } } }"}'
    found=$(autentique "$list" | jq -r --arg token "$CONTRACT" '.data.documents.data[] | select(.name | contains($token)) | .id')
    check R4 "Autentique has exactly one document of the contract" "$(column signature_provider_document_id)" "$found"
    deleted=$(autentique "{\"query\": \"mutation { deleteDocument(id: \\\"$found\\\") }\"}" | jq -r .data.deleteDocument)
    check R5 "the QA document was deleted" true "$deleted"
    ;;
  *) echo "unknown step $1" >&2; exit 2 ;;
esac

echo
echo "PASSED: $PASSED"
