#!/usr/bin/env bash
# Manual QA for VAN-31 contract-generation (constitution rule 55).
# Runs against a live API backed by a THROWAWAY database seeded on an empty schema: it writes
# rows directly, flips contracts and re-reads the schema. See qa.md next to the change.
#
#   qa.sh prepare   against the API of `main` (V86), before this branch's migrations run
#   qa.sh           against the API of this branch, on the same database
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BASE_URL="${BASE_URL:-http://localhost:8083}"
QA_DB_CONTAINER="${QA_DB_CONTAINER:-vanep-van31-qa-db}"
# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"

ENDED_CONTRACT=qaendedcontract0000000001

seed_contract_id() {
  sql "select c.id from contract c join client_driver l on l.id = c.client_driver_id
       join driver d on d.id = l.driver_id join users u on u.id = d.user_id
       where u.email = 'fabio.teixeira@seed.vanep.com.br' and c.token <> '$ENDED_CONTRACT'
       order by c.id limit 1"
}

# Before V87: an ended contract of the seed's family whose dependent is then removed, so the
# migration has to fill the snapshot of an item whose registry row is gone.
prepare() {
  local contract_id
  contract_id=$(seed_contract_id)
  sql "with s as (insert into schedule default values returning id),
       c as (insert into contract (token, client_driver_id, status, starts_on, ends_on,
               total_amount, installments, due_day)
             select '$ENDED_CONTRACT', client_driver_id, 'ENDED', date '2025-02-01',
               date '2025-12-15', 4200, 12, 5 from contract where id = $contract_id returning id)
       insert into contract_item (token, contract_id, dependent_id, school_id, pickup_city_id,
         pickup_street, schedule_id)
       select 'qaendeditem00000000000001', c.id, d.id, i.school_id, i.pickup_city_id, 'Rua QA', s.id
       from c, s, contract_item i
       join dependent d on d.client_id = (select client_id from dependent where id = i.dependent_id)
         and d.id <> i.dependent_id
       where i.contract_id = $contract_id" >/dev/null
  sql "update dependent set deleted_at = now()
       where id = (select dependent_id from contract_item where token = 'qaendeditem00000000000001')"
  echo "prepared: ended contract $ENDED_CONTRACT with a removed dependent"
}

if [[ ${1-} == prepare ]]; then
  prepare
  exit 0
fi

ANA=$(login ana.souza@seed.vanep.com.br)
FABIO=$(login fabio.teixeira@seed.vanep.com.br)
GUSTAVO=$(login gustavo.santos@seed.vanep.com.br)
BRUNO=$(login bruno.lima@seed.vanep.com.br)
ADMIN=$(login "$ADMIN_EMAIL")

