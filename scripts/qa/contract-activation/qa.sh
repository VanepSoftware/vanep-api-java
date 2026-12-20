#!/usr/bin/env bash
# Manual QA for VAN-33 contract-activation (constitution rule 55), covering PR 1 through PR 6:
#   - V94 Flyway migration, CHECK constraints, and seeders
#   - PR 1: slot collision by period (allows non-overlapping renewals)
#   - PR 2: 422 service_request.item.slot_taken + takenSlots at send time (without creating link),
#     and contractedSlots on GET /api/clients/me/contract-readiness
#   - PR 3: RETIRE_COMPETING_NEGOTIATIONS job retiring open requests and cancelling competing contracts
#   - PR 4: automatic activation/ending sweep and 422 contract.activation.before_start on admin PATCH
#   - PR 5: GET /api/drivers/me/students including upcoming SIGNED contracts with startsOn (no duplicate merged)
#   - PR 6: SERVICE_REQUEST_WITHDRAWN, CONTRACT_CANCELLED (CONTRACTED_ELSEWHERE), and CONTRACT_STARTED
# Runs against a live API backed by a THROWAWAY Postgres 17 container (local-env.sh start).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BASE_URL="${BASE_URL:-http://localhost:8085}"
QA_DB_CONTAINER="${QA_DB_CONTAINER:-vanep-van33-qa-db}"
# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"

CLIENT_SR=/api/clients/me/service-requests
DRIVER_SR=/api/drivers/me/service-requests
STUDENTS=/api/drivers/me/students
PASSENGERS=/api/drivers/me/unlinked-passengers

cleanup() {
  rm -f "$BODY_FILE"
}
trap cleanup EXIT

wait_for() {
  local query=$1 timeout=${2:-20}
  for _ in $(seq 1 "$timeout"); do
    if [[ $(sql "$query") == t ]]; then
      return 0
    fi
    sleep 1
  done
  return 1
}

ADMIN=$(login "$ADMIN_EMAIL")
ANA=$(login ana.souza@seed.vanep.com.br)
FABIO=$(login fabio.teixeira@seed.vanep.com.br)
GUSTAVO=$(login gustavo.santos@seed.vanep.com.br)
HELENA=$(login helena.costa@seed.vanep.com.br)
BRUNO=$(login bruno.lima@seed.vanep.com.br)

FABIO_DRIVER=$(sql "select d.token from driver d join users u on u.id = d.user_id where u.email = 'fabio.teixeira@seed.vanep.com.br'")
GUSTAVO_DRIVER=$(sql "select d.token from driver d join users u on u.id = d.user_id where u.email = 'gustavo.santos@seed.vanep.com.br'")
HELENA_DRIVER=$(sql "select d.token from driver d join users u on u.id = d.user_id where u.email = 'helena.costa@seed.vanep.com.br'")

FABIO_VAN=$(sql "select v.token from vehicle v join driver d on d.id = v.driver_id where d.token = '$FABIO_DRIVER' and v.is_active and v.deleted_at is null order by v.id limit 1")
GUSTAVO_VAN=$(sql "select v.token from vehicle v join driver d on d.id = v.driver_id where d.token = '$GUSTAVO_DRIVER' and v.is_active and v.deleted_at is null order by v.id limit 1")
HELENA_VAN=$(sql "select v.token from vehicle v join driver d on d.id = v.driver_id where d.token = '$HELENA_DRIVER' and v.is_active and v.deleted_at is null order by v.id limit 1")

SCHOOL=$(sql "select token from school where deleted_at is null order by id limit 1")
CITY=$(sql "select c.token from school s join city c on c.id = s.city_id where s.token = '$SCHOOL'")

# Helper to give a seeded client a phone and their own personal address row (required for requests/contracts).
prepare_client() {
  local email=$1 phone=$2
  sql "update users set phone = coalesce(phone, '$phone') where email = '$email'" >/dev/null
  sql "with inserted as (
         insert into address (token, city_id, zip_code, street, number, neighborhood)
         select substr(md5(random()::text || clock_timestamp()::text), 1, 24),
                a.city_id, a.zip_code, a.street, a.number, a.neighborhood
         from users u join address a on a.id = u.address_id
         where u.email = 'ana.souza@seed.vanep.com.br'
         returning id
       )
       update users set address_id = (select id from inserted)
       where email = '$email' and address_id is null" >/dev/null
}

prepare_client bruno.lima@seed.vanep.com.br 11987650011

