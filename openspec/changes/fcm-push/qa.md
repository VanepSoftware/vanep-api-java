# QA — fcm-push, VAN-18 (constitution rule 55)

Latest run: API built from `feat/VAN-18-fcm-push`, 2026-11-22, on a throwaway Postgres 17 with Flyway applying `V78__create_device_token.sql` and `V79__create_notification.sql` for real. Real tokens from the mobile password grant for a client (Ana), a driver (Fabio) and the admin.

- **Push disabled** (no `FIREBASE_CREDENTIALS_PATH`): **61/61 passed**.
- **Push enabled, FCM unreachable** (a generated service account whose `token_uri` is `http://localhost:1`, so no request leaves the host): **62/62 passed**.

In both modes the chat message is stored as an in-app notification (N1–N20): the notification does not depend on push. Real delivery to a device needs the project's service account and is not part of this run (see the PR).

History:
- The first run failed C1. Five simultaneous registrations of a new token returned one 500 (`duplicate key … device_token_fcm_token_active_key`). Registration now retries once in a new transaction, and the retry becomes an update.
- The first unreachable run failed P3. `sendEach` reports per-device failures in the batch instead of throwing, so a broken credential failed every push without a log line. Any failed device now logs a warning.
- The N section was added together with the `notification` table: 41/41 and 42/42 before it, 61/61 and 62/62 after.

## How to run

The run wipes `notification`, `device_token`, `conversation` and `conversation_message`, so it must only point at a throwaway database.

```bash
# 1. Throwaway Postgres (never the shared dev database)
docker run -d --rm --name vanep-van18-qa-db -e POSTGRES_USER=vanep -e POSTGRES_PASSWORD=vanep \
  -e POSTGRES_DB=vanep -p 127.0.0.1:5436:5432 postgres:17-alpine

# 2. Only for "push enabled, FCM unreachable": a service account with a fresh RSA key whose token
#    endpoint does not exist, so every send fails and nothing leaves the host
CREDENTIALS=/tmp/vanep-van18-service-account.json
key=$(openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 2>/dev/null | awk '{printf "%s\\n", $0}')
cat >"$CREDENTIALS" <<JSON
{
  "type": "service_account",
  "project_id": "vanep-qa",
  "private_key_id": "qa",
  "private_key": "$key",
  "client_email": "push@vanep-qa.iam.gserviceaccount.com",
  "client_id": "1",
  "token_uri": "http://localhost:1/token"
}
JSON

# 3. The API from the branch, on 8083, with the seed on. FIREBASE_CREDENTIALS_PATH is empty for
#    "push disabled" and "$CREDENTIALS" for "push enabled, FCM unreachable"
./mvnw -DskipTests package
set -a; . ./.env; set +a
SPRING_PROFILES_ACTIVE=local SERVER_PORT=8083 POSTGRES_PORT=5436 POSTGRES_USER=vanep \
  POSTGRES_PASSWORD=vanep POSTGRES_DB=vanep VANEP_MAIL_ENABLED=false VANEP_SIGNATURE_ENABLED=false \
  VANEP_SEED_ENABLED=true VANEP_OAUTH_ISSUER= MEDIA_STORAGE_ROOT=/tmp/vanep-van18-media \
  FIREBASE_CREDENTIALS_PATH= java -jar target/vanep-0.0.1-SNAPSHOT.jar

# 4. Run the scenarios below with curl and jq, once the log shows "Seed: trips created"

# 5. Clean up: stop the API, then
docker stop vanep-van18-qa-db
rm -f "$CREDENTIALS"
```

The run has two modes, each on a fresh database (steps 1 to 5 once per mode). **Push disabled:** `FIREBASE_CREDENTIALS_PATH` empty, and the app must still boot. **Push enabled, FCM unreachable:** `FIREBASE_CREDENTIALS_PATH` points to the service account of step 2.

It needs curl, jq, docker and openssl.

## Scenarios

Observed column: disabled run / unreachable run.

