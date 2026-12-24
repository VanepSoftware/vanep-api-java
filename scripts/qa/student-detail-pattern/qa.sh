#!/usr/bin/env bash
# End-to-end QA for student-detail-pattern (constitution rule 55):
#   - Driver service requests: schoolAddress with and without school address, live updates, client view unchanged
#   - Proposals: two siblings in different schools (one with address, one without), dependent without address,
#     pickupAddress client-only, dependentAge driver-only, live driverWaitToleranceMinutes (value and null)
#   - Contracts: client, driver and admin views, admin listing and link listing, pickupStateUf, dependentAge,
#     schoolAddress live update, driverWaitToleranceMinutes live update (value and null)
#   - Misuse: unauthenticated, invalid JWT, wrong role, third-party client/driver, unknown tokens
# Runs against a live API backed by a THROWAWAY database seeded on an empty schema (local-env.sh start).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BASE_URL="${BASE_URL:-http://localhost:8084}"
QA_DB_CONTAINER="${QA_DB_CONTAINER:-vanep-student-detail-qa-db}"
# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"

trap 'rm -f "$BODY_FILE"' EXIT

FABIO=$(login fabio.teixeira@seed.vanep.com.br)
GUSTAVO=$(login gustavo.santos@seed.vanep.com.br)
ANA=$(login ana.souza@seed.vanep.com.br)
BRUNO=$(login bruno.lima@seed.vanep.com.br)
CARLA=$(login carla.nunes@seed.vanep.com.br)
ADMIN=$(login "$ADMIN_EMAIL")

SCHOOL_WITH_ADDR=$(sql "select token from school where address_id is not null and deleted_at is null order by id limit 1")
CITY_TOKEN=$(sql "select c.token from school s join city c on c.id = s.city_id where s.token = '$SCHOOL_WITH_ADDR'")
GUSTAVO_TOKEN=$(sql "select d.token from driver d join users u on u.id = d.user_id where u.email = 'gustavo.santos@seed.vanep.com.br'")
GUSTAVO_VAN=$(sql "select v.token from vehicle v join driver d on d.id = v.driver_id where d.token = '$GUSTAVO_TOKEN' and v.deleted_at is null limit 1")
DESIRED_START=$(date -v+30d +%Y-%m-%d 2>/dev/null || date -d '+30 days' +%Y-%m-%d)
ENDS_ON=$(date -v+180d +%Y-%m-%d 2>/dev/null || date -d '+180 days' +%Y-%m-%d)

table "Seed defaults"
check S1 "seeded drivers have default wait tolerance 5" "5" \
  "$(sql "select wait_tolerance_minutes from driver where token = '$GUSTAVO_TOKEN'")"
check S2 "seeded school has an address" "Rua Vergueiro" \
  "$(sql "select a.street from school s join address a on a.id = s.address_id where s.token = '$SCHOOL_WITH_ADDR'")"

# Create a second school without an address (via admin POST /api/schools)
request POST /api/schools "$ADMIN" '{"name":"Escola QA Sem Endereco"}'
[[ $RESP_STATUS == 201 ]] || fail "SETUP school without address" "201" "$RESP_STATUS"
SCHOOL_NO_ADDR=$(jq -r .token <<<"$RESP_BODY")

# Ensure Bruno has a personal address and phone so he is contract-ready
request PUT /api/user/me/address "$BRUNO" \
  "$(jq -nc --arg c "$CITY_TOKEN" '{cityToken: $c, street: "Rua Pessoal Bruno", zipCode: "01504001", number: "50", neighborhood: "Liberdade"}')"
[[ $RESP_STATUS == 200 ]] || fail "SETUP bruno personal address" "200" "$RESP_STATUS"
sql "update users set phone = '11988887777' where email = 'bruno.lima@seed.vanep.com.br'"

