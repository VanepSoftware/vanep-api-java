#!/usr/bin/env bash
# Rule 55 QA for VAN-87 (caller-uid-identity).
# Runs against a live API backed by a throwaway PostgreSQL and Mailpit.
# Never point it at a shared database: it mutates seeded users and inserts synthetic rows.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
# shellcheck source=../lib.sh
source "$SCRIPT_DIR/../lib.sh"

MAILPIT_URL="${MAILPIT_URL:-http://localhost:8025}"
DRIVER_A_OLD="fabio.teixeira@seed.vanep.com.br"
DRIVER_A_NEW="fabio.novo.van87@seed.vanep.com.br"
CLIENT_OLD="ana.souza@seed.vanep.com.br"
CLIENT_NEW="ana.nova.van87@seed.vanep.com.br"

cleanup() {
  rm -f "$BODY_FILE"
}
trap cleanup EXIT

login_pair() {
  local response
  response=$(curl -s -X POST "$BASE_URL/oauth2/token" \
    -d "grant_type=urn:vanep:params:oauth:grant-type:password" \
    --data-urlencode "username=$1" -d "password=$SEED_PASSWORD" -d "client_id=$MOBILE_CLIENT_ID")
  jq -e '.access_token and .refresh_token' <<<"$response" >/dev/null || {
    echo "SETUP FAIL | login_pair $1 | $response" >&2
    exit 1
  }
  echo "$response"
}

refresh_mobile() {
  RESP_STATUS=$(curl -s -o "$BODY_FILE" -w '%{http_code}' -X POST "$BASE_URL/oauth2/token" \
    -d "grant_type=refresh_token" \
    --data-urlencode "refresh_token=$1" \
    -d "client_id=$MOBILE_CLIENT_ID")
  RESP_BODY=$(cat "$BODY_FILE")
}

wait_verification_token() {
  local recipient=$1 msg_id="" token=""
  for _ in $(seq 1 30); do
    msg_id=$(curl -s "$MAILPIT_URL/api/v1/search?query=to:$recipient" | jq -r '.messages[0].ID // empty')
    if [[ -n $msg_id ]]; then
      token=$(curl -s "$MAILPIT_URL/api/v1/message/$msg_id" | jq -r '.Text + " " + .HTML' \
        | grep -oE 'verify-email\?token=[^"&[:space:]<]+' | head -1 | sed 's/verify-email?token=//')
      if [[ -n $token ]]; then
        echo "$token"
        return 0
      fi
    fi
    sleep 0.5
  done
  echo "SETUP FAIL | verification e-mail for $recipient did not arrive in Mailpit" >&2
  exit 1
}

png_file() {
  local f
  f="$(mktemp).png"
  printf '\x89PNG\r\n\x1a\n\0\0\0\rIHDR\0\0\0\x01\0\0\0\x01\x08\x06\0\0\0\x1f\x15\xc4\x89\0\0\0\rIDATx\x9cc\xf8\x0f\0\0\x01\x01\0\x05\x18\xd8N\0\0\0\0IEND\xaeB`\x82' >"$f"
  echo "$f"
}

# Clear Mailpit so old runs do not match
curl -s -X DELETE "$MAILPIT_URL/api/v1/messages" >/dev/null || true

table "1. Troca de e-mail do motorista A e uso do token antigo"

DRIVER_A_TOKENS=$(login_pair "$DRIVER_A_OLD")
DRIVER_A_ACCESS=$(jq -r '.access_token' <<<"$DRIVER_A_TOKENS")
DRIVER_A_REFRESH=$(jq -r '.refresh_token' <<<"$DRIVER_A_TOKENS")
DRIVER_A_UID=$(claims "$DRIVER_A_ACCESS" | jq -r '.uid')
DRIVER_A_SUB=$(claims "$DRIVER_A_ACCESS" | jq -r '.sub')
DRIVER_A_DRIVER_TOKEN=$(sql "select d.token from driver d join users u on u.id = d.user_id where u.token = '$DRIVER_A_UID'")