TODAY=$(sql "select (now() at time zone 'America/Sao_Paulo')::date")
YESTERDAY=$(sql "select ((now() at time zone 'America/Sao_Paulo')::date - interval '1 day')::date")
START_FUTURE=$(sql "select ((now() at time zone 'America/Sao_Paulo')::date + interval '30 days')::date")
END_FUTURE=$(sql "select ((now() at time zone 'America/Sao_Paulo')::date + interval '210 days')::date")
START_OVERLAP=$(sql "select ((now() at time zone 'America/Sao_Paulo')::date + interval '40 days')::date")
START_RENEWAL=$(sql "select ((now() at time zone 'America/Sao_Paulo')::date + interval '211 days')::date")
END_RENEWAL=$(sql "select ((now() at time zone 'America/Sao_Paulo')::date + interval '390 days')::date")
END_TODAY=$(sql "select ((now() at time zone 'America/Sao_Paulo')::date + interval '180 days')::date")

create_ready_dependent() {
  local client_jwt=$1 name=$2
  request POST /api/dependent "$client_jwt" \
    "$(jq -nc --arg n "$name" --arg s "$SCHOOL" --arg c "$CITY" '{name: $n, birthDate: "2017-05-10", schoolToken: $s,
      address: {cityToken: $c, street: "Rua QA Ativacao", zipCode: "01001000", number: "100"}}')"
  [[ $RESP_STATUS == 201 ]] || { echo "SETUP FAIL | create dependent $name | HTTP $RESP_STATUS $RESP_BODY" >&2; exit 1; }
  local dep
  dep=$(jq -r .token <<<"$RESP_BODY")
  request PUT "/api/dependent/$dep/school-days" "$client_jwt" \
    '{"days":[{"weekday":"MONDAY","schoolShift":"MORNING"},{"weekday":"TUESDAY","schoolShift":"MORNING"},{"weekday":"WEDNESDAY","schoolShift":"MORNING"},{"weekday":"THURSDAY","schoolShift":"MORNING"},{"weekday":"FRIDAY","schoolShift":"MORNING"}]}'
  [[ $RESP_STATUS == 200 ]] || { echo "SETUP FAIL | school-days $name | HTTP $RESP_STATUS $RESP_BODY" >&2; exit 1; }
  echo "$dep"
}

sr_body() {
  local driver_token=$1 start_date=$2 dep_token=$3 outbound=$4 ret=$5
  jq -nc --arg d "$driver_token" --arg s "$start_date" --arg dep "$dep_token" \
    --argjson out "$outbound" --argjson ret "$ret" \
    '{driverToken: $d, desiredStartDate: $s, items: [{dependentToken: $dep, days: [{weekday: "MONDAY", needsOutbound: $out, needsReturn: $ret}]}]}'
}

proposal_body() {
  local van_token=$1 starts=$2 ends=$3 dep_token=$4 leg=$5
  local shift="MORNING"
  local time="06:40"
  if [[ $leg == "RETURN" ]]; then shift="AFTERNOON"; time="12:15"; fi
  jq -nc --arg v "$van_token" --arg s "$starts" --arg e "$ends" --arg dep "$dep_token" \
    --arg l "$leg" --arg sh "$shift" --arg t "$time" \
    '{startsOn: $s, endsOn: $e, totalAmount: 3600.00, installments: 6, dueDay: 5,
      adjustmentPolicy: "NONE", cancellationPolicy: "NOTICE_30_DAYS", vehicleToken: $v,
      items: [{dependentToken: $dep, slots: [{weekday: "MONDAY", leg: $l, shift: $sh, pickupTime: $t}]}]}'
}

wait_pdf_ready() {
  local contract_token=$1
  wait_for "select exists(select 1 from contract_document cd join contract c on c.id = cd.contract_id where c.token = '$contract_token' and cd.status = 'READY')" 30 ||
    fail "PDF ready for $contract_token" "READY" "$(sql "select cd.status from contract_document cd join contract c on c.id = cd.contract_id where c.token = '$contract_token'")"
}