# Create two siblings for Bruno: sibling 1 at SCHOOL_WITH_ADDR, sibling 2 at SCHOOL_NO_ADDR
create_ready_dependent() {
  local name=$1 birth=$2 school=$3 street=$4 neighborhood=$5
  request POST /api/dependent "$BRUNO" \
    "$(jq -nc --arg n "$name" --arg b "$birth" --arg s "$school" --arg c "$CITY_TOKEN" --arg st "$street" --arg nb "$neighborhood" \
      '{name: $n, birthDate: $b, schoolToken: $s, address: {cityToken: $c, street: $st, zipCode: "01504001", number: "123", neighborhood: $nb}}')"
  [[ $RESP_STATUS == 201 ]] || fail "SETUP dependent $name" "201" "$RESP_STATUS"
  local dep_token
  dep_token=$(jq -r .token <<<"$RESP_BODY")
  request PUT "/api/dependent/$dep_token/school-days" "$BRUNO" \
    '{"days":[{"weekday":"MONDAY","schoolShift":"MORNING"},{"weekday":"TUESDAY","schoolShift":"MORNING"}]}'
  [[ $RESP_STATUS == 200 ]] || fail "SETUP school-days $name" "200" "$RESP_STATUS"
  echo "$dep_token"
}

SIBLING1=$(create_ready_dependent "Pedro Lima" "2017-01-15" "$SCHOOL_WITH_ADDR" "Rua Embarque Pedro" "Bela Vista")
SIBLING2=$(create_ready_dependent "Sofia Lima" "2019-06-20" "$SCHOOL_NO_ADDR" "Rua Embarque Sofia" "Consolacao")

# Send a service request from Bruno to Gustavo covering both siblings
REQ_BODY=$(jq -nc --arg d "$GUSTAVO_TOKEN" --arg s "$DESIRED_START" --arg d1 "$SIBLING1" --arg d2 "$SIBLING2" \
  '{driverToken: $d, desiredStartDate: $s, notes: "QA dois irmaos", items: [
     {dependentToken: $d1, days: [{weekday:"MONDAY", needsOutbound:true, needsReturn:true}]},
     {dependentToken: $d2, days: [{weekday:"TUESDAY", needsOutbound:true, needsReturn:false}]}
   ]}')
request POST /api/clients/me/service-requests "$BRUNO" "$REQ_BODY"
[[ $RESP_STATUS == 201 ]] || fail "SETUP send request" "201" "$RESP_STATUS"
REQ_TOKEN=$(jq -r .token <<<"$RESP_BODY")

table "Service Request (driver view & client unchanged)"
request GET "/api/drivers/me/service-requests/$REQ_TOKEN" "$GUSTAVO"
expect R1 "driver request detail has schoolAddress when present and null when absent, no pickup street" 200 \
  '(.items | length == 2)
   and (.items[0].schoolAddress.street == "Rua Vergueiro")
   and (.items[0].schoolAddress.number == "1000")
   and (.items[0].schoolAddress.neighborhood == "Liberdade")
   and (.items[0].schoolAddress.cityName == "São Paulo")
   and (.items[0].schoolAddress.stateUf == "SP")
   and (.items[1].schoolAddress == null)
   and ((tostring | contains("Rua Embarque Pedro")) | not)
   and ((tostring | contains("Rua Embarque Sofia")) | not)'

request GET "/api/drivers/me/service-requests" "$GUSTAVO"
expect R2 "driver request list includes schoolAddress on items" 200 \
  "[.content[] | select(.token == \"$REQ_TOKEN\")][0] | (.items[0].schoolAddress.street == \"Rua Vergueiro\") and (.items[1].schoolAddress == null)"

# Live school address change reflected immediately on request read
sql "update address set street = 'Rua Vergueiro Atualizada' where id = (select address_id from school where token = '$SCHOOL_WITH_ADDR')"
request GET "/api/drivers/me/service-requests/$REQ_TOKEN" "$GUSTAVO"
expect R3 "school address update reflects live on driver request" 200 \
  '.items[0].schoolAddress.street == "Rua Vergueiro Atualizada"'
