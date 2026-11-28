# QA — chat-realtime-connection (constitution rule 55)

Latest run: API built from `feat/VAN-108-chat-realtime-connection`, 2026-11-28, against a throwaway PostgreSQL 17 (Flyway ran every migration from scratch): **40/40 passed** (21 HTTP, 19 realtime), on three consecutive runs. The full output of the last run is in the PR (`van-108/qa-run.txt` on `pr-assets`).

The script stops at the first mismatch with a non-zero exit. That was checked by running a copy that expected `404` on D3: it failed on D3 with exit code 1.

## How to run

The script wipes the chat tables, so it must only point at a throwaway database.

```bash
# 1. Throwaway Postgres (never the shared dev database)
docker run -d --rm --name vanep-chat-rt-qa-db -e POSTGRES_USER=vanep -e POSTGRES_PASSWORD=vanep \
  -e POSTGRES_DB=vanep -p 127.0.0.1:5433:5432 postgres:17-alpine

# 2. The API from the branch, on 8081, with the seed on (clients, approved drivers, password "password")
./mvnw -DskipTests package
set -a; . ./.env; set +a
SPRING_PROFILES_ACTIVE=local SERVER_PORT=8081 POSTGRES_PORT=5433 POSTGRES_USER=vanep \
  POSTGRES_PASSWORD=vanep POSTGRES_DB=vanep VANEP_MAIL_ENABLED=false VANEP_SEED_ENABLED=true \
  VANEP_OAUTH_ISSUER= VANEP_CHAT_ENCRYPTION_KEY=$(openssl rand -hex 32) \
  java -jar target/vanep-0.0.1-SNAPSHOT.jar

# 3. The QA (needs curl, jq, docker and Node 22+). It takes about 2 minutes: R18 and R19 wait on heartbeats
QA_DB_CONTAINER=vanep-chat-rt-qa-db BASE_URL=http://localhost:8081 scripts/qa/chat-realtime-connection/qa.sh

# 4. Clean up
docker stop vanep-chat-rt-qa-db
```

Tokens come from the mobile password grant on `/oauth2/token`, so every request carries the real `uid` and the real permission bundles. Actors: clients Ana and Bruno (Bruno is an outsider to Ana's conversation) and Carla; drivers Fabio and Gustavo (Gustavo is an outsider to Fabio's conversations). The conversations are inserted by SQL, because they open with the first service request.

## Scenarios

### Delta sync — `GET /api/conversations/{token}/messages?after=`

| id | scenario | expected | observed |
|---|---|---|---|
| D1 | the client syncs after m2 | `[m3, m4, m5]`, oldest first | PASS |
| D2 | the driver gets the same delta | same list | PASS |
| D3 | after the latest message | `[]` | PASS |
| D4 | after the first message | the other four | PASS |
| D5 | an anchor that does not exist | 404 | PASS |
| D6 | 149 messages after the anchor | 100 returned, oldest first | PASS |
| D7 | next call from the last one returned | the remaining 49 | PASS |
| D8 | three messages at the same instant, after the first | the next two, in order | PASS |
| D9 | ...after the second | only the third (none skipped, none repeated) | PASS |
| D10 | an anchor of another conversation | 404 | PASS |
| D11 | empty `after=` | 404 | PASS |
| D12 | unknown anchor | 404 with the pt-BR message | PASS |
| D13 | `after` repeated twice | 404 | PASS |
| D14 | an injection-looking anchor | 404 | PASS |
| D15 | another client | 403 | PASS |
| D16 | another driver | 403 | PASS |
| D17 | unknown conversation | 403 | PASS |
| D18 | no token | 401 | PASS |
| D19 | invalid token | 401 | PASS |
| D20 | `POST` with `?after=` | 201, stored as a normal message | PASS |
| D21 | no `after` | paged shape unchanged | PASS |

### WebSocket — `/api/ws`

| id | scenario | expected | observed |
|---|---|---|---|
| R1 | handshake without a token | refused | PASS |
| R2 | handshake with an invalid token | refused | PASS |
| R3 | CONNECTED frame | `heart-beat:10000,10000` | PASS |
| R4 | driver subscribed to `/user/queue/conversation-events`, client sends | event with conversation token and the REST message | PASS |
| R5 | the sender's own session | receives the event | PASS |
| R6 | legacy topic subscriber | still gets the bare message | PASS |
| R7 | parties of other conversations and unrelated users | receive nothing | PASS |
| R8 | one subscription, two conversations | events of both | PASS |
| R9 | blank message (400) and outsider message (403) | nothing published on queue or topic | PASS |
| R10 | another user's queue by name | ERROR | PASS |
| R11 | the queue without `/user` | ERROR | PASS |
| R12 | another queue under `/user` | ERROR | PASS |
| R13 | nested path under the queue | ERROR | PASS |
| R14 | topic outside the conversations | ERROR | PASS |
| R15 | wildcard destination | ERROR | PASS |
| R16 | legacy topic of a conversation they are not part of | ERROR | PASS |
| R17 | `SEND` frame | ERROR, nothing delivered | PASS |
| R18 | client that sends no heartbeat | closed by the server (~32s) | PASS |
| R19 | client sending a heartbeat every 10s | still connected after 45s | PASS |

## Production chain (task 5.4)

**Not verified.** The path in production is Cloudflare → `cloudflared` → API, and the Nginx of VAN-113 is not in place yet. The checklist of what the proxy must preserve (WebSocket upgrade, timeouts above 10s, `CF-Connecting-IP`, `client_max_body_size`) is in VAN-113. This QA covers the API only, with no proxy in front.

## Notes

- The API log of the run holds two `ERROR` lines from `StompSubProtocolHandler: Failed to send message to clientInboundChannel`. They are the rejected `SEND` frames of R17, which is the behavior the spec asks for.
- The mobile side is covered by the `chat-realtime-connection` change of `vanep-mobile`.