accept_and_sign() {
  local client_jwt=$1 driver_jwt=$2 van_token=$3 req_token=$4 starts=$5 ends=$6 dep_token=$7 leg=$8
  request POST "$DRIVER_SR/$req_token/proposals" "$driver_jwt" "$(proposal_body "$van_token" "$starts" "$ends" "$dep_token" "$leg")"
  [[ $RESP_STATUS == 201 ]] || { echo "SETUP FAIL | proposal | HTTP $RESP_STATUS $RESP_BODY" >&2; exit 1; }
  local prop
  prop=$(jq -r .token <<<"$RESP_BODY")
  request POST "/api/clients/me/proposals/$prop/accept" "$client_jwt" "$CONSENT"
  [[ $RESP_STATUS == 200 ]] || { echo "SETUP FAIL | accept | HTTP $RESP_STATUS $RESP_BODY" >&2; exit 1; }
  local contract
  contract=$(jq -r .contractToken <<<"$RESP_BODY")
  wait_pdf_ready "$contract"
  request PATCH "/api/contracts/$contract" "$ADMIN" '{"status":"SIGNED"}'
  [[ $RESP_STATUS == 200 ]] || { echo "SETUP FAIL | sign $contract | HTTP $RESP_STATUS $RESP_BODY" >&2; exit 1; }
  echo "$contract"
}

table "Migration V94 and Seeder"
check M1 "V94 applied by Flyway" "94" "$(sql "select version from flyway_schema_history where version = '94'")"
check_sql_rejected M2 "withdrawal_reason rejects unknown value" "service_request_withdrawal_reason_check" \
  "update service_request set status = 'WITHDRAWN', withdrawal_reason = 'OTHER' where id = (select id from service_request limit 1)"
check_sql_rejected M3 "withdrawal_reason rejected when status is OPEN" "service_request_withdrawal_reason_status_check" \
  "update service_request set status = 'OPEN', withdrawal_reason = 'CONTRACTED_ELSEWHERE' where id = (select id from service_request limit 1)"
check_sql_rejected M4 "contract_document cancel_reason rejects invalid value" "contract_document_cancel_reason_check" \
  "update contract_document set cancelled_at = now(), cancel_reason = 'INVALID_REASON' where id = (select id from contract_document limit 1)"
check_sql_accepted M5 "contract_document cancel_reason accepts CONTRACTED_ELSEWHERE" \
  "update contract_document set cancelled_at = now(), cancel_reason = 'CONTRACTED_ELSEWHERE' where id = (select id from contract_document limit 1)"
check M6 "seeded ACTIVE contract starts today and seeded WITHDRAWN(CONTRACTED_ELSEWHERE) exists" "t" \
  "$(sql "select (exists(select 1 from contract where status = 'ACTIVE' and starts_on = '$TODAY') and exists(select 1 from service_request where status = 'WITHDRAWN' and withdrawal_reason = 'CONTRACTED_ELSEWHERE'))")"

table "PR 1 and PR 2 — Slot by period and send-time slot check"
DEP_SLOT=$(create_ready_dependent "$BRUNO" "Davi Lima")
request POST "$CLIENT_SR" "$BRUNO" "$(sr_body "$FABIO_DRIVER" "$START_FUTURE" "$DEP_SLOT" true false)"
expect S1 "Bruno sends initial request to Fabio" 201
REQ_FABIO=$(jq -r .token <<<"$RESP_BODY")
CONTRACT_FABIO=$(accept_and_sign "$BRUNO" "$FABIO" "$FABIO_VAN" "$REQ_FABIO" "$START_FUTURE" "$END_FUTURE" "$DEP_SLOT" OUTBOUND)

LINKS_BEFORE=$(count client_driver)
REQS_BEFORE=$(count service_request)
request POST "$CLIENT_SR" "$BRUNO" "$(sr_body "$GUSTAVO_DRIVER" "$START_OVERLAP" "$DEP_SLOT" true false)"
expect S2 "overlapping request refused with 422 service_request.item.slot_taken and takenSlots" 422 \
  ".code == \"service_request.item.slot_taken\" and (.takenSlots | length) == 1 and .takenSlots[0].dependentToken == \"$DEP_SLOT\" and .takenSlots[0].weekday == \"MONDAY\" and .takenSlots[0].leg == \"OUTBOUND\""
check S2b "refused request creates no link" "$LINKS_BEFORE" "$(count client_driver)"
check S2c "refused request creates no service_request" "$REQS_BEFORE" "$(count service_request)"

request POST "$CLIENT_SR" "$BRUNO" "$(sr_body "$GUSTAVO_DRIVER" "$START_OVERLAP" "$DEP_SLOT" false true)"
expect S3 "other leg (RETURN) in same period is allowed" 201

