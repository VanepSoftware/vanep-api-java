#!/usr/bin/env bash
# Manual QA for VAN-32 contract-signature (constitution rule 55).
# Runs against a live API backed by a THROWAWAY database whose contracts were generated before this
# change. See qa.md next to the change.
#
#   qa.sh prepare   against the API of `main` (V88), before this branch's migration runs
#   qa.sh           against the API of this branch, on the same database
#
#   qa.sh signature-smoke <jar>   one real document in the Autentique sandbox, without API or database.
#     Needs AUTENTIQUE_API_TOKEN, QA_CLIENT_EMAIL and QA_DRIVER_EMAIL. It e-mails the first signer.
#
#   qa.sh sending-<step>   the sending and the link against the real sandbox; see sending.sh
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BASE_URL="${BASE_URL:-http://localhost:8083}"
QA_DB_CONTAINER="${QA_DB_CONTAINER:-vanep-van32-qa-db}"
# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"

if [[ ${1-} == prepare ]]; then
  sql "create table qa_document_before as select * from contract_document"
  echo "prepared: $(count qa_document_before) document(s) copied before V90"
  exit 0
fi

if [[ ${1-} == signature-smoke ]]; then
  : "${AUTENTIQUE_API_TOKEN:?}" "${QA_CLIENT_EMAIL:?}" "${QA_DRIVER_EMAIL:?}"
  jar="$(cd "$(dirname "$2")" && pwd)/$(basename "$2")"
  work="$(mktemp -d)"
  trap 'rm -rf "$work"' EXIT
  (cd "$work" && jar xf "$jar" && java -cp "BOOT-INF/classes:BOOT-INF/lib/*" "$SCRIPT_DIR/SignatureSmoke.java") \
    | tee "$work/result.txt"
  smoke() { check "$1" "$2" "$4" "$(sed -n "s/^$3=//p" "$work/result.txt")"; }
  table "PR 2 — the adapter against the Autentique sandbox"
  smoke A1 "a wrong key fails as permanent" wrong_key permanent
  smoke A2 "a sandbox document is created, open for signing" created true
  smoke A3 "the client signs first and the driver last" signers_in_order true
  smoke A4 "each signer gets a signing link" sign_urls true
  smoke A5 "the state shows two signers and no signature" state true
  smoke A6 "the document is found by its reference, only once" found_by_reference 1
  smoke A7 "a cancelled document can no longer be signed" cancelled true
  smoke A8 "a deleted document reads as missing" deleted true
  echo
  echo "PASSED: $PASSED"
  exit 0
fi

if [[ ${1-} == sending-* ]]; then
  # shellcheck source=sending.sh
  source "$SCRIPT_DIR/sending.sh"
  exit 0
fi

FERNANDA=$(login fernanda.dias@seed.vanep.com.br)
CONTRACT=$(sql "select c.token from contract c join client_driver l on l.id = c.client_driver_id
  join client cl on cl.id = l.client_id join users u on u.id = cl.user_id
  where u.email = 'fernanda.dias@seed.vanep.com.br'")
DOCUMENT_ID=$(sql "select d.id from contract_document d join contract c on c.id = d.contract_id where c.token = '$CONTRACT'")

table "PR 1 — V90 on a database with generated contracts"
check M1 "V90 applied by Flyway" 1 \
  "$(sql "select count(*) from flyway_schema_history where version = '90' and success")"
check M1.1 "every document from before V90 is there, unchanged" "t" \
  "$(sql "select count(*) > 0 and bool_and(to_jsonb(d) @> to_jsonb(b)) from qa_document_before b left join contract_document d on d.id = b.id")"
check M2 "no existing document got a signature or a cancellation" 0 \
  "$(sql "select count(*) from contract_document where num_nonnulls(signature_send_job_token, signature_send_failure_code,
          signature_send_failed_at, signature_provider,
          signature_client_signed_at, signature_driver_signed_at, signature_finished_at, signed_pdf_media_id,
          signed_pdf_sha256, pades_media_id, signature_delivery_failed_at, signature_last_reconciled_at,
          signature_document_missing_at, cancel_reason, refusal_reason, refusal_note, cancelled_at) > 0")"
request GET "/api/contracts/$CONTRACT" "$FERNANDA"
expect M3 "the API still reads the contract and its document" 200 \
  '.status == "AWAITING_SIGNATURES" and .document.status == "READY"'

table "PR 1 — the document refuses impossible signature states"
UPDATE="update contract_document set"
WHERE="where id = $DOCUMENT_ID"
SENT="signature_provider = 'AUTENTIQUE', signature_provider_document_id = 'qa-document', signature_sandbox = true,
  signature_client_signature_id = 'qa-client', signature_driver_signature_id = 'qa-driver',
  signature_client_url = 'https://sign.example.com/c', signature_driver_url = 'https://sign.example.com/d',
  signature_sent_at = now()"
BOTH_SIGNED="signature_client_signed_at = now(), signature_driver_signed_at = now()"
REFUSED="cancel_reason = 'CLIENT_REFUSED', cancelled_at = now()"
check_sql_accepted S1 "a whole sending" "$UPDATE $SENT $WHERE"
for column in provider provider_document_id sandbox client_signature_id driver_signature_id client_url driver_url sent_at; do
  check_sql_rejected "S2.$column" "a sending without signature_$column" contract_document_signature_sent_check \
    "$UPDATE $SENT $WHERE; $UPDATE signature_$column = null $WHERE"
done
check_sql_accepted S3 "the send job token alone, before the sending" "$UPDATE signature_send_job_token = 'qajob' $WHERE"
check_sql_accepted S3.1 "a send failure with code and time" \
  "$UPDATE signature_send_failure_code = 'INVALID_CLIENT_EMAIL', signature_send_failed_at = now() $WHERE;
   $UPDATE signature_send_failure_code = 'INVALID_DRIVER_EMAIL', signature_send_failed_at = now() $WHERE;
   $UPDATE signature_send_failure_code = 'INVALID_SIGNER_EMAIL', signature_send_failed_at = now() $WHERE"
check_sql_rejected S3.2 "a send failure code without its time" contract_document_signature_send_failed_check \
  "$UPDATE signature_send_failure_code = 'INVALID_SIGNER_EMAIL' $WHERE"
check_sql_rejected S3.3 "a send failure time without its code" contract_document_signature_send_failed_check \
  "$UPDATE signature_send_failed_at = now() $WHERE"
check_sql_rejected S3.4 "an unknown send failure code" contract_document_signature_send_failure_code_check \
  "$UPDATE signature_send_failure_code = 'SOMETHING', signature_send_failed_at = now() $WHERE"
check_sql_rejected S3.5 "both sent and send-failed at once" contract_document_signature_send_not_both_check \
  "$UPDATE $SENT, signature_send_failure_code = 'PROVIDER_REJECTED', signature_send_failed_at = now() $WHERE"
check_sql_rejected S4 "an unknown provider" contract_document_signature_provider_check \
  "$UPDATE $SENT $WHERE; $UPDATE signature_provider = 'OTHER' $WHERE"
check_sql_rejected S5 "the driver signed and the client did not" contract_document_signature_order_check \
  "$UPDATE $SENT, signature_driver_signed_at = now() $WHERE"
check_sql_accepted S6 "both signed and finished" "$UPDATE $SENT, $BOTH_SIGNED, signature_finished_at = now() $WHERE"
check_sql_rejected S7 "finished with only the client's signature" contract_document_signature_finished_check \
  "$UPDATE $SENT, signature_client_signed_at = now(), signature_finished_at = now() $WHERE"
check_sql_rejected S8 "a signed PDF pointing to a missing file" contract_document_signed_pdf_media_id_fkey \
  "$UPDATE signed_pdf_media_id = 999999 $WHERE"
check_sql_rejected S9 "a PAdES pointing to a missing file" contract_document_pades_media_id_fkey \
  "$UPDATE pades_media_id = 999999 $WHERE"
check_sql_rejected S10 "two documents with the same provider document" contract_document_signature_provider_document_key \
  "$UPDATE $SENT $WHERE;
   insert into contract_document (contract_id, contract_template_id, terms_snapshot, status, render_job_token,
     signature_provider, signature_provider_document_id, signature_sandbox, signature_client_signature_id,
     signature_driver_signature_id, signature_client_url, signature_driver_url, signature_sent_at)
   select (select c.id from contract c where not exists (select 1 from contract_document x where x.contract_id = c.id) limit 1),
     contract_template_id, terms_snapshot, 'PENDING', 'qajob', signature_provider, signature_provider_document_id,
     signature_sandbox, signature_client_signature_id, signature_driver_signature_id, signature_client_url,
     signature_driver_url, signature_sent_at from contract_document $WHERE"

table "PR 1 — the document refuses impossible cancellations"
check_sql_accepted C1 "a deadline cancellation" "$UPDATE cancel_reason = 'SIGNATURE_EXPIRED', cancelled_at = now() $WHERE"
check_sql_accepted C2 "a slot taken after both signed" \
  "$UPDATE $SENT, $BOTH_SIGNED, signature_finished_at = now(), cancel_reason = 'SLOT_TAKEN', cancelled_at = now() $WHERE"
check_sql_accepted C3 "a refusal with OTHER and a note" "$UPDATE $REFUSED, refusal_reason = 'OTHER', refusal_note = 'QA' $WHERE"
check_sql_rejected C4 "a cancel reason without its time" contract_document_cancelled_check \
  "$UPDATE cancel_reason = 'SLOT_TAKEN' $WHERE"
check_sql_rejected C5 "a cancellation time without its reason" contract_document_cancelled_check \
  "$UPDATE cancelled_at = now() $WHERE"
check_sql_rejected C6 "an unknown cancel reason" contract_document_cancel_reason_check \
  "$UPDATE cancel_reason = 'BORED', cancelled_at = now() $WHERE"
check_sql_rejected C7 "a refusal reason on a document that was not cancelled" contract_document_refusal_check \
  "$UPDATE refusal_reason = 'NO_SEATS' $WHERE"
check_sql_rejected C8 "a refusal reason on a deadline cancellation" contract_document_refusal_check \
  "$UPDATE cancel_reason = 'SIGNATURE_EXPIRED', cancelled_at = now(), refusal_reason = 'OTHER' $WHERE"
check_sql_rejected C9 "an unknown refusal reason" contract_document_refusal_reason_check \
  "$UPDATE $REFUSED, refusal_reason = 'BORED' $WHERE"
check_sql_rejected C10 "a note without a refusal reason" contract_document_refusal_note_check \
  "$UPDATE $REFUSED, refusal_note = 'QA' $WHERE"
check_sql_rejected C11 "a note on a reason other than OTHER" contract_document_refusal_note_check \
  "$UPDATE $REFUSED, refusal_reason = 'NO_LONGER_NEEDED', refusal_note = 'QA' $WHERE"
check_sql_accepted C12 "a note at the limit of 280 characters" \
  "$UPDATE $REFUSED, refusal_reason = 'OTHER', refusal_note = repeat('a', 280) $WHERE"
check_sql_rejected C13 "a note one character past the limit" "character varying(280)" \
  "$UPDATE $REFUSED, refusal_reason = 'OTHER', refusal_note = repeat('a', 281) $WHERE"

table "PR 1 — each webhook event is recorded once"
EVENT="insert into signature_webhook_event (provider, event_id, event_type, provider_document_id, received_at)
  values ('AUTENTIQUE', 'qa-event', 'signature.accepted', 'qa-document', now())"
check_sql_rejected W1 "the same event twice" signature_webhook_event_key "$EVENT; $EVENT"
check_sql_accepted W2 "the same event twice, ignoring the repetition" "$EVENT; $EVENT on conflict do nothing"
check_sql_rejected W3 "an unknown provider" signature_webhook_event_provider_check "${EVENT/AUTENTIQUE/OTHER}"
check W4 "nothing was left behind by the checks" "0|0" \
  "$(sql "select (select count(*) from signature_webhook_event) || '|' || (select count(*) from contract_document where signature_sent_at is not null or signature_send_failed_at is not null or cancelled_at is not null)")"

echo
echo "PASSED: $PASSED"