| id | scenario | request | expected | observed |
|---|---|---|---|---|
| **Authentication** | | | | |
| A1 | register without a token | POST/DELETE /api/devices | 401 | PASS / PASS |
| A2 | register with an invalid token | POST/DELETE /api/devices | 401 | PASS / PASS |
| A3 | unregister without a token | POST/DELETE /api/devices | 401 | PASS / PASS |
| A4 | rejected calls stored nothing | POST/DELETE /api/devices | 0 | PASS / PASS |
| **Register (happy path)** | | | | |
| R1 | client registers an Android device | POST /api/devices | 204 | PASS / PASS |
| R2 | the device belongs to the client | POST /api/devices | ana.souza@seed.vanep.com.br | PASS / PASS |
| R3 | registering again is idempotent | POST /api/devices | 204 | PASS / PASS |
| R4 | still one live row | POST /api/devices | 1 | PASS / PASS |
| R5 | platform follows the latest call | POST /api/devices | IOS | PASS / PASS |
| R6 | last_seen_at moved forward | POST /api/devices | t | PASS / PASS |
| R7 | driver registers a device | POST /api/devices | 204 | PASS / PASS |
| R8 | admin registers a web device | POST /api/devices | 204 | PASS / PASS |
| **Device changes hands** | | | | |
| H1 | driver signs in on the client's device | POST /api/devices | 204 | PASS / PASS |
| H2 | the device moved to the driver | POST /api/devices | fabio.teixeira@seed.vanep.com.br | PASS / PASS |
| H3 | no duplicate row | POST /api/devices | 1 | PASS / PASS |
| **Validation** | | | | |
| V1 | blank fcmToken | POST /api/devices | 400 | PASS / PASS |
| V2 | missing fcmToken | POST /api/devices | 400 | PASS / PASS |
| V3 | missing platform | POST /api/devices | 400 | PASS / PASS |
| V4 | unknown platform | POST /api/devices | 400 | PASS / PASS |
| V5 | platform of the wrong JSON type | POST /api/devices | 400 | PASS / PASS |
| V6 | fcmToken of the wrong JSON type | POST /api/devices | 400 | PASS / PASS |
| V7 | malformed JSON | POST /api/devices | 400 | PASS / PASS |
| V8 | fcmToken one past the 1024 limit | POST /api/devices | 400 | PASS / PASS |
| V9 | rejected bodies stored nothing | POST /api/devices | 0 | PASS / PASS |
| V10 | fcmToken exactly at the limit | POST /api/devices | 204 | PASS / PASS |
| **Concurrency** | | | | |
| C1 | five simultaneous registrations never fail with 5xx | 5× parallel POST /api/devices | no 5xx | PASS / PASS |
| C2 | and leave exactly one live row | 5× parallel POST /api/devices | 1 | PASS / PASS |
| **Unregister** | | | | |
| U1 | client unregisters a device that is no longer theirs | DELETE /api/devices/{fcmToken} | 204 | PASS / PASS |
| U2 | the driver's device is untouched | DELETE /api/devices/{fcmToken} | 1 | PASS / PASS |
| U3 | driver unregisters their device | DELETE /api/devices/{fcmToken} | 204 | PASS / PASS |
| U4 | no live row left | DELETE /api/devices/{fcmToken} | 0 | PASS / PASS |
| U5 | the row is soft deleted, not erased | DELETE /api/devices/{fcmToken} | 1 | PASS / PASS |
| U6 | unregistering twice is harmless | DELETE /api/devices/{fcmToken} | 204 | PASS / PASS |
| U7 | unregistering an unknown token is harmless | DELETE /api/devices/{fcmToken} | 204 | PASS / PASS |
| U8 | a removed token can be registered again | DELETE /api/devices/{fcmToken} | 204 | PASS / PASS |
| U9 | with a fresh live row | DELETE /api/devices/{fcmToken} | 1 | PASS / PASS |
| **Push on a business event** | | | | |
| P1 | the chat message is sent | POST /api/conversations/{token}/messages | 201 | PASS / PASS |
| P2 | disabled: startup warned that push is disabled · unreachable: startup did not warn: push is on | POST /api/conversations/{token}/messages | 1 / 0 | PASS / PASS |
| P3 | disabled: no push was attempted · unreachable: the FCM failure was logged after the response | POST /api/conversations/{token}/messages | 2 / 1 | PASS / PASS |
| P4 | unreachable only: the failure is logged on a push- pool thread | POST /api/conversations/{token}/messages | t | — / PASS |
| P5 | the driver's devices survive a failed or skipped push | POST /api/conversations/{token}/messages | 2 | PASS / PASS |
| P6 | the message was committed regardless of push | POST /api/conversations/{token}/messages | 200 | PASS / PASS |
| **In-app notifications** | | | | |
| N1 | the chat message was stored for the driver, push or not | (after P1) SQL | 1 | PASS / PASS |
| N2 | and not for the sender | (after P1) SQL | 0 | PASS / PASS |
| N3 | driver lists it | GET /api/notifications | 200 | PASS / PASS |
| N4 | the sender's list is empty | GET /api/notifications | 200 | PASS / PASS |
| N5 | listing without a token | GET /api/notifications | 401 | PASS / PASS |
| N6 | driver has one unread | GET /api/notifications/unread-count | 200 | PASS / PASS |
| N7 | another user cannot mark it read | POST /api/notifications/{token}/read | 403 | PASS / PASS |
| N8 | an unknown notification cannot be marked read | POST /api/notifications/qa-unknown/read | 403 | PASS / PASS |
| N9 | marking read without a token | POST /api/notifications/{token}/read | 401 | PASS / PASS |
| N10 | the refused calls left it unread | SQL | 1 | PASS / PASS |
| N11 | driver marks it read | POST /api/notifications/{token}/read | 204 | PASS / PASS |
| N12 | marking read twice is harmless | POST /api/notifications/{token}/read | 204 | PASS / PASS |
| N13 | and keeps the first read_at | SQL | first read_at | PASS / PASS |
| N14 | no unread left | GET /api/notifications/unread-count | 200 | PASS / PASS |
| N15 | a second message | POST /api/conversations/{token}/messages | 201 | PASS / PASS |
| N16 | and the driver's reply | POST /api/conversations/{token}/messages | 201 | PASS / PASS |
| N17 | client marks all of hers read | POST /api/notifications/read-all | 204 | PASS / PASS |
| N18 | the driver's new one is still unread | SQL | 1 | PASS / PASS |
| N19 | the client has none unread | SQL | 0 | PASS / PASS |
| N20 | the list pages, newest first | GET /api/notifications?page=0&size=1 | 200 | PASS / PASS |

Evidence from the unreachable run, after P1 returned 201:

```
WARN … [         push-1] b.c.v.n.service.PushNotificationService  : Push notification to user 7 failed on 2 of 2 devices.
```