request POST "$CLIENT_SR" "$BRUNO" "$(sr_body "$HELENA_DRIVER" "$START_RENEWAL" "$DEP_SLOT" true false)"
expect S4 "non-overlapping renewal (endsOn + 1) is allowed" 201
REQ_RENEWAL=$(jq -r .token <<<"$RESP_BODY")
CONTRACT_RENEWAL=$(accept_and_sign "$BRUNO" "$HELENA" "$HELENA_VAN" "$REQ_RENEWAL" "$START_RENEWAL" "$END_RENEWAL" "$DEP_SLOT" OUTBOUND)
check S4b "renewal contract signed without collision" "SIGNED" "$(sql "select status from contract where token = '$CONTRACT_RENEWAL'")"

request GET "/api/clients/me/contract-readiness?dependentTokens=$DEP_SLOT" "$BRUNO"
expect S4c "readiness lists both contracted Monday outbound slots with their end" 200 \
  "(.contractedSlots | length) == 2 and all(.contractedSlots[]; .dependentToken == \"$DEP_SLOT\" and .weekday == \"MONDAY\" and .leg == \"OUTBOUND\") and ([.contractedSlots[].endsOn] | sort) == ([\"$END_FUTURE\", \"$END_RENEWAL\"] | sort) and all(.contractedSlots[]; has(\"driverName\") | not)"

request POST "$CLIENT_SR" "" "$(sr_body "$GUSTAVO_DRIVER" "$START_OVERLAP" "$DEP_SLOT" true false)"
expect S5 "unauthenticated send refused" 401
request POST "$CLIENT_SR" "$FABIO" "$(sr_body "$GUSTAVO_DRIVER" "$START_OVERLAP" "$DEP_SLOT" true false)"
expect S6 "driver calling client request endpoint refused" 403

table "PR 3 and PR 6 — Competing retirement and notifications"
CARLA=$(login carla.nunes@seed.vanep.com.br)
prepare_client carla.nunes@seed.vanep.com.br 11987650012
DEP_COMP=$(create_ready_dependent "$CARLA" "Sofia Nunes")

request POST "$CLIENT_SR" "$CARLA" "$(sr_body "$GUSTAVO_DRIVER" "$START_FUTURE" "$DEP_COMP" true false)"
expect R1a "Carla sends open request to Gustavo" 201
REQ_GUSTAVO_COMP=$(jq -r .token <<<"$RESP_BODY")

request POST "$CLIENT_SR" "$CARLA" "$(sr_body "$HELENA_DRIVER" "$START_FUTURE" "$DEP_COMP" true false)"
expect R1b "Carla sends request to Helena" 201
REQ_HELENA_COMP=$(jq -r .token <<<"$RESP_BODY")
request POST "$DRIVER_SR/$REQ_HELENA_COMP/proposals" "$HELENA" "$(proposal_body "$HELENA_VAN" "$START_FUTURE" "$END_FUTURE" "$DEP_COMP" OUTBOUND)"
[[ $RESP_STATUS == 201 ]] || fail "R1c proposal Helena" 201 "$RESP_STATUS"
PROP_HELENA=$(jq -r .token <<<"$RESP_BODY")
request POST "/api/clients/me/proposals/$PROP_HELENA/accept" "$CARLA" "$CONSENT"
[[ $RESP_STATUS == 200 ]] || fail "R1d accept Helena" 200 "$RESP_STATUS"
CONTRACT_HELENA_COMP=$(jq -r .contractToken <<<"$RESP_BODY")
wait_pdf_ready "$CONTRACT_HELENA_COMP"

request POST "$CLIENT_SR" "$CARLA" "$(sr_body "$FABIO_DRIVER" "$START_FUTURE" "$DEP_COMP" true false)"
expect R1e "Carla sends request to Fabio (winner)" 201
REQ_FABIO_WIN=$(jq -r .token <<<"$RESP_BODY")
CONTRACT_FABIO_WIN=$(accept_and_sign "$CARLA" "$FABIO" "$FABIO_VAN" "$REQ_FABIO_WIN" "$START_FUTURE" "$END_FUTURE" "$DEP_COMP" OUTBOUND)

wait_for "select exists(select 1 from service_request where token = '$REQ_GUSTAVO_COMP' and status = 'WITHDRAWN' and withdrawal_reason = 'CONTRACTED_ELSEWHERE')" 25 ||
  fail "R2 Gustavo request retired" "WITHDRAWN(CONTRACTED_ELSEWHERE)" "$(sql "select status || ':' || coalesce(withdrawal_reason,'null') from service_request where token = '$REQ_GUSTAVO_COMP'")"
pass R2 "worker retired Gustavo's competing open request" "WITHDRAWN / CONTRACTED_ELSEWHERE"

