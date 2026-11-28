#!/usr/bin/env bash
# Manual QA for the chat-realtime-connection change (constitution rule 55).
# Runs against a live API backed by a THROWAWAY database: it wipes the chat tables while it
# runs. See qa.md next to the change.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
# shellcheck source=../lib.sh
. "$SCRIPT_DIR/../lib.sh"

driver_token_named() {
  request GET /api/drivers/recommended "$ANA"
  jq -er --arg name "$1" '(if type == "array" then . else .content end)[] | select(.name == $name) | .token' <<<"$RESP_BODY" || {
    echo "SETUP FAIL | driver token for $1 | HTTP $RESP_STATUS $RESP_BODY" >&2
    return 1
  }
}

open_conversation() {
  sql "insert into conversation (token, client_id, driver_id)
       select substr(replace(gen_random_uuid()::text, '-', ''), 1, 25), client.id, driver.id
       from client join users on users.id = client.user_id, driver
       where users.email = '$1' and driver.token = '$2'
       returning token"
}

message_total() {
  request GET "/api/conversations/$1/messages?size=1" "$2"
  jq -r '.totalElements' <<<"$RESP_BODY"
}

cleanup() {
  rm -f "$BODY_FILE"
}
trap cleanup EXIT

echo "== setup"
sql "delete from conversation_message; delete from conversation;"
ANA=$(login ana.souza@seed.vanep.com.br)
BRUNO=$(login bruno.lima@seed.vanep.com.br)
CARLA=$(login carla.nunes@seed.vanep.com.br)
FABIO=$(login fabio.teixeira@seed.vanep.com.br)
GUSTAVO=$(login gustavo.santos@seed.vanep.com.br)
FABIO_DRIVER=$(driver_token_named "Fabio Teixeira")
GUSTAVO_DRIVER=$(driver_token_named "Gustavo Santos")
CONV_ANA=$(open_conversation ana.souza@seed.vanep.com.br "$FABIO_DRIVER")
CONV_BRUNO=$(open_conversation bruno.lima@seed.vanep.com.br "$FABIO_DRIVER")
CONV_CARLA=$(open_conversation carla.nunes@seed.vanep.com.br "$GUSTAVO_DRIVER")
echo "tokens and conversations ok"

table "GET /api/conversations/{token}/messages?after= (delta sync)"
declare -a M
for n in 1 2 3 4 5; do
  sender=$ANA
  if (( n % 2 == 0 )); then sender=$FABIO; fi
  request POST "/api/conversations/$CONV_ANA/messages" "$sender" "{\"body\":\"message $n\"}"
  [[ $RESP_STATUS == 201 ]] || fail "setup message $n" "HTTP 201" "HTTP $RESP_STATUS"
  M[$n]=$(jq -r .token <<<"$RESP_BODY")
done
request GET "/api/conversations/$CONV_ANA/messages?after=${M[2]}" "$ANA"
expect D1 "the client syncs after m2: m3, m4, m5 oldest first" 200 '(map(.body) == ["message 3","message 4","message 5"]) and (.[0] | has("token") and has("sender") and has("sentAt"))'
request GET "/api/conversations/$CONV_ANA/messages?after=${M[2]}" "$FABIO"
expect D2 "the driver gets the same delta" 200 'map(.body) == ["message 3","message 4","message 5"]'
request GET "/api/conversations/$CONV_ANA/messages?after=${M[5]}" "$ANA"
expect D3 "after the latest message nothing is returned" 200 '. == []'
request GET "/api/conversations/$CONV_ANA/messages?after=${M[1]}" "$ANA"
expect D4 "after the first message returns the other four" 200 'length == 4 and .[0].body == "message 2" and .[3].body == "message 5"'

sql "insert into conversation_message (token, conversation_id, sender, body, sent_at)
     select 'qabulk' || lpad(n::text, 4, '0'), c.id, 'CLIENT', 'bulk ' || n, now() + (n || ' seconds')::interval
     from conversation c, generate_series(1, 150) n where c.token = '$CONV_CARLA'"