sql "update address set street = 'Rua Vergueiro' where id = (select address_id from school where token = '$SCHOOL_WITH_ADDR')"

request GET "/api/clients/me/service-requests/$REQ_TOKEN" "$BRUNO"
expect R4 "client request view stays unchanged (no schoolAddress, no pickupAddress)" 200 \
  '(.items[0] | has("schoolAddress") | not)
   and (.items[0] | has("pickupAddress") | not)
   and (.items[0].dependentName == "Pedro Lima")
   and (.items[0].schoolName != null)
   and (.items[0].pickupCityName != null)
   and (.items[0].pickupStateUf != null)'

request GET "/api/drivers/me/service-requests/$REQ_TOKEN" ""
expect R5a "driver request without token -> 401" 401
request GET "/api/drivers/me/service-requests/$REQ_TOKEN" "invalid-jwt"
expect R5b "driver request with invalid token -> 401" 401
request GET "/api/drivers/me/service-requests/$REQ_TOKEN" "$BRUNO"
expect R5c "client calling driver request route -> 403" 403
request GET "/api/drivers/me/service-requests/$REQ_TOKEN" "$FABIO"
expect R5d "another driver reading request -> 404" 404
request GET "/api/drivers/me/service-requests/unknown-token" "$GUSTAVO"
expect R5e "unknown request token -> 404" 404

# Send proposal from Gustavo with both siblings
PROP_BODY=$(jq -nc --arg s "$DESIRED_START" --arg e "$ENDS_ON" --arg v "$GUSTAVO_VAN" --arg d1 "$SIBLING1" --arg d2 "$SIBLING2" \
  '{startsOn: $s, endsOn: $e, totalAmount: 5000.00, installments: 10, dueDay: 5, enrollmentFee: 100.00,
    adjustmentPolicy: "NONE", cancellationPolicy: "NOTICE_30_DAYS", vehicleToken: $v, message: "Proposta QA",
    items: [
      {dependentToken: $d1, slots: [
        {weekday: "MONDAY", leg: "OUTBOUND", shift: "MORNING", pickupTime: "06:40"},
        {weekday: "MONDAY", leg: "RETURN", shift: "AFTERNOON", pickupTime: "12:10"}
      ]},
      {dependentToken: $d2, slots: [
        {weekday: "TUESDAY", leg: "OUTBOUND", shift: "MORNING", pickupTime: "06:50"}
      ]}
    ]}')

table "Proposal (two siblings, two schools, privacy & live tolerance)"
request POST "/api/drivers/me/service-requests/$REQ_TOKEN/proposals" "$GUSTAVO" "$PROP_BODY"
expect P1 "driver send proposal returns age, schoolAddress, summary pickup, wait tolerance, no pickupAddress or surname" 201 \
  '(.driverWaitToleranceMinutes == 5)
   and (.items | length == 2)
   and (.items[0].dependentName == null)
   and (.items[0].dependentFirstName == "Pedro")
   and (.items[0].dependentAge != null)
   and (.items[0].schoolName != null)
   and (.items[0].schoolAddress.street == "Rua Vergueiro")
   and (.items[0].pickupNeighborhood == "Bela Vista")
   and (.items[0].pickupCityName != null)
   and (.items[0].pickupStateUf == "SP")
   and (.items[0].pickupAddress == null)
   and (.items[1].schoolAddress == null)
   and (.items[1].pickupNeighborhood == "Consolacao")
   and (.items[1].pickupAddress == null)
   and ((tostring | contains("Rua Embarque Pedro")) | not)
   and ((tostring | contains("Rua Embarque Sofia")) | not)'
PROP_TOKEN=$(jq -r .token <<<"$RESP_BODY")