request GET "$DRIVER_SR/$REQ_GUSTAVO_COMP" "$GUSTAVO"
expect R2b "driver view exposes withdrawalReason=CONTRACTED_ELSEWHERE" 200 '.status == "WITHDRAWN" and .withdrawalReason == "CONTRACTED_ELSEWHERE"'
request GET "$CLIENT_SR/$REQ_GUSTAVO_COMP" "$CARLA"
expect R2c "client view exposes withdrawalReason=CONTRACTED_ELSEWHERE" 200 '.status == "WITHDRAWN" and .withdrawalReason == "CONTRACTED_ELSEWHERE"'

wait_for "select exists(select 1 from contract where token = '$CONTRACT_HELENA_COMP' and status = 'CANCELLED')" 25 ||
  fail "R3 Helena competing contract cancelled" "CANCELLED" "$(sql "select status from contract where token = '$CONTRACT_HELENA_COMP'")"
check R3 "Helena's competing contract cancelled with CONTRACTED_ELSEWHERE" "CONTRACTED_ELSEWHERE" \
  "$(sql "select cd.cancel_reason from contract_document cd join contract c on c.id = cd.contract_id where c.token = '$CONTRACT_HELENA_COMP'")"

request GET "/api/notifications?size=20" "$GUSTAVO"
expect R4 "Gustavo received SERVICE_REQUEST_WITHDRAWN without winner name and with deeplink" 200 \
  "[.content[] | select(.type == \"SERVICE_REQUEST_WITHDRAWN\" and .data.serviceRequestToken == \"$REQ_GUSTAVO_COMP\" and (.body | contains(\"contratou outro motorista\")) and (.body | contains(\"Fabio\") | not) and (.data.deeplink | endswith(\"/deeplink/solicitacoes/$REQ_GUSTAVO_COMP\")))] | length == 1"

request GET "/api/notifications?size=20" "$HELENA"
expect R5 "Helena received CONTRACT_CANCELLED with CONTRACTED_ELSEWHERE reason" 200 \
  "[.content[] | select(.type == \"CONTRACT_CANCELLED\" and .data.contractToken == \"$CONTRACT_HELENA_COMP\" and (.body | contains(\"a família contratou outro motorista\")))] | length == 1"

request GET "/api/notifications?size=20" "$CARLA"
expect R6 "Carla received neither SERVICE_REQUEST_WITHDRAWN nor CONTRACT_CANCELLED for competing contract" 200 \
  "[.content[] | select(.type == \"SERVICE_REQUEST_WITHDRAWN\" or (.type == \"CONTRACT_CANCELLED\" and .data.contractToken == \"$CONTRACT_HELENA_COMP\"))] | length == 0"

# Manual client withdraw leaves withdrawalReason null and sends no SERVICE_REQUEST_WITHDRAWN.
DEP_MANUAL=$(create_ready_dependent "$CARLA" "Enzo Nunes")
request POST "$CLIENT_SR" "$CARLA" "$(sr_body "$GUSTAVO_DRIVER" "$START_FUTURE" "$DEP_MANUAL" true false)"
[[ $RESP_STATUS == 201 ]] || fail "R7a manual request" 201 "$RESP_STATUS"
REQ_MANUAL=$(jq -r .token <<<"$RESP_BODY")
request POST "$CLIENT_SR/$REQ_MANUAL/withdraw" "$CARLA"
expect R7 "manual client withdraw succeeds with withdrawalReason null" 200 '.status == "WITHDRAWN" and .withdrawalReason == null'
request GET "/api/notifications?size=30" "$GUSTAVO"
expect R7b "manual withdraw sends no SERVICE_REQUEST_WITHDRAWN" 200 \
  "[.content[] | select(.type == \"SERVICE_REQUEST_WITHDRAWN\" and .data.serviceRequestToken == \"$REQ_MANUAL\")] | length == 0"

table "PR 5 — Upcoming SIGNED contracts in GET /api/drivers/me/students"
request POST "$PASSENGERS" "$FABIO" \
  "$(jq -nc --arg n "Davi" --arg s "$SCHOOL" --arg c "$CITY" --arg v "$FABIO_VAN" \
    '{name: $n, schoolToken: $s, schoolShift: "MORNING", vehicleToken: $v,
      address: {cityToken: $c, street: "Rua QA", zipCode: "01001000", number: "1"},
      slots: [{weekday: "MONDAY", leg: "OUTBOUND", shift: "MORNING", pickupTime: "06:40"}]}')"