SEED_CONTRACT_ID=$(seed_contract_id)
SEED_CONTRACT=$(sql "select token from contract where id = $SEED_CONTRACT_ID")
REMOVED_DEPENDENT=$(sql "select d.token from contract_item i join dependent d on d.id = i.dependent_id
                         where i.token = 'qaendeditem00000000000001'")
REMOVED_NAME=$(sql "select d.name from contract_item i join dependent d on d.id = i.dependent_id
                    where i.token = 'qaendeditem00000000000001'")
SEED_DEPENDENT=$(sql "select d.token from contract_item i join dependent d on d.id = i.dependent_id
                      where i.contract_id = $SEED_CONTRACT_ID")
SEED_DEPENDENT_NAME=$(sql "select name from dependent where token = '$SEED_DEPENDENT'")
VAN_A_ID=$(sql "select v.id from vehicle v join driver d on d.id = v.driver_id join users u on u.id = d.user_id
                where u.email = 'fabio.teixeira@seed.vanep.com.br' and v.deleted_at is null order by v.id limit 1")
VAN_A=$(sql "select token from vehicle where id = $VAN_A_ID")

table "PR 1 — V87 on a database seeded before it"
check M1 "V87 applied by Flyway" "1" \
  "$(sql "select count(*) from flyway_schema_history where version = '87' and success")"
check M2 "every item has a snapshot" "0" "$(sql "select count(*) from contract_item where snapshot is null")"
check M3 "item of a removed dependent got the dependent's name" "$REMOVED_NAME" \
  "$(sql "select snapshot -> 'dependent' ->> 'name' from contract_item where token = 'qaendeditem00000000000001'")"
check M4 "snapshot has school and pickup city with state" "t" \
  "$(sql "select (snapshot -> 'school' ->> 'name') is not null and (snapshot -> 'pickup' ->> 'stateUf') is not null
          from contract_item where token = 'qaendeditem00000000000001'")"
check_sql_rejected M5 "CHECK refuses a snapshot without its keys" contract_item_snapshot_check \
  "update contract_item set snapshot = '{\"version\": 1}' where token = 'qaendeditem00000000000001'"
check_sql_rejected M6 "snapshot is NOT NULL" "null value" \
  "update contract_item set snapshot = null where token = 'qaendeditem00000000000001'"
check M7 "contract.vehicle_id exists, null on old contracts" "0" \
  "$(sql "select count(*) from contract where vehicle_id is not null")"
check M8 "partial index on contract.vehicle_id" "1" \
  "$(sql "select count(*) from pg_indexes where indexname = 'contract_vehicle_idx'")"
check_sql_rejected M9 "vehicle_id must reference a vehicle" contract_vehicle_id_fkey \
  "update contract set vehicle_id = 999999 where token = '$ENDED_CONTRACT'"

table "PR 1 — the contract is read from itself"
request GET "/api/contracts/$ENDED_CONTRACT" "$ADMIN"
expect C1 "admin reads an ended contract whose dependent was removed" 200 \
  ".items | length == 1 and .[0].dependentToken == \"$REMOVED_DEPENDENT\" and .[0].dependentName == \"$REMOVED_NAME\""
expect C2 "admin contract has no van" 200 ".vehicleToken == null"
request GET "/api/contracts/$ENDED_CONTRACT" "$ANA"
expect C3 "the client reads it too" 200 ".items[0].dependentName == \"$REMOVED_NAME\" and (.items[0].schoolToken | length) > 0"
request GET "/api/contracts/$ENDED_CONTRACT" "$FABIO"
expect C4 "the driver reads it too" 200 ".items[0].pickupCityToken != null and .items[0].pickupCityName != null"
request GET "/api/contracts/$ENDED_CONTRACT" "$BRUNO"
expect C5 "another client is refused" 403
request GET "/api/contracts/$ENDED_CONTRACT" "$GUSTAVO"
expect C6 "another driver is refused" 403
request GET "/api/contracts/$ENDED_CONTRACT" ""
expect C7 "no token" 401
request GET "/api/contracts/$ENDED_CONTRACT" "invalid.token.value"
expect C8 "invalid token" 401
sql "update dependent set name = 'Nome Novo QA' where token = '$SEED_DEPENDENT'" >/dev/null
request GET "/api/contracts/$SEED_CONTRACT" "$ANA"
expect C9 "renaming the dependent does not rename the contract" 200 \
  ".items[0].dependentName == \"$SEED_DEPENDENT_NAME\""
sql "update dependent set name = '$SEED_DEPENDENT_NAME' where token = '$SEED_DEPENDENT'" >/dev/null
request GET "/api/client-drivers/$(sql "select l.token from contract c join client_driver l on l.id = c.client_driver_id where c.id = $SEED_CONTRACT_ID")/contracts" "$ANA"
expect C10 "the link's contracts list both, the ended one with its item" 200 \
  "length == 2 and (map(select(.token == \"$ENDED_CONTRACT\")) | .[0].items | length) == 1"

table "PR 1 — route, occupancy and students by van"
request GET /api/drivers/me/students "$FABIO"
expect R1 "students list the seed's contract student" 200 \
  "map(select(.source == \"CONTRACT_ITEM\" and .dependentToken == \"$SEED_DEPENDENT\")) | length == 1"
expect R2 "a contract without a van answers no vehicleToken" 200 \
  "map(select(.source == \"CONTRACT_ITEM\")) | all(.vehicleToken == null)"
OCCUPANCY_BEFORE=$(curl -s "$BASE_URL/api/drivers/me/occupancy" -H "Authorization: Bearer $FABIO" | jq -c .)
VAN_B_ID=$(sql "insert into vehicle (token, driver_id, plate, brand, model, manufacture_year, color, capacity, is_active)
                select 'qavanb000000000000000001', driver_id, 'QAB1C23', brand, model, manufacture_year, color, capacity, true
                from vehicle where id = $VAN_A_ID returning id")
VAN_B=qavanb000000000000000001
sql "update contract set vehicle_id = $VAN_A_ID where id = $SEED_CONTRACT_ID" >/dev/null
request GET "/api/drivers/me/students?vehicleToken=$VAN_A" "$FABIO"
expect R3 "filtering by the contract's van keeps its student, with the van's token" 200 \
  "map(select(.dependentToken == \"$SEED_DEPENDENT\")) | length == 1 and .[0].vehicleToken == \"$VAN_A\""
request GET "/api/drivers/me/students?vehicleToken=$VAN_B" "$FABIO"
expect R4 "another van leaves the contract's student out" 200 \
  "map(select(.dependentToken == \"$SEED_DEPENDENT\")) | length == 0"
request GET /api/drivers/me/students "$FABIO"
expect R5 "without a filter the student is there, with the van" 200 \
  "map(select(.dependentToken == \"$SEED_DEPENDENT\")) | .[0].vehicleToken == \"$VAN_A\""
request GET "/api/drivers/me/occupancy?vehicleToken=$VAN_A" "$FABIO"
expect R6 "occupancy of the contract's van counts the student" 200 "(.students // 0) >= 1"
OCCUPANCY_A=$RESP_BODY
request GET "/api/drivers/me/occupancy?vehicleToken=$VAN_B" "$FABIO"
expect R7 "occupancy of another van does not" 200 \
  "(.students) == ($OCCUPANCY_A | .students) - 1"
request GET /api/drivers/me/occupancy "$FABIO"
expect R8 "occupancy without a filter is the same as before the van was set" 200 \
  ". == $OCCUPANCY_BEFORE"
sql "update vehicle set deleted_at = now() where id = $VAN_A_ID" >/dev/null
request GET "/api/contracts/$SEED_CONTRACT" "$ANA"
expect R9 "the contract still answers the token of its removed van" 200 ".vehicleToken == \"$VAN_A\""
sql "update vehicle set deleted_at = null where id = $VAN_A_ID" >/dev/null
sql "update vehicle set is_active = false where id = $VAN_A_ID" >/dev/null
request GET "/api/drivers/me/students?vehicleToken=$VAN_B" "$FABIO"
expect R10 "a contract whose van was deactivated counts as without a van, in every van" 200 \
  "map(select(.dependentToken == \"$SEED_DEPENDENT\")) | length == 1"
request GET "/api/drivers/me/students?vehicleToken=$VAN_A" "$FABIO"
expect R11 "the deactivated van itself cannot be filtered" 422
sql "update vehicle set is_active = true where id = $VAN_A_ID" >/dev/null
sql "update contract set vehicle_id = null where id = $SEED_CONTRACT_ID" >/dev/null
sql "delete from vehicle where id = $VAN_B_ID" >/dev/null

table "PR 1 — signing checks the slots"
SEED_ITEM_ID=$(sql "select id from contract_item where contract_id = $SEED_CONTRACT_ID")
awaiting_copy() {
  local token=$1
  sql "with s as (insert into schedule default values returning id),
       slots as (insert into schedule_slot (schedule_id, weekday, leg, shift, pickup_time)
                 select s.id, weekday, leg, shift, pickup_time from s, schedule_slot
                 where schedule_id = (select schedule_id from contract_item where id = $SEED_ITEM_ID)
                   and deleted_at is null returning schedule_id),
       c as (insert into contract (token, client_driver_id, status, starts_on, ends_on,
               total_amount, installments, due_day)
             select '$token', client_driver_id, 'AWAITING_SIGNATURES', starts_on, ends_on,
               total_amount, installments, due_day from contract where id = $SEED_CONTRACT_ID returning id)
       insert into contract_item (token, contract_id, dependent_id, school_id, pickup_city_id,
         pickup_street, schedule_id, snapshot)
       select substr(md5('$token'), 1, 25), c.id, dependent_id, school_id, pickup_city_id,
         pickup_street, s.id, snapshot
       from c, s, contract_item where contract_item.id = $SEED_ITEM_ID" >/dev/null
}
status_of() {
  sql "select status from contract where token = '$1'"
}
signed_patch='{"status": "SIGNED"}'
request PATCH "/api/contracts/$SEED_CONTRACT" "$ADMIN" '{"status": "ENDED"}'
expect S0 "the seed's active contract ends (frees the slots)" 200 '.status == "ENDED"'
awaiting_copy qaawaitingcontract0000001
awaiting_copy qaawaitingcontract0000002
request PATCH /api/contracts/qaawaitingcontract0000001 "$ADMIN" "$signed_patch"
expect S1 "first contract awaiting signatures is signed" 200 '.status == "SIGNED"'
request PATCH /api/contracts/qaawaitingcontract0000002 "$ADMIN" "$signed_patch"
expect S2 "second one, same dependent and slots, is refused" 409 \
  '.detail == "O dependente já tem este dia e trecho em outro contrato assinado e não encerrado."'
check S3 "the refused one is still awaiting signatures" AWAITING_SIGNATURES "$(status_of qaawaitingcontract0000002)"
request PATCH /api/contracts/qaawaitingcontract0000002 "$ADMIN" '{"status": "CANCELLED"}'
expect S4 "cancelling it does not check the slots" 200 '.status == "CANCELLED"'
request PATCH /api/contracts/qaawaitingcontract0000001 "$ADMIN" '{"status": "CANCELLED"}'
expect S5 "cancelling the signed one frees the slots again" 200 '.status == "CANCELLED"'
awaiting_copy qaawaitingcontract0000003
awaiting_copy qaawaitingcontract0000004
check S6 "two concurrent signings of the same dependent: one 200, one 409" "200 409" \
  "$(in_parallel PATCH "$ADMIN" "$signed_patch" /api/contracts/qaawaitingcontract0000003 /api/contracts/qaawaitingcontract0000004)"
check S7 "exactly one of them is signed" 1 \
  "$(sql "select count(*) from contract where token in ('qaawaitingcontract0000003', 'qaawaitingcontract0000004') and status = 'SIGNED'")"
request PATCH /api/contracts/qaawaitingcontract0000003 "$ANA" "$signed_patch"
expect S8 "a client cannot sign by PATCH" 403
request PATCH /api/contracts/qaawaitingcontract0000003 "" "$signed_patch"
expect S9 "no token" 401
request PATCH /api/contracts/unknowncontracttoken00001 "$ADMIN" "$signed_patch"
expect S10 "unknown contract" 404

table "PR 3 — the template registry and the contract document"
check D1 "V88 leaves one published CONTRACT v1 and nothing else" "CONTRACT|1|PUBLISHED" \
  "$(sql "select contract_type, version, status from contract_template")"
JAR_HASH=$(unzip -p "${APP_JAR:-$SCRIPT_DIR/../../../target/vanep-0.0.1-SNAPSHOT.jar}" \
  BOOT-INF/classes/templates/contract/contract-v1.html | shasum -a 256 | cut -d' ' -f1)
check D2 "the registered hash is the SHA-256 of the file in the jar" "$JAR_HASH" \
  "$(sql "select body_sha256 from contract_template where contract_type = 'CONTRACT' and version = 1")"
NEW_TEMPLATE="insert into contract_template (contract_type, version, status, resource_path, body_sha256, published_at)"
check_sql_rejected D3 "a second PUBLISHED version of the same type" contract_template_published_key \
  "$NEW_TEMPLATE values ('CONTRACT', 2, 'PUBLISHED', 'templates/contract/contract-v2.html', repeat('a', 64), now())"
check_sql_accepted D4 "archiving v1 and publishing v2 in one migration" \
  "update contract_template set status = 'ARCHIVED' where version = 1;
   $NEW_TEMPLATE values ('CONTRACT', 2, 'PUBLISHED', 'templates/contract/contract-v2.html', repeat('a', 64), now())"
check_sql_rejected D5 "a repeated (type, version)" contract_template_type_version_key \
  "$NEW_TEMPLATE values ('CONTRACT', 1, 'ARCHIVED', 'templates/contract/contract-v1.html', repeat('a', 64), now())"
check_sql_rejected D6 "a hash that is not lowercase hex" contract_template_body_sha256_check \
  "$NEW_TEMPLATE values ('AMENDMENT', 1, 'PUBLISHED', 'templates/contract/amendment-v1.html', repeat('G', 64), now())"
check_sql_rejected D7 "an unknown template type" contract_template_type_check \
  "$NEW_TEMPLATE values ('LEASE', 1, 'PUBLISHED', 'templates/contract/lease-v1.html', repeat('a', 64), now())"
NEW_DOCUMENT="insert into contract_document (contract_id, contract_template_id, terms_snapshot, status, pdf_media_id, pdf_sha256, rendered_at, render_job_token, failure_code, failed_at)
  select (select id from contract where token = '$ENDED_CONTRACT'), (select id from contract_template limit 1)"
MEDIA="(select id from media_file order by id limit 1)"
FULL_SNAPSHOT="'{\"version\": 1, \"contractToken\": \"qa\", \"client\": {}, \"driver\": {}, \"vehicle\": {}, \"credentials\": [], \"items\": [], \"terms\": {}, \"proposal\": {}, \"consent\": {}, \"generatedAt\": \"2027-01-10T15:20:01Z\"}'"
check_sql_accepted D8 "a READY document with every snapshot key, PDF, hash and rendered_at" \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'READY', $MEDIA, repeat('a', 64), now(), 'jobtokenqa01', null, null"
check_sql_accepted D8b "a PENDING document without PDF or failure" \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'PENDING', null, null, null, 'jobtokenqa02', null, null"
check_sql_accepted D8c "a FAILED document with failure_code and failed_at" \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'FAILED', null, null, null, 'jobtokenqa03', 'RENDER_FAILED', now()"
check_sql_rejected D9 "a snapshot without the consent" contract_document_terms_snapshot_check \
  "$NEW_DOCUMENT, '{\"version\": 1, \"client\": {}, \"driver\": {}, \"vehicle\": {}, \"credentials\": [], \"items\": [], \"terms\": {}, \"proposal\": {}, \"generatedAt\": \"2027-01-10T15:20:01Z\"}', 'PENDING', null, null, null, 'jobtokenqa04', null, null"
check_sql_rejected D10 "a PDF hash that is not 64 hex characters" contract_document_pdf_sha256_check \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'READY', $MEDIA, repeat('a', 63) || 'Z', now(), 'jobtokenqa05', null, null"
check_sql_rejected D11 "two documents for one contract" contract_document_contract_key \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'PENDING', null, null, null, 'jobtokenqa06', null, null; $NEW_DOCUMENT, $FULL_SNAPSHOT, 'PENDING', null, null, null, 'jobtokenqa07', null, null"
check_sql_rejected D12 "a document pointing to a missing file" contract_document_pdf_media_id_fkey \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'READY', 999999, repeat('a', 64), now(), 'jobtokenqa08', null, null"
check_sql_rejected D13 "a READY document without pdf_media_id" contract_document_ready_check \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'READY', null, repeat('a', 64), now(), 'jobtokenqa09', null, null"
check_sql_rejected D14 "a READY document without rendered_at" contract_document_ready_check \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'READY', $MEDIA, repeat('a', 64), null, 'jobtokenqa10', null, null"
check_sql_rejected D15 "a PENDING document with a PDF" contract_document_ready_check \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'PENDING', $MEDIA, null, null, 'jobtokenqa11', null, null"
check_sql_rejected D16 "a FAILED document without failure_code" contract_document_failed_check \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'FAILED', null, null, null, 'jobtokenqa12', null, now()"
check_sql_rejected D17 "a status outside the enum" contract_document_status_check \
  "$NEW_DOCUMENT, $FULL_SNAPSHOT, 'SIGNED', null, null, null, 'jobtokenqa13', null, null"

table "PR 4 — school transport credentials on sending and accepting"
DRIVER_SR=/api/drivers/me/service-requests
PROPOSALS_OF_DRIVER=/api/drivers/me/proposals
G_REQUEST=$(sql "select r.token from service_request r join client_driver l on l.id = r.client_driver_id
                 join driver d on d.id = l.driver_id join users u on u.id = d.user_id
                 where u.email = 'gustavo.santos@seed.vanep.com.br' order by r.id limit 1")
G_DRIVER_ID=$(sql "select d.id from driver d join users u on u.id = d.user_id where u.email = 'gustavo.santos@seed.vanep.com.br'")
G_VAN_ID=$(sql "select id from vehicle where driver_id = $G_DRIVER_ID and deleted_at is null order by id limit 1")
G_VAN=$(sql "select token from vehicle where id = $G_VAN_ID")
request GET "$DRIVER_SR/$G_REQUEST/proposals" "$GUSTAVO"
SEND_BODY=$(jq -c --arg v "$G_VAN" 'map(select(.status == "SENT"))[0]
  | {startsOn, endsOn, totalAmount, installments, dueDay, enrollmentFee, adjustmentPolicy,
     cancellationPolicy, vehicleToken: $v,
     items: [.items[] | {dependentToken, slots: [.slots[] | .pickupTime |= .[0:5]]}]}' <<<"$RESP_BODY")
proposals_of_request() {
  sql "select count(*) from proposal p join service_request r on r.id = p.service_request_id where r.token = '$G_REQUEST'"
}
PROPOSALS_BEFORE=$(proposals_of_request)
REQUEST_STATUS_BEFORE=$(sql "select status from service_request where token = '$G_REQUEST'")
van_document() {
  echo "vehicle_document where vehicle_id = $G_VAN_ID and document_type = '$1' and superseded_at is null and deleted_at is null"
}
driver_document() {
  echo "driver_document where driver_id = $G_DRIVER_ID and document_type = '$1' and superseded_at is null and deleted_at is null"
}
expect_refused() {
  local id=$1 scenario=$2 failed=$3
  request POST "$DRIVER_SR/$G_REQUEST/proposals" "$GUSTAVO" "$SEND_BODY"
  expect "$id" "$scenario" 422 \
    ".code == \"proposal.credentials.invalid\" and .failedCredentials == $failed"
  check "$id.1" "nothing was written" "$PROPOSALS_BEFORE|$REQUEST_STATUS_BEFORE" \
    "$(proposals_of_request)|$(sql "select status from service_request where token = '$G_REQUEST'")"
}
sql "update vehicle_document set status = 'PENDING' where id = (select id from $(van_document VEHICLE_INSPECTION))" >/dev/null
expect_refused K1 "the offered van's inspection is pending without its file: still the driver's move" '["VEHICLE_INSPECTION"]'
sql "update vehicle_document set status = 'REJECTED', rejection_reason_code = 'ILLEGIBLE' where id = (select id from $(van_document VEHICLE_INSPECTION))" >/dev/null
expect_refused K2 "the offered van's inspection was rejected" '["VEHICLE_INSPECTION"]'
sql "update vehicle_document set status = 'APPROVED', rejection_reason_code = null, expires_at = (now() at time zone 'America/Sao_Paulo')::date - 1 where id = (select id from $(van_document VEHICLE_INSPECTION))" >/dev/null
expect_refused K3 "the offered van's inspection expired yesterday" '["VEHICLE_INSPECTION"]'
sql "update vehicle_document set expires_at = (now() at time zone 'America/Sao_Paulo')::date where id = (select id from $(van_document VEHICLE_INSPECTION))" >/dev/null
request POST "$DRIVER_SR/$G_REQUEST/proposals" "$GUSTAVO" "$SEND_BODY"
expect K4 "an inspection valid until today still counts" 201 '.status == "SENT" and .version == 2'
sql "update vehicle_document set expires_at = (now() at time zone 'America/Sao_Paulo')::date + 180 where id = (select id from $(van_document VEHICLE_INSPECTION))" >/dev/null
PROPOSALS_BEFORE=$(proposals_of_request)
REQUEST_STATUS_BEFORE=$(sql "select status from service_request where token = '$G_REQUEST'")
CRLV_ID=$(sql "select id from $(van_document CRLV)")
sql "update vehicle_document set deleted_at = now() where id = $CRLV_ID" >/dev/null
expect_refused K5 "the van's registration is missing" '["VEHICLE_REGISTRATION"]'
sql "update vehicle_document set deleted_at = null where id = $CRLV_ID" >/dev/null
sql "update driver_document set expires_at = (now() at time zone 'America/Sao_Paulo')::date - 1 where id = (select id from $(driver_document SCHOOL_DRIVER_COURSE))" >/dev/null
expect_refused K6 "the driver's school transport course expired: any van is refused" '["SCHOOL_DRIVER_COURSE"]'
sql "update driver_document set expires_at = (now() at time zone 'America/Sao_Paulo')::date + 365 where id = (select id from $(driver_document SCHOOL_DRIVER_COURSE))" >/dev/null
sql "update driver_cnh set status = 'PENDING' where driver_id = $G_DRIVER_ID and superseded_at is null" >/dev/null
expect_refused K7 "the driver's license is pending without its file" '["DRIVER_LICENSE"]'
sql "update driver_cnh set status = 'APPROVED' where driver_id = $G_DRIVER_ID and superseded_at is null" >/dev/null
MUNICIPAL_ID=$(sql "select id from $(driver_document MUNICIPAL_AUTHORIZATION)")
sql "update driver_document set deleted_at = now() where id = $MUNICIPAL_ID" >/dev/null
sql "delete from vehicle where token = 'qagustavovan000000000001'" >/dev/null
OTHER_VAN_ID=$(sql "insert into vehicle (token, driver_id, plate, brand, model, manufacture_year, color, capacity, is_active)
                    values ('qagustavovan000000000001', $G_DRIVER_ID, 'QAG4H56', 'Fiat', 'Ducato', 2021, 'Prata', 16, true)
                    returning id")
SEND_OTHER=$(jq -c '.vehicleToken = "qagustavovan000000000001"' <<<"$SEND_BODY")
request POST "$DRIVER_SR/$G_REQUEST/proposals" "$GUSTAVO" "$SEND_OTHER"
expect K8 "another van of the same driver without documents is refused with the van's requirements" 422 \
  '.failedCredentials == ["VEHICLE_REGISTRATION", "VEHICLE_INSPECTION", "SCHOOL_VEHICLE_AUTHORIZATION"]'
request POST "$DRIVER_SR/$G_REQUEST/proposals" "$GUSTAVO" "$SEND_BODY"
expect K9 "the documented van goes out even without the optional municipal authorization" 201 '.version == 3'
sql "update driver_document set deleted_at = null where id = $MUNICIPAL_ID" >/dev/null
G_USER_ID=$(sql "select user_id from driver where id = $G_DRIVER_ID")
G_ADDRESS_ID=$(sql "select coalesce(address_id::text, '') from users where id = $G_USER_ID")
check K13 "the seed gives the driver a personal address" true "$([[ -n $G_ADDRESS_ID ]] && echo true || echo false)"
PROPOSALS_BEFORE=$(proposals_of_request)
REQUEST_STATUS_BEFORE=$(sql "select status from service_request where token = '$G_REQUEST'")
sql "update users set address_id = null where id = $G_USER_ID" >/dev/null
request POST "$DRIVER_SR/$G_REQUEST/proposals" "$GUSTAVO" "$SEND_BODY"
expect K14 "a driver without personal address is refused" 422 '.code == "proposal.driver_address_required" and .detail != null'
check K14.1 "nothing was written" "$PROPOSALS_BEFORE|$REQUEST_STATUS_BEFORE" \
  "$(proposals_of_request)|$(sql "select status from service_request where token = '$G_REQUEST'")"
sql "update users set address_id = $G_ADDRESS_ID where id = $G_USER_ID" >/dev/null
request POST "$DRIVER_SR/$G_REQUEST/proposals" "" "$SEND_BODY"
expect K10 "sending without a token" 401
request POST "$DRIVER_SR/$G_REQUEST/proposals" "$ANA" "$SEND_BODY"
expect K11 "a client cannot send" 403
G_PROPOSAL=$(sql "select p.token from proposal p join service_request r on r.id = p.service_request_id
                  where r.token = '$G_REQUEST' and p.status = 'SENT'")
sql "update vehicle_document set expires_at = (now() at time zone 'America/Sao_Paulo')::date - 1 where id = (select id from $(van_document VEHICLE_INSPECTION))" >/dev/null
request POST "/api/clients/me/proposals/$G_PROPOSAL/accept" "$ANA" '{"childDataConsent": true}'
expect K12 "accepting after the inspection expired waits for the driver" 409 \
  '.code == "proposal.accept.driver_pending" and .detail != null'
check K12.1 "the proposal is still SENT and the request ANSWERED" "SENT|ANSWERED" \
  "$(sql "select p.status || '|' || r.status from proposal p join service_request r on r.id = p.service_request_id where p.token = '$G_PROPOSAL'")"
sql "update vehicle_document set expires_at = (now() at time zone 'America/Sao_Paulo')::date + 180 where id = (select id from $(van_document VEHICLE_INSPECTION))" >/dev/null
sql "update users set address_id = null where id = $G_USER_ID" >/dev/null
request POST "/api/clients/me/proposals/$G_PROPOSAL/accept" "$ANA" '{"childDataConsent": true}'
expect K15 "accepting after the driver cleared the personal address is stale" 409 '.detail != null'
check K15.1 "the proposal is still SENT" SENT "$(sql "select status from proposal where token = '$G_PROPOSAL'")"
sql "update users set address_id = $G_ADDRESS_ID where id = $G_USER_ID" >/dev/null
sql "delete from vehicle where id = $OTHER_VAN_ID" >/dev/null

REVIEW_VAN_ID=$(sql "select id from vehicle where plate = 'VAN2B35'")
REVIEW_VAN=$(sql "select token from vehicle where id = $REVIEW_VAN_ID")
REVIEW_DOC=$(sql "select token from vehicle_document where vehicle_id = $REVIEW_VAN_ID and document_type = 'VEHICLE_INSPECTION' and superseded_at is null and deleted_at is null")
check K16 "the seed gives the second van an inspection awaiting review, with its file" "PENDING|true" \
  "$(sql "select status || '|' || (file_media_id is not null) from vehicle_document where token = '$REVIEW_DOC'")"
SEND_REVIEW=$(jq -c --arg v "$REVIEW_VAN" '.vehicleToken = $v' <<<"$SEND_BODY")
request POST "$DRIVER_SR/$G_REQUEST/proposals" "$GUSTAVO" "$SEND_REVIEW"
expect K17 "a van whose inspection awaits review goes out, listing what holds the accept" 201 \
  '.status == "SENT" and .awaitingCredentials == true and .pendingCredentials == [{"requirement": "VEHICLE_INSPECTION", "inReview": true}]'
R_PROPOSAL=$(jq -r .token <<<"$RESP_BODY")
list_summary() {
  request GET "$1?size=100" "$2"
  RESP_BODY=$(jq -c --arg r "$G_REQUEST" '.content[] | select(.token == $r) | .currentProposal' <<<"$RESP_BODY")
}
list_summary "$DRIVER_SR" "$GUSTAVO"
expect K17.1 "the driver's list says what holds the proposal back" 200 \
  '.token == "'"$R_PROPOSAL"'" and .awaitingCredentials == true and .pendingCredentials == [{"requirement": "VEHICLE_INSPECTION", "inReview": true}]'
list_summary /api/clients/me/service-requests "$ANA"
expect K18.1 "the client's list says only that the accept waits" 200 \
  '.token == "'"$R_PROPOSAL"'" and .awaitingCredentials == true and .pendingCredentials == null'
request GET "/api/clients/me/proposals/$R_PROPOSAL" "$ANA"
expect K18 "the client sees the accept held back without learning which credential" 200 \
  '.awaitingCredentials == true and .pendingCredentials == null'
request POST "/api/clients/me/proposals/$R_PROPOSAL/accept" "$ANA" '{"childDataConsent": true}'
expect K19 "accepting while the inspection awaits review waits for the driver" 409 \
  '.code == "proposal.accept.driver_pending"'
check K19.1 "the proposal is still SENT and the request ANSWERED" "SENT|ANSWERED" \
  "$(sql "select p.status || '|' || r.status from proposal p join service_request r on r.id = p.service_request_id where p.token = '$R_PROPOSAL'")"
review_inspection() {
  request GET "/api/vehicle-documents/$REVIEW_DOC" "$ADMIN"
  request PUT "/api/vehicle-documents/$REVIEW_DOC/status" "$ADMIN" \
    "$(jq -c --argjson v "$(jq .version <<<"$RESP_BODY")" '. + {version: $v}' <<<"$1")"
}
review_inspection '{"status": "REJECTED", "rejectionReasonCode": "ILLEGIBLE", "rejectionReason": "Foto desfocada"}'
expect K20 "the admin rejects the inspection" 200 '.status == "REJECTED"'
request GET "$PROPOSALS_OF_DRIVER/$R_PROPOSAL" "$GUSTAVO"
expect K21 "the driver sees the open proposal now waiting on the driver" 200 \
  '.status == "SENT" and .pendingCredentials == [{"requirement": "VEHICLE_INSPECTION", "inReview": false}]'
list_summary "$DRIVER_SR" "$GUSTAVO"
expect K21.1 "the driver's list shows the inspection is now the driver's to resend" 200 \
  '.pendingCredentials == [{"requirement": "VEHICLE_INSPECTION", "inReview": false}]'
request GET "/api/clients/me/proposals/$R_PROPOSAL" "$ANA"
expect K22 "the client still sees only that the accept is held back" 200 \
  '.status == "SENT" and .awaitingCredentials == true and .pendingCredentials == null'
request POST "$DRIVER_SR/$G_REQUEST/proposals" "$GUSTAVO" "$SEND_REVIEW"
expect K23 "with the inspection rejected the van cannot go out in a new version" 422 \
  '.code == "proposal.credentials.invalid" and .failedCredentials == ["VEHICLE_INSPECTION"]'
sql "update vehicle_document set status = 'PENDING', rejection_reason_code = null, rejection_reason = null, reviewed_by = null, reviewed_at = null, review_method = null where token = '$REVIEW_DOC'" >/dev/null
review_inspection "{\"status\": \"APPROVED\", \"reviewMethod\": \"MANUAL\", \"documentNumber\": \"VIST-VAN2B35\", \"expiresAt\": \"$(date -v+180d +%F)\"}"
expect K24 "the admin approves the resent inspection" 200 '.status == "APPROVED"'
request GET "/api/clients/me/proposals/$R_PROPOSAL" "$ANA"
expect K25 "the client can accept the same proposal once the review clears it" 200 \
  '.status == "SENT" and .awaitingCredentials == false'
request GET "$PROPOSALS_OF_DRIVER/$R_PROPOSAL" "$GUSTAVO"
expect K26 "nothing holds the driver's proposal back" 200 '.awaitingCredentials == false and .pendingCredentials == []'
list_summary "$DRIVER_SR" "$GUSTAVO"
expect K26.1 "nor the driver's list" 200 '.awaitingCredentials == false and .pendingCredentials == []'
sql "update vehicle_document set status = 'PENDING', document_number = null, expires_at = null, reviewed_by = null, reviewed_at = null, review_method = null where token = '$REVIEW_DOC'" >/dev/null
request POST "$DRIVER_SR/$G_REQUEST/proposals" "$GUSTAVO" "$SEND_BODY"
expect K27 "a new version with the first van leaves the request as the next sections expect" 201 '.awaitingCredentials == false'

echo
echo "PASSED: $PASSED"