request GET "/api/drivers/me/proposals/$PROP_TOKEN" "$GUSTAVO"
expect P2a "driver proposal detail keeps pickupAddress null and dependentAge populated" 200 \
  '(.driverWaitToleranceMinutes == 5) and (.items[0].pickupAddress == null) and (.items[0].dependentAge != null) and (.items[0].schoolAddress.street == "Rua Vergueiro") and (.items[1].schoolAddress == null)'

request GET "/api/drivers/me/service-requests/$REQ_TOKEN/proposals" "$GUSTAVO"
expect P2b "driver proposal chain keeps pickupAddress null and dependentAge populated" 200 \
  '(length == 1) and (.[0].driverWaitToleranceMinutes == 5) and (.[0].items[0].pickupAddress == null) and (.[0].items[0].dependentAge != null)'

request GET "/api/clients/me/proposals/$PROP_TOKEN" "$BRUNO"
expect P3a "client proposal detail has pickupAddress, schoolAddress and null dependentAge" 200 \
  '(.driverWaitToleranceMinutes == 5)
   and (.items | length == 2)
   and (.items[0].dependentName == "Pedro Lima")
   and (.items[0].dependentAge == null)
   and (.items[0].schoolAddress.street == "Rua Vergueiro")
   and (.items[0].pickupNeighborhood == "Bela Vista")
   and (.items[0].pickupStateUf == "SP")
   and (.items[0].pickupAddress.street == "Rua Embarque Pedro")
   and (.items[1].dependentName == "Sofia Lima")
   and (.items[1].dependentAge == null)
   and (.items[1].schoolAddress == null)
   and (.items[1].pickupAddress.street == "Rua Embarque Sofia")'

request GET "/api/clients/me/service-requests/$REQ_TOKEN/proposals" "$BRUNO"
expect P3b "client proposal chain has pickupAddress and null dependentAge" 200 \
  '(length == 1) and (.[0].items[0].pickupAddress.street == "Rua Embarque Pedro") and (.[0].items[0].dependentAge == null)'

# Dependent without address -> pickupAddress null and 200
SOFIA_ADDR_ID=$(sql "select address_id from dependent where token = '$SIBLING2'")
sql "update dependent set address_id = null where token = '$SIBLING2'"
request GET "/api/clients/me/proposals/$PROP_TOKEN" "$BRUNO"
expect P4 "client proposal with dependent without address returns null pickupAddress and 200" 200 \
  '(.items[0].pickupAddress.street == "Rua Embarque Pedro") and (.items[1].pickupAddress == null) and (.items[1].pickupNeighborhood == "Consolacao")'
sql "update dependent set address_id = $SOFIA_ADDR_ID where token = '$SIBLING2'"

# Live tolerance update via PUT /api/drivers/{token} (12 then null)
request PUT "/api/drivers/$GUSTAVO_TOKEN" "$GUSTAVO" \
  '{"cnpj":"22333444000192","waitToleranceMinutes":12,"available":true}'
[[ $RESP_STATUS == 200 ]] || fail "SETUP update gustavo tolerance 12" "200" "$RESP_STATUS"
request GET "/api/clients/me/proposals/$PROP_TOKEN" "$BRUNO"
expect P5a "updated driver tolerance (12) appears on client proposal" 200 '.driverWaitToleranceMinutes == 12'
request GET "/api/drivers/me/proposals/$PROP_TOKEN" "$GUSTAVO"
expect P5b "updated driver tolerance (12) appears on driver proposal" 200 '.driverWaitToleranceMinutes == 12'

request PUT "/api/drivers/$GUSTAVO_TOKEN" "$GUSTAVO" \
  '{"cnpj":"22333444000192","waitToleranceMinutes":null,"available":true}'