[[ $RESP_STATUS == 201 ]] || fail "U0a passenger" 201 "$RESP_STATUS"
UNLINKED_DAVI=$(jq -r .token <<<"$RESP_BODY")
request POST "$PASSENGERS/$UNLINKED_DAVI/invite" "$FABIO"
INVITE_CODE=$(jq -r .code <<<"$RESP_BODY")
request POST "/api/family-invites/$INVITE_CODE/accept" "$BRUNO" "$(jq -nc --arg d "$DEP_SLOT" '{dependentToken: $d}')"
[[ $RESP_STATUS == 200 ]] || fail "U0b accept invite" 200 "$RESP_STATUS"
request POST "$PASSENGERS/$UNLINKED_DAVI/merge" "$FABIO"
[[ $RESP_STATUS == 200 ]] || fail "U0c merge" 200 "$RESP_STATUS"

request GET "$STUDENTS" "$FABIO"
expect U1 "upcoming SIGNED contract appears once with startsOn and hides merged unlinked row" 200 \
  "([.[] | select(.dependentToken == \"$DEP_SLOT\")] | length == 1) and ([.[] | select(.dependentToken == \"$DEP_SLOT\" and .source == \"CONTRACT_ITEM\" and .startsOn == \"$START_FUTURE\")] | length == 1)"

table "PR 4 and PR 6 — Admin before_start block, automatic sweep activation/ending, and CONTRACT_STARTED"
request PATCH "/api/contracts/$CONTRACT_FABIO" "$ADMIN" '{"status":"ACTIVE"}'
expect T1 "admin cannot activate future SIGNED contract before startsOn" 422 '.code == "contract.activation.before_start"'

DIEGO=$(login diego.alves@seed.vanep.com.br)
prepare_client diego.alves@seed.vanep.com.br 11987650013
DEP_TODAY=$(create_ready_dependent "$DIEGO" "Theo Alves")
request POST "$CLIENT_SR" "$DIEGO" "$(sr_body "$GUSTAVO_DRIVER" "$TODAY" "$DEP_TODAY" true false)"
[[ $RESP_STATUS == 201 ]] || fail "T2a request today" 201 "$RESP_STATUS"
REQ_TODAY=$(jq -r .token <<<"$RESP_BODY")
CONTRACT_TODAY=$(accept_and_sign "$DIEGO" "$GUSTAVO" "$GUSTAVO_VAN" "$REQ_TODAY" "$TODAY" "$END_TODAY" "$DEP_TODAY" OUTBOUND)

wait_for "select exists(select 1 from contract where token = '$CONTRACT_TODAY' and status = 'ACTIVE')" 20 ||
  fail "T2 sweep activated contract due today" "ACTIVE" "$(sql "select status from contract where token = '$CONTRACT_TODAY'")"
pass T2 "accelerated sweep activated SIGNED contract on startsOn" "ACTIVE"

request GET "/api/notifications?size=20" "$DIEGO"
expect T3a "Diego received CONTRACT_STARTED notification with deeplink" 200 \
  "[.content[] | select(.type == \"CONTRACT_STARTED\" and .data.contractToken == \"$CONTRACT_TODAY\" and (.body | contains(\"Theo\")) and (.data.deeplink | endswith(\"/deeplink/contratos/$CONTRACT_TODAY\")))] | length == 1"
request GET "/api/notifications?size=20" "$GUSTAVO"
expect T3b "Gustavo received CONTRACT_STARTED notification with deeplink" 200 \
  "[.content[] | select(.type == \"CONTRACT_STARTED\" and .data.contractToken == \"$CONTRACT_TODAY\" and (.body | contains(\"Theo\")) and (.data.deeplink | endswith(\"/deeplink/contratos/$CONTRACT_TODAY\")))] | length == 1"

# Move period of CONTRACT_TODAY to end yesterday and verify sweep ends it automatically.
sql "update contract set starts_on = ('$YESTERDAY'::date - interval '6 months')::date, ends_on = '$YESTERDAY' where token = '$CONTRACT_TODAY'" >/dev/null
wait_for "select exists(select 1 from contract where token = '$CONTRACT_TODAY' and status = 'ENDED')" 20 ||
  fail "T4 sweep ended contract past endsOn" "ENDED" "$(sql "select status from contract where token = '$CONTRACT_TODAY'")"
pass T4 "accelerated sweep ended ACTIVE contract past endsOn" "ENDED"

echo
echo "ALL $PASSED SCENARIOS PASSED."
