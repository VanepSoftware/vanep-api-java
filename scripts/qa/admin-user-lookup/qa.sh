#!/usr/bin/env bash
# Running-API QA for admin-user-lookup (constitution rule 55).
# Starts a throwaway Postgres and Redis, boots the packaged jar on an empty schema (Flyway runs
# every migration for real, V96 included, and the seeder fills the data), then exercises
# POST /api/users/search and GET /api/users/{token} with real OAuth tokens.
# Needs docker, jq, curl, Java 25 and the jar (QA_JAR, default target/vanep-0.0.1-SNAPSHOT.jar).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$SCRIPT_DIR/../../.." && pwd)"
JAR="${QA_JAR:-$REPO/target/vanep-0.0.1-SNAPSHOT.jar}"
BASE_URL="http://localhost:8087"
QA_DB_CONTAINER="vanep-qa-user-lookup-db"
REDIS_CONTAINER="vanep-qa-user-lookup-redis"
# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"

[[ -f $JAR ]] || { echo "missing $JAR: run ./mvnw package -DskipTests" >&2; exit 2; }
for port in 8087 5441 6391; do
  ! nc -z localhost "$port" 2>/dev/null || { echo "port $port is in use" >&2; exit 2; }
done

WORK="$(mktemp -d)"
API_PID=""

cleanup() {
  local exit_code=$?
  set +e
  [[ -z $API_PID ]] || { kill "$API_PID" 2>/dev/null; wait "$API_PID" 2>/dev/null; }
  docker rm -f "$QA_DB_CONTAINER" "$REDIS_CONTAINER" >/dev/null 2>&1
  rm -f "$BODY_FILE"
  if (( exit_code == 0 )); then rm -rf "$WORK"; else echo "API log kept in $WORK (has personal data)" >&2; fi
}
trap cleanup EXIT

echo "== setup"
docker run -d --rm --name "$QA_DB_CONTAINER" -p 5441:5432 -e POSTGRES_USER=vanep -e POSTGRES_PASSWORD=vanep \
  -e POSTGRES_DB=vanep postgres:17-alpine >/dev/null
docker run -d --rm --name "$REDIS_CONTAINER" -p 6391:6379 redis:8-alpine >/dev/null
until [[ $(sql "select true" 2>/dev/null || true) == t ]]; do sleep 2; done
sleep 3 # The image restarts Postgres once after creating the database.

(cd "$WORK" && exec env -i PATH="$PATH" HOME="$HOME" SPRING_PROFILES_ACTIVE=local SERVER_PORT=8087 \
  POSTGRES_HOST=localhost POSTGRES_PORT=5441 POSTGRES_DB=vanep POSTGRES_USER=vanep POSTGRES_PASSWORD=vanep \
  REDIS_HOST=localhost REDIS_PORT=6391 MEDIA_STORAGE_ROOT="$WORK/media" VANEP_MAIL_ENABLED=false \
  MANAGEMENT_HEALTH_MAIL_ENABLED=false EXPIRY_SWEEP_ENABLED=false VANEP_RATE_LIMIT_ENABLED=false \
  GOOGLE_PLACES_BASE_URL=http://localhost:1 GOOGLE_PLACES_API_KEY=qa GOOGLE_PLACES_RATE_LIMIT_ENABLED=false \
  VIACEP_BASE_URL=http://localhost:1 VANEP_OAUTH_CLIENT_SECRET=qa GOOGLE_CLIENT_ID=qa GOOGLE_CLIENT_SECRET=qa \
  VANEP_SIGNATURE_ENABLED=false VANEP_SEED_ENABLED=true \
  "${JAVA_HOME:+$JAVA_HOME/bin/}java" -jar "$JAR") >>"$WORK/api.log" 2>&1 &
