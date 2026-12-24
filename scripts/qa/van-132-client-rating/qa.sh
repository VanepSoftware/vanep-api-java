#!/usr/bin/env bash
# Running-API QA for VAN-132 client rating protection and recalculation (constitution rule 55).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BASE_URL="${BASE_URL:-http://localhost:8087}"
QA_DB_CONTAINER="${QA_DB_CONTAINER:-vanep-van132-qa-db}"
# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"

cleanup() {
  rm -f "$BODY_FILE"
}
trap cleanup EXIT

ADMIN=$(login "$ADMIN_EMAIL")
ANA=$(login ana.souza@seed.vanep.com.br)
BRUNO=$(login bruno.lima@seed.vanep.com.br)

ANA_TOKEN=$(sql "select c.token from client c join users u on u.id = c.user_id where u.email = 'ana.souza@seed.vanep.com.br'")
RATING_TOKEN=$(sql "select cr.token from client_rating cr order by cr.id limit 1")
RATED_CLIENT_TOKEN=$(sql "select c.token from client_rating cr join client_driver cd on cd.id = cr.client_driver_id join client c on c.id = cd.client_id where cr.token = '$RATING_TOKEN'")
INITIAL_ANA_RATING=$(sql "select coalesce(rating::text, 'NULL') from client where token = '$ANA_TOKEN'")

table "V95 migration & seeder sync"
check M1 "V95 Flyway migration applied" "t" \
  "$(sql "select exists(select 1 from flyway_schema_history where version = '95' and success)")"
check M2 "all active clients match calculated client_rating average" "0" \
  "$(sql "select count(*) from client c left join client_driver cd on cd.client_id = c.id and cd.deleted_at is null left join client_rating cr on cr.client_driver_id = cd.id where c.deleted_at is null group by c.id, c.rating having c.rating is distinct from round(avg(cr.rating), 2)" | wc -l | tr -d ' ')"

table "Authentication & owner protection"
request PATCH "/api/clients/$ANA_TOKEN" "" '{"rating":5.0}'
expect A1 "unauthenticated PATCH returns 401" 401 '.code == "auth.unauthenticated"'

request PATCH "/api/clients/$ANA_TOKEN" "invalid.jwt.token" '{"name":"X"}'
expect A2 "invalid token PATCH returns 401" 401 '.code == "auth.unauthenticated"'

request PATCH "/api/clients/$ANA_TOKEN" "$ANA" '{"rating":5.0}'
expect C1 "owner sending rating gets 400" 400 '.code == "request.body_unreadable"'
check C1b "owner rating unchanged in DB" "$INITIAL_ANA_RATING" \
  "$(sql "select coalesce(rating::text, 'NULL') from client where token = '$ANA_TOKEN'")"

request PATCH "/api/clients/$ANA_TOKEN" "$ANA" '{"name":"Outro Nome"}'
expect C2 "owner sending allowed field gets 403" 403 '.code == "auth.forbidden"'
check C2b "owner name unchanged in DB" "Ana Souza" \
  "$(sql "select u.name from users u join client c on c.user_id = u.id where c.token = '$ANA_TOKEN'")"

request PATCH "/api/clients/$ANA_TOKEN" "$BRUNO" '{"name":"Outro Nome"}'
expect C3 "other client gets 403" 403 '.code == "auth.forbidden"'

table "Admin PATCH rules"
request PATCH "/api/clients/$ANA_TOKEN" "$ADMIN" '{"rating":5.0}'
expect D1 "admin sending rating gets 400" 400 '.code == "request.body_unreadable"'
check D1b "rating unchanged in DB after admin 400" "$INITIAL_ANA_RATING" \
  "$(sql "select coalesce(rating::text, 'NULL') from client where token = '$ANA_TOKEN'")"

request PATCH "/api/clients/$ANA_TOKEN" "$ADMIN" '{"name":"Ana Alterada","rating":5.0}'
expect D2 "admin sending valid field + rating gets 400 and changes nothing" 400 '.code == "request.body_unreadable"'
check D2b "name unchanged after mixed payload 400" "Ana Souza" \
  "$(sql "select u.name from users u join client c on c.user_id = u.id where c.token = '$ANA_TOKEN'")"

request PATCH "/api/clients/$ANA_TOKEN" "$ADMIN" '{"name":"Ana QA"}'
expect D3 "admin can still update name" 200 '.name == "Ana QA"'
request PATCH "/api/clients/$ANA_TOKEN" "$ADMIN" '{"name":"Ana Souza"}'
expect D3b "admin restores name" 200 '.name == "Ana Souza"'

request PATCH "/api/clients/$ANA_TOKEN" "$ADMIN" '{"photo":"https://example.com/photo.jpg"}'
expect D4 "legacy unknown field photo stays ignored with 200" 200 '.token == "'"$ANA_TOKEN"'"'

table "Deleting last client rating & V95 drift repair"
request DELETE "/api/client-ratings/$RATING_TOKEN" "$ADMIN"
expect R1 "admin deletes last client rating" 204
request GET "/api/clients/$RATED_CLIENT_TOKEN" "$ADMIN"
expect R2 "client rating becomes null instead of 5.00" 200 '.rating == null'

sql "update client set rating = 4.99 where token = '$RATED_CLIENT_TOKEN'" >/dev/null
apply_migration V95
check V1 "V95 migration repairs drifted rating back to null" "NULL" \
  "$(sql "select coalesce(rating::text, 'NULL') from client where token = '$RATED_CLIENT_TOKEN'")"

echo
echo "Result: $PASSED passed"