[[ $RESP_STATUS == 200 ]] || fail "SETUP clear gustavo tolerance" "200" "$RESP_STATUS"
request GET "/api/clients/me/proposals/$PROP_TOKEN" "$BRUNO"
expect P5c "null driver tolerance returns null and 200 on proposal" 200 '.driverWaitToleranceMinutes == null'
request PUT "/api/drivers/$GUSTAVO_TOKEN" "$GUSTAVO" \
  '{"cnpj":"22333444000192","waitToleranceMinutes":5,"available":true}'
[[ $RESP_STATUS == 200 ]] || fail "SETUP restore gustavo tolerance" "200" "$RESP_STATUS"

request GET "/api/drivers/me/proposals/$PROP_TOKEN" "$FABIO"
expect P6a "another driver cannot read proposal -> 404" 404
request GET "/api/clients/me/proposals/$PROP_TOKEN" "$CARLA"
expect P6b "another client cannot read proposal -> 404" 404
request GET "/api/clients/me/proposals/$PROP_TOKEN" "$GUSTAVO"
expect P6c "driver on client proposal route -> 403" 403
request GET "/api/drivers/me/proposals/$PROP_TOKEN" "$BRUNO"
expect P6d "client on driver proposal route -> 403" 403
request GET "/api/clients/me/proposals/$PROP_TOKEN" ""
expect P6e "proposal without token -> 401" 401
request GET "/api/drivers/me/proposals/$PROP_TOKEN" "invalid-jwt"
expect P6f "proposal with invalid token -> 401" 401

table "Contract (client, driver, admin, link listing & live tolerance)"
CONTRACT_TOKEN=$(sql "select c.token from contract c join client_driver cd on cd.id = c.client_driver_id join client cl on cl.id = cd.client_id join users u on u.id = cl.user_id where u.email = 'ana.souza@seed.vanep.com.br' and c.deleted_at is null order by c.id limit 1")
CONTRACT_LINK=$(sql "select cd.token from contract c join client_driver cd on cd.id = c.client_driver_id where c.token = '$CONTRACT_TOKEN'")
CONTRACT_DRIVER_TOKEN=$(sql "select d.token from contract c join client_driver cd on cd.id = c.client_driver_id join driver d on d.id = cd.driver_id where c.token = '$CONTRACT_TOKEN'")
CONTRACT_DRIVER_EMAIL=$(sql "select u.email from driver d join users u on u.id = d.user_id where d.token = '$CONTRACT_DRIVER_TOKEN'")
CONTRACT_DRIVER_CNPJ=$(sql "select cnpj from driver where token = '$CONTRACT_DRIVER_TOKEN'")
CONTRACT_DRIVER_JWT=$(login "$CONTRACT_DRIVER_EMAIL")

request GET "/api/contracts/$CONTRACT_TOKEN" "$ANA"
expect C1 "client reads contract with schoolAddress, dependentAge, pickupStateUf and wait tolerance" 200 \
  '(.driverWaitToleranceMinutes == 5)
   and (.items | length >= 1)
   and (.items[0].schoolAddress.street == "Rua Vergueiro")
   and (.items[0].dependentAge != null)
   and (.items[0].pickupStateUf == "SP")'

request GET "/api/contracts/$CONTRACT_TOKEN" "$CONTRACT_DRIVER_JWT"
expect C2 "driver reads same contract with new fields" 200 \
  '(.driverWaitToleranceMinutes == 5) and (.items[0].schoolAddress.street == "Rua Vergueiro") and (.items[0].dependentAge != null) and (.items[0].pickupStateUf == "SP")'

request GET "/api/contracts/$CONTRACT_TOKEN" "$ADMIN"
expect C3a "admin reads same contract with new fields" 200 \
  '(.driverWaitToleranceMinutes == 5) and (.items[0].schoolAddress.street == "Rua Vergueiro") and (.items[0].dependentAge != null) and (.items[0].pickupStateUf == "SP")'