API_PID=$!
tries=0
until curl -sf "$BASE_URL/actuator/health" >/dev/null; do
  (( ++tries < 120 )) && kill -0 "$API_PID" 2>/dev/null || fail "API start" "healthy" "see $WORK/api.log"
  sleep 2
done
until [[ $(sql "select count(*) >= 4 from users where type = 'DRIVER'") == t ]]; do sleep 2; done
sleep 5

ADMIN=$(login "$ADMIN_EMAIL")
CLIENT_EMAIL=$(sql "select email from users where type = 'CLIENT' order by id limit 1")
CLIENT=$(login "$CLIENT_EMAIL")
claims "$ADMIN" | grep -q list_users || fail setup "admin token carries list_users" "missing"

NON_ADMIN_TOTAL=$(sql "select count(*) from users where type <> 'ADMIN' and deleted_at is null")
SAMPLE=$(sql "select u.token || '|' || u.name || '|' || u.email || '|' || u.document from users u where type = 'CLIENT' and deleted_at is null order by id limit 1")
S_TOKEN=${SAMPLE%%|*}; rest=${SAMPLE#*|}
S_NAME=${rest%%|*}; rest=${rest#*|}
S_EMAIL=${rest%%|*}; S_DOC=${rest#*|}
S_DOC_FMT="${S_DOC:0:3}.${S_DOC:3:3}.${S_DOC:6:3}-${S_DOC:9:2}"
ADMIN_TOKEN=$(sql "select token from users where type = 'ADMIN' limit 1")
ADMIN_DOC=$(sql "select document from users where type = 'ADMIN' limit 1")
LINKED_CLIENT=$(sql "select u.token from client_driver l join client c on c.id = l.client_id join users u on u.id = c.user_id where l.deleted_at is null limit 1")
LINKED_DRIVER=$(sql "select u.token from client_driver l join driver d on d.id = l.driver_id join users u on u.id = d.user_id where l.deleted_at is null limit 1")

# The seeder and the mail job log the seed e-mails on their own; only what the requests below add counts.
LOG_MARK=$(wc -l <"$WORK/api.log")
search() { request POST /api/users/search "$1" "$2"; }

table "Migration V96"
check M1 "ADMIN bundle has list_users and show_user" "1" \
  "$(sql "select count(*) from role_permissions where name = 'ADMIN' and permissions ?& array['list_users','show_user']")"
check M2 "no other bundle has them" "0" \
  "$(sql "select count(*) from role_permissions where name <> 'ADMIN' and (permissions ? 'list_users' or permissions ? 'show_user')")"
sql "update role_permissions set permissions = permissions - 'list_users' - 'show_user' where name = 'ADMIN'"
V96_SQL="$(<"$REPO/src/main/resources/db/migration/V96__admin_lists_and_shows_users.sql")"
sql "$V96_SQL"
sql "$V96_SQL"
check M3 "V96 over a bundle without them adds each once, twice applied" "2" \
  "$(sql "select jsonb_array_length(jsonb_path_query_array(permissions, '\$[*] ? (@ == \"list_users\" || @ == \"show_user\")')) from role_permissions where name = 'ADMIN'")"

table "Search"
search "$ADMIN" '{"page":0,"size":20}'
expect S1 "lists non-admin accounts, newest first, no CPF or phone" 200 \
  ".page.totalElements == $NON_ADMIN_TOTAL and (.content | length) == ([$NON_ADMIN_TOTAL, 20] | min) and all(.content[]; .type != \"ADMIN\" and (has(\"document\") | not) and (has(\"phone\") | not) and .accountStatus == null) and ([.content[].createdAt] == ([.content[].createdAt] | sort | reverse))"
search "$ADMIN" "{\"page\":0,\"size\":20,\"q\":\"  ${S_NAME^^}  \"}"
expect S2 "name, any case, padded" 200 "any(.content[]; .token == \"$S_TOKEN\")"
search "$ADMIN" "{\"page\":0,\"size\":20,\"q\":\"${S_EMAIL:0:6}\"}"
expect S3 "part of the e-mail" 200 "any(.content[]; .token == \"$S_TOKEN\")"
search "$ADMIN" "{\"page\":0,\"size\":20,\"q\":\"$S_DOC_FMT\"}"
expect S4 "whole CPF with punctuation" 200 ".page.totalElements == 1 and .content[0].token == \"$S_TOKEN\""
search "$ADMIN" "{\"page\":0,\"size\":20,\"q\":\"$S_DOC\"}"
expect S5 "whole CPF, digits only" 200 ".page.totalElements == 1 and .content[0].token == \"$S_TOKEN\""
search "$ADMIN" "{\"page\":0,\"size\":20,\"q\":\"${S_DOC:0:8}\"}"
expect S6 "part of a CPF matches nothing" 200 ".page.totalElements == 0"
search "$ADMIN" "{\"page\":0,\"size\":20,\"q\":\"$ADMIN_DOC\"}"
expect S7 "an admin's CPF matches nothing" 200 ".page.totalElements == 0"
search "$ADMIN" '{"page":0,"size":20,"type":"ADMIN"}'
expect S8 "type ADMIN returns nothing" 200 ".page.totalElements == 0"
for type in CLIENT DRIVER ASSISTANT; do
  search "$ADMIN" "{\"page\":0,\"size\":100,\"type\":\"$type\"}"
  expect "S9-$type" "filter by type matches the database" 200 \
    ".page.totalElements == $(sql "select count(*) from users where type = '$type' and deleted_at is null") and all(.content[]; .type == \"$type\")"
done
search "$ADMIN" '{"page":0,"size":100,"q":"%"}'
expect S10 "percent is literal" 200 ".page.totalElements == $(sql "select count(*) from users where type <> 'ADMIN' and deleted_at is null and (name like '%\%%' or email like '%\%%')")"
search "$ADMIN" '{"page":0,"size":100,"q":"_"}'
expect S11 "underscore is literal" 200 ".page.totalElements == $(sql "select count(*) from users where type <> 'ADMIN' and deleted_at is null and (name like '%\_%' or email like '%\_%')")"
search "$ADMIN" '{"page":1,"size":2}'
expect S12 "server-side pagination" 200 ".page.number == 1 and .page.size == 2 and (.content | length) == 2 and .page.totalPages == (($NON_ADMIN_TOTAL + 1) / 2 | floor)"
search "$ADMIN" '{"page":99999,"size":20}'
expect S13 "a page past the end is empty, not an error" 200 "(.content | length) == 0 and .page.totalElements == $NON_ADMIN_TOTAL"
search "$ADMIN" '{"page":0,"size":20,"accountStatus":"SUSPENDED"}'
expect S14 "account status filter refused" 400 '.code == "validation.failed" and any(.errors[]; .field == "accountStatus" and .code == "user.search.account_status.unavailable")'

table "Misuse of the search"
search "$ADMIN" '{"page":-1,"size":20}'
expect X1 "negative page" 400 'any(.errors[]; .code == "user.search.page.invalid")'
search "$ADMIN" '{"page":0,"size":0}'
expect X2 "size 0" 400 'any(.errors[]; .code == "user.search.size.invalid")'
search "$ADMIN" '{"page":0,"size":101}'
expect X3 "size 101" 400 'any(.errors[]; .code == "user.search.size.invalid")'
search "$ADMIN" '{"page":0,"size":100}'
expect X4 "size 100 is accepted" 200 ".page.size == 100"
search "$ADMIN" '{}'
expect X5 "page and size are required" 400 'any(.errors[]; .code == "user.search.page.required") and any(.errors[]; .code == "user.search.size.required")'
search "$ADMIN" "{\"page\":0,\"size\":20,\"q\":\"$(printf 'a%.0s' {1..201})\"}"
expect X6 "text of 201 characters" 400 'any(.errors[]; .code == "user.search.query.too_long")'
search "$ADMIN" "{\"page\":0,\"size\":20,\"q\":\"$(printf 'a%.0s' {1..200})\"}"
expect X7 "text of 200 characters" 200 ".page.totalElements == 0"
search "$ADMIN" '{"page":"x","size":20}'
expect X8 "wrong JSON type" 400 '.status == 400'
search "$ADMIN" '{"page":0,"size":20,"type":"BOSS"}'
expect X9 "unknown type" 400 '.status == 400'
search "$ADMIN" '{"page":'
expect X10 "malformed JSON" 400 '.status == 400'
search "$ADMIN" '{"page":0,"size":20,"q":"'"'"' or 1=1 --"}'
expect X11 "SQL text is only text" 200 ".page.totalElements == 0"
search "" '{"page":0,"size":20}'
expect X12 "no token" 401
search "invalid.token.value" '{"page":0,"size":20}'
expect X13 "invalid token" 401
search "$CLIENT" '{"page":0,"size":20}'
expect X14 "a client cannot search" 403
request GET "/api/users/search?q=$S_DOC" "$ADMIN"
expect X15 "GET never searches: the CPF in the URL is not accepted as a query" 404 '.code == "user.account.not_found"'

table "Detail"
request GET "/api/users/$S_TOKEN" "$ADMIN"
expect D1 "registration with CPF, phone and birth date" 200 \
  ".token == \"$S_TOKEN\" and .document == \"$S_DOC\" and has(\"phone\") and has(\"birthDate\") and (.links | type) == \"array\" and .accountStatus == null"
request GET "/api/users/$LINKED_CLIENT" "$ADMIN"
expect D2 "client links match client_driver" 200 \
  "(.links | length) == $(sql "select count(*) from client_driver l join client c on c.id = l.client_id join users u on u.id = c.user_id where u.token = '$LINKED_CLIENT' and l.deleted_at is null") and all(.links[]; .type == \"DRIVER\")"
request GET "/api/users/$LINKED_DRIVER" "$ADMIN"
expect D3 "driver links include its clients" 200 \
  "([.links[] | select(.type == \"CLIENT\")] | length) == $(sql "select count(*) from client_driver l join driver d on d.id = l.driver_id join users u on u.id = d.user_id where u.token = '$LINKED_DRIVER' and l.deleted_at is null")"
request GET "/api/users/$ADMIN_TOKEN" "$ADMIN"
expect D4 "an admin account is not found" 404 '.code == "user.account.not_found"'
request GET "/api/users/does-not-exist" "$ADMIN"
expect D5 "unknown token" 404 '.code == "user.account.not_found"'
request GET "/api/users/$S_TOKEN" ""
expect D6 "no token" 401
request GET "/api/users/$S_TOKEN" "$CLIENT"
expect D7 "a client cannot open a user" 403
sql "update users set deleted_at = now() where token = '$S_TOKEN'"
request GET "/api/users/$S_TOKEN" "$ADMIN"
expect D8 "a deleted account is not found" 404 '.code == "user.account.not_found"'
search "$ADMIN" "{\"page\":0,\"size\":20,\"q\":\"$S_DOC\"}"
expect D9 "a deleted account is not searchable" 200 ".page.totalElements == 0"
sql "update users set deleted_at = null where token = '$S_TOKEN'"
check D10 "rejected and read-only requests changed no account" "$NON_ADMIN_TOTAL" \
  "$(sql "select count(*) from users where type <> 'ADMIN' and deleted_at is null")"

table "Personal data in the log"
check L1 "the API log has no searched CPF, name or e-mail" "0" \
  "$(tail -n +"$((LOG_MARK + 1))" "$WORK/api.log" | grep -c -F -e "$S_DOC" -e "$S_DOC_FMT" -e "$S_EMAIL" -e "$S_NAME" || true)"

echo
echo "Result: $PASSED passed"