check "1.1" "Token inicial tem sub = e-mail antigo e uid preenchido" "$DRIVER_A_OLD" "$DRIVER_A_SUB"

request POST "/api/user/me/email-change" "$DRIVER_A_ACCESS" "{\"email\":\"$DRIVER_A_NEW\"}"
expect "1.2" "Solicitar troca de e-mail do motorista A" 204

VERIFY_TOKEN=$(wait_verification_token "$DRIVER_A_NEW")
VERIFY_STATUS=$(curl -s -o /dev/null -w '%{http_code}' "$BASE_URL/verify-email?token=$VERIFY_TOKEN")
check "1.3" "Confirmar link de verificação no Mailpit" "302" "$VERIFY_STATUS"

STORED_EMAIL=$(sql "select email from users where token = '$DRIVER_A_UID'")
check "1.4" "users.email promovido para o novo e-mail" "$DRIVER_A_NEW" "$STORED_EMAIL"

request GET "/api/driver-cnhs" "$DRIVER_A_ACCESS"
expect "1.5" "GET /api/driver-cnhs com token antigo (sub velho)" 200 'type == "array"'

# Remove any pending CNH for A so POST /api/driver-cnhs exercises the 201 creation path
sql "update driver_cnh set deleted_at = now() where driver_id = (select id from driver where token = '$DRIVER_A_DRIVER_TOKEN') and status = 'PENDING' and deleted_at is null" >/dev/null
CNH_IMG=$(png_file)
RESP_STATUS=$(curl -s -o "$BODY_FILE" -w '%{http_code}' -X POST "$BASE_URL/api/driver-cnhs" \
  -H "Authorization: Bearer $DRIVER_A_ACCESS" -F "file=@$CNH_IMG;type=image/png")
RESP_BODY=$(cat "$BODY_FILE")
rm -f "$CNH_IMG"
expect "1.6" "POST /api/driver-cnhs com token antigo cria CNH para A" 201 ".driverToken == \"$DRIVER_A_DRIVER_TOKEN\""

request GET "/api/assistants" "$DRIVER_A_ACCESS"
expect "1.7" "GET /api/assistants com token antigo" 200 'type == "array"'

request GET "/api/vehicles/me" "$DRIVER_A_ACCESS"
expect "1.8" "GET /api/vehicles/me com token antigo" 200 'type == "array"'

table "2. Reaproveitamento do e-mail antigo por outro motorista B"

# Sign up driver B taking A's old email (freed by the email change)
request POST "/api/auth/signup/driver" "" \
  "{\"name\":\"Motorista B\",\"email\":\"$DRIVER_A_OLD\",\"password\":\"SenhaForte1!\",\"document\":\"73829164050\",\"phone\":\"11987654329\",\"acceptTerms\":true}"
expect "2.1" "Cadastro de motorista B com o e-mail antigo de A" 201 ".email == \"$DRIVER_A_OLD\""

DRIVER_B_UID=$(sql "select token from users where email = '$DRIVER_A_OLD' and deleted_at is null")
sql "update users set verified = true where token = '$DRIVER_B_UID'" >/dev/null
DRIVER_B_TOKENS=$(curl -s -X POST "$BASE_URL/oauth2/token" \
  -d "grant_type=urn:vanep:params:oauth:grant-type:password" \
  --data-urlencode "username=$DRIVER_A_OLD" --data-urlencode "password=SenhaForte1!" -d "client_id=$MOBILE_CLIENT_ID")
DRIVER_B_ACCESS=$(jq -r '.access_token' <<<"$DRIVER_B_TOKENS")

sql "update driver_cnh set deleted_at = now() where driver_id = (select id from driver where token = '$DRIVER_A_DRIVER_TOKEN') and status = 'PENDING' and deleted_at is null" >/dev/null
CNH_IMG=$(png_file)
RESP_STATUS=$(curl -s -o "$BODY_FILE" -w '%{http_code}' -X POST "$BASE_URL/api/driver-cnhs" \
  -H "Authorization: Bearer $DRIVER_A_ACCESS" -F "file=@$CNH_IMG;type=image/png")