request GET "/api/contracts" "$ADMIN"
expect C3b "admin contract list includes new fields" 200 \
  "[.content[] | select(.token == \"$CONTRACT_TOKEN\")][0] | (.driverWaitToleranceMinutes == 5) and (.items[0].schoolAddress.street == \"Rua Vergueiro\") and (.items[0].dependentAge != null) and (.items[0].pickupStateUf == \"SP\")"

request GET "/api/client-drivers/$CONTRACT_LINK/contracts" "$ANA"
expect C4a "client link contracts list includes new fields" 200 \
  "[.[] | select(.token == \"$CONTRACT_TOKEN\")][0] | (.driverWaitToleranceMinutes == 5) and (.items[0].schoolAddress.street == \"Rua Vergueiro\") and (.items[0].dependentAge != null) and (.items[0].pickupStateUf == \"SP\")"

request GET "/api/client-drivers/$CONTRACT_LINK/contracts" "$CONTRACT_DRIVER_JWT"
expect C4b "driver link contracts list includes new fields" 200 \
  "[.[] | select(.token == \"$CONTRACT_TOKEN\")][0] | (.driverWaitToleranceMinutes == 5) and (.items[0].schoolAddress.street == \"Rua Vergueiro\") and (.items[0].dependentAge != null) and (.items[0].pickupStateUf == \"SP\")"

# Driver updates tolerance -> reflected immediately on contract (15 and null)
request PUT "/api/drivers/$CONTRACT_DRIVER_TOKEN" "$CONTRACT_DRIVER_JWT" \
  "$(jq -nc --arg cnpj "$CONTRACT_DRIVER_CNPJ" '{cnpj: $cnpj, waitToleranceMinutes: 15, available: true}')"
[[ $RESP_STATUS == 200 ]] || fail "SETUP update contract driver tolerance 15" "200" "$RESP_STATUS"
request GET "/api/contracts/$CONTRACT_TOKEN" "$ANA"
expect C5a "updated driver tolerance (15) reflects on next contract read" 200 '.driverWaitToleranceMinutes == 15'

request PUT "/api/drivers/$CONTRACT_DRIVER_TOKEN" "$CONTRACT_DRIVER_JWT" \
  "$(jq -nc --arg cnpj "$CONTRACT_DRIVER_CNPJ" '{cnpj: $cnpj, waitToleranceMinutes: null, available: true}')"
[[ $RESP_STATUS == 200 ]] || fail "SETUP clear contract driver tolerance" "200" "$RESP_STATUS"
request GET "/api/contracts/$CONTRACT_TOKEN" "$ANA"
expect C5b "null driver tolerance returns null and 200 on contract" 200 '.driverWaitToleranceMinutes == null'

# School address updated after contract generation -> reflected live
sql "update address set street = 'Rua Vergueiro Contrato Novo' where id = (select address_id from school where token = '$SCHOOL_WITH_ADDR')"
request GET "/api/contracts/$CONTRACT_TOKEN" "$ANA"
expect C6 "school address update reflects live on contract read" 200 '.items[0].schoolAddress.street == "Rua Vergueiro Contrato Novo"'
sql "update address set street = 'Rua Vergueiro' where id = (select address_id from school where token = '$SCHOOL_WITH_ADDR')"

request GET "/api/contracts/$CONTRACT_TOKEN" "$CARLA"
expect C7a "third-party client reading contract -> 403" 403
request GET "/api/client-drivers/$CONTRACT_LINK/contracts" "$CARLA"
expect C7b "third-party client listing link contracts -> 403" 403
request GET "/api/contracts/$CONTRACT_TOKEN" ""
expect C7c "contract without token -> 401" 401
request GET "/api/contracts/$CONTRACT_TOKEN" "invalid-jwt"
expect C7d "contract with invalid token -> 401" 401
request GET "/api/contracts/unknown-contract" "$ADMIN"
expect C7e "admin reading unknown contract -> 404" 404

echo
echo "ALL PASSED: $PASSED scenarios"