request GET "/api/conversations/$CONV_CARLA/messages?after=qabulk0000" "$CARLA"
expect D5 "an anchor that does not exist in this conversation" 404
request GET "/api/conversations/$CONV_CARLA/messages?size=1&page=149" "$CARLA"
FIRST_BULK=$(jq -r '.content[0].token' <<<"$RESP_BODY")
request GET "/api/conversations/$CONV_CARLA/messages?after=$FIRST_BULK" "$CARLA"
expect D6 "the delta is capped at 100, oldest first" 200 'length == 100 and .[0].body == "bulk 2" and .[99].body == "bulk 101"'
LAST_OF_FIRST_CALL=$(jq -r '.[99].token' <<<"$RESP_BODY")
request GET "/api/conversations/$CONV_CARLA/messages?after=$LAST_OF_FIRST_CALL" "$CARLA"
expect D7 "the next call returns the remaining 49" 200 'length == 49 and .[0].body == "bulk 102" and .[48].body == "bulk 150"'

sql "insert into conversation_message (token, conversation_id, sender, body, sent_at)
     select 'qasame' || n, c.id, 'CLIENT', 'same instant ' || n, timestamptz '2030-01-01 10:00:00+00'
     from conversation c, generate_series(1, 3) n where c.token = '$CONV_BRUNO'"
request GET "/api/conversations/$CONV_BRUNO/messages?after=qasame1" "$BRUNO"
expect D8 "messages sent at the same instant: after the first returns the next two in order" 200 'map(.body) == ["same instant 2","same instant 3"]'
request GET "/api/conversations/$CONV_BRUNO/messages?after=qasame2" "$BRUNO"
expect D9 "...and after the second only the third, none skipped or repeated" 200 'map(.body) == ["same instant 3"]'

request GET "/api/conversations/$CONV_ANA/messages?after=qabulk0001" "$ANA"
expect D10 "an anchor that belongs to another conversation" 404
request GET "/api/conversations/$CONV_ANA/messages?after=" "$ANA"
expect D11 "an empty anchor" 404
request GET "/api/conversations/$CONV_ANA/messages?after=nope" "$ANA"
expect D12 "an unknown anchor" 404 '.message == "Mensagem não encontrada." or (tostring | contains("Mensagem não encontrada"))'
request GET "/api/conversations/$CONV_ANA/messages?after=${M[1]}&after=${M[2]}" "$ANA"
expect D13 "the anchor repeated twice is not a valid token" 404
request GET "/api/conversations/$CONV_ANA/messages?after=%27%20or%20%271%27%3D%271" "$ANA"
expect D14 "an injection-looking anchor is just an unknown token" 404
request GET "/api/conversations/$CONV_ANA/messages?after=${M[2]}" "$BRUNO"
expect D15 "another client cannot sync a conversation" 403
request GET "/api/conversations/$CONV_ANA/messages?after=${M[2]}" "$GUSTAVO"
expect D16 "another driver cannot sync it either" 403
request GET "/api/conversations/doesnotexist/messages?after=${M[2]}" "$ANA"
expect D17 "an unknown conversation is forbidden, not leaked as not found" 403
request GET "/api/conversations/$CONV_ANA/messages?after=${M[2]}" ""
expect D18 "no token" 401
request GET "/api/conversations/$CONV_ANA/messages?after=${M[2]}" "not-a-jwt"
expect D19 "an invalid token" 401
request POST "/api/conversations/$CONV_ANA/messages?after=${M[2]}" "$ANA" '{"body":"post with after"}'
expect D20 "the after parameter does not turn a POST into a sync" 201 '.body == "post with after"'
request GET "/api/conversations/$CONV_ANA/messages" "$ANA"
expect D21 "without after the history keeps its paged shape" 200 '.totalElements == 6 and (.content | length == 6) and .content[0].body == "post with after"'

echo
echo "== WebSocket /api/ws"
BASE_URL="$BASE_URL" ANA="$ANA" BRUNO="$BRUNO" FABIO="$FABIO" GUSTAVO="$GUSTAVO" \
  CONV_ANA="$CONV_ANA" CONV_BRUNO="$CONV_BRUNO" node "$SCRIPT_DIR/realtime.mjs"
REALTIME_PASSED=$(cat "${TMPDIR:-/tmp}/chat-realtime-connection.count")

echo
echo "ALL PASSED: $((PASSED + REALTIME_PASSED)) scenarios ($PASSED HTTP, $REALTIME_PASSED realtime)"