RESP_BODY=$(cat "$BODY_FILE")
rm -f "$CNH_IMG"
expect "2.2" "POST /api/driver-cnhs com token antigo de A cria CNH em A (não em B)" 201 ".driverToken == \"$DRIVER_A_DRIVER_TOKEN\""

request GET "/api/driver-cnhs" "$DRIVER_B_ACCESS"
expect "2.3" "Motorista B continua com 0 CNHs" 200 'length == 0'

table "3. Refresh após troca de e-mail e reaproveitamento"

refresh_mobile "$DRIVER_A_REFRESH"
expect "3.1" "Refresh de A responde 200 com novo access_token" 200 '.access_token != null'

REFRESHED_ACCESS=$(jq -r '.access_token' <<<"$RESP_BODY")
REFRESHED_CLAIMS=$(claims "$REFRESHED_ACCESS")
REFRESHED_UID=$(jq -r '.uid' <<<"$REFRESHED_CLAIMS")
REFRESHED_PERMS_COUNT=$(jq -r '.permissions | length' <<<"$REFRESHED_CLAIMS")

check "3.2" "Token renovado mantém o uid de A (nunca o de B)" "$DRIVER_A_UID" "$REFRESHED_UID"
check "3.3" "Token renovado traz as permissions de A" "true" "$( (( REFRESHED_PERMS_COUNT > 0 )) && echo true || echo false )"

table "4. Fluxo do cliente (dependentes e avaliação) após troca de e-mail"

CLIENT_TOKENS=$(login_pair "$CLIENT_OLD")
CLIENT_ACCESS=$(jq -r '.access_token' <<<"$CLIENT_TOKENS")
CLIENT_UID=$(claims "$CLIENT_ACCESS" | jq -r '.uid')

request POST "/api/user/me/email-change" "$CLIENT_ACCESS" "{\"email\":\"$CLIENT_NEW\"}"
expect "4.1" "Solicitar troca de e-mail do cliente" 204

CLIENT_VERIFY=$(wait_verification_token "$CLIENT_NEW")
CLIENT_VERIFY_STATUS=$(curl -s -o /dev/null -w '%{http_code}' "$BASE_URL/verify-email?token=$CLIENT_VERIFY")
check "4.2" "Confirmar link de verificação do cliente" "302" "$CLIENT_VERIFY_STATUS"

request GET "/api/dependent" "$CLIENT_ACCESS"
expect "4.3" "GET /api/dependent com token antigo" 200 'type == "array"'

request POST "/api/dependent" "$CLIENT_ACCESS" '{"name":"Dependente QA VAN-87"}'
expect "4.4" "POST /api/dependent com token antigo" 201 '.token != null'
DEP_TOKEN=$(jq -r '.token' <<<"$RESP_BODY")

request PATCH "/api/dependent/$DEP_TOKEN" "$CLIENT_ACCESS" '{"name":"Dependente QA Atualizado"}'
expect "4.5" "PATCH /api/dependent/{token} com token antigo" 200 '.name == "Dependente QA Atualizado"'

request DELETE "/api/dependent/$DEP_TOKEN" "$CLIENT_ACCESS"
expect "4.6" "DELETE /api/dependent/{token} com token antigo" 204

request POST "/api/dependent/$DEP_TOKEN/restore" "$CLIENT_ACCESS"
expect "4.7" "POST /api/dependent/{token}/restore com token antigo" 200 ".token == \"$DEP_TOKEN\""

request GET "/api/driver-ratings/status?driverToken=$DRIVER_A_DRIVER_TOKEN" "$CLIENT_ACCESS"
expect "4.8" "GET /api/driver-ratings/status com token antigo" 200 'has("rated") and has("canRate")'

ADMIN_ACCESS=$(login "$ADMIN_EMAIL")
ADMIN_NEW="admin.van87@vanep.com.br"
request POST "/api/user/me/email-change" "$ADMIN_ACCESS" "{\"email\":\"$ADMIN_NEW\"}"
expect "4.9" "Solicitar troca de e-mail do admin" 204
ADMIN_VERIFY=$(wait_verification_token "$ADMIN_NEW")
ADMIN_VERIFY_STATUS=$(curl -s -o /dev/null -w '%{http_code}' "$BASE_URL/verify-email?token=$ADMIN_VERIFY")
check "4.10" "Confirmar link de verificação do admin" "302" "$ADMIN_VERIFY_STATUS"
request GET "/api/vehicles" "$ADMIN_ACCESS"
expect "4.11" "GET /api/vehicles com token antigo do admin" 200 'type == "array"'
request POST "/api/vehicles" "$ADMIN_ACCESS" \
  "{\"driverToken\":\"$DRIVER_A_DRIVER_TOKEN\",\"plate\":\"VNP8A73\",\"brand\":\"Fiat\",\"model\":\"Ducato\",\"manufactureYear\":2024,\"color\":\"Branca\",\"capacity\":15}"
expect "4.12" "POST /api/vehicles com token antigo do admin" 201 ".driverToken == \"$DRIVER_A_DRIVER_TOKEN\""

table "5. Mau uso e recusas de refresh"

request GET "/api/vehicles" ""
expect "5.1" "GET /api/vehicles sem token retorna 401" 401

request GET "/api/vehicles" "invalid.jwt.token"
expect "5.2" "GET /api/vehicles com token inválido retorna 401" 401

# Refresh of a removed (soft-deleted) account must fail with invalid_grant
DRIVER_B_REFRESH=$(jq -r '.refresh_token' <<<"$DRIVER_B_TOKENS")
sql "update users set deleted_at = now() where token = '$DRIVER_B_UID'" >/dev/null
refresh_mobile "$DRIVER_B_REFRESH"
expect "5.3" "Refresh de conta removida retorna 400 invalid_grant" 400 '.error == "invalid_grant"'

# Plant an authorization whose principal is email-only (legacy format without VanepUserDetails)
LEGACY_AUTH_ID="qa-van87-legacy-auth"
LEGACY_REFRESH="qa-van87-legacy-refresh-token"
LEGACY_REG_CLIENT=$(sql "select registered_client_id from oauth2_authorization limit 1")
LEGACY_ATTRS='{"@class":"java.util.Collections$UnmodifiableMap","java.security.Principal":{"@class":"org.springframework.security.authentication.UsernamePasswordAuthenticationToken","authorities":["java.util.Collections$UnmodifiableRandomAccessList",[{"@class":"org.springframework.security.core.authority.SimpleGrantedAuthority","authority":"ROLE_DRIVER"}]],"details":null,"authenticated":true,"principal":"'"$DRIVER_A_NEW"'","credentials":null}}'
sql "insert into oauth2_authorization (id, registered_client_id, principal_name, authorization_grant_type, authorized_scopes, attributes, access_token_value, access_token_issued_at, access_token_expires_at, access_token_type, refresh_token_value, refresh_token_issued_at, refresh_token_expires_at) values ('$LEGACY_AUTH_ID', '$LEGACY_REG_CLIENT', '$DRIVER_A_NEW', 'urn:vanep:params:oauth:grant-type:password', 'read,write', '$LEGACY_ATTRS', 'qa-legacy-access', now(), now() + interval '5 minutes', 'Bearer', '$LEGACY_REFRESH', now(), now() + interval '1 day')" >/dev/null
refresh_mobile "$LEGACY_REFRESH"
expect "5.4" "Refresh de autorização com principal só de e-mail retorna 400 invalid_grant" 400 '.error == "invalid_grant"'

echo
echo "All $PASSED scenarios passed."
