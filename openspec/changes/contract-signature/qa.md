# QA — contract-signature (constitution rule 55)

Run from `VAN-32/7-signature-review-adjustments`. Run date: 2026-12-04. These runs were made again on PR 7 against the real sandbox, with the signatures made in the browser:

| Run | Result |
|---|---|
| closing | 68/68 |
| sending (five steps) | 28/28 |
| signing, webhook | 34/34 |
| signing, sweep | 20/20 |
| refusing | 8/8 |
| notifying, cancelled | 18/18 |
| notifying, signed | 11/11 |

Every e-mail went to Mailpit and every push stopped before leaving the host, so delivery to a device was not tested. The tables of PRs 1 and 2 and the regression runs below were not made again on PR 7.

## How to run

Tokens come from the mobile password grant (`urn:vanep:params:oauth:grant-type:password` on `/oauth2/token`, client `vanep-mobile`, seed password `password`). The SQL checks go through `docker exec <container> psql -U vanep -d vanep -Atqc "<query>"`.

### PR 1 — V90 over generated contracts

The run needs a throwaway database whose contracts were generated before this change, so the migration runs over real documents. It writes only inside transactions that are rolled back. PR 1 delivers no endpoint: the API is used to apply the migration and to read a contract through the new mapping.

```bash
# 1. Throwaway Postgres (container vanep-van32-qa-db), seeded by the API of `main` (V88) on 8083: seed
#    and worker on, Places pointed at the stub of the service-request-proposal QA (its step 2), mail
#    and the expiry sweep off. Wait for the seeded document to be READY.
# 2. Before this branch's migration: keep a copy of the existing documents
docker exec vanep-van32-qa-db psql -U vanep -d vanep -c \
  "create table qa_document_before as select * from contract_document"
# 3. Restart on this branch (Flyway applies V90 over the generated contracts) and run the PR 1
#    scenarios below with curl, jq and psql
```

### PR 2 — the adapter against the real sandbox

A small Java program runs the adapter with the classes of the built jar (`jar xf target/vanep-0.0.1-SNAPSHOT.jar`, then `java -cp "BOOT-INF/classes:BOOT-INF/lib/*"`), without API or database, with `AUTENTIQUE_API_TOKEN`, `QA_CLIENT_EMAIL` and `QA_DRIVER_EMAIL`. It creates one sandbox document, which e-mails the first signer, and deletes it at the end. It takes about a minute, because Autentique accepts 10 requests per minute.

### PR 3 — the sending, in five steps

Each step runs against the API of PR 1's setup restarted with these settings. `sending-off` runs on its own throwaway database; the other four share a new one. From `sending-down` on, the seeded e-mails of the contract's client and driver are replaced by `QA_CLIENT_EMAIL` and `QA_DRIVER_EMAIL` before anything reaches the provider, and the seed stays off so it does not bring them back. `sending-recovered` deletes the sandbox document at the end.

| step | `VANEP_SIGNATURE_ENABLED` | `AUTENTIQUE_API_URL` | `VANEP_SEED_ENABLED` |
|---|---|---|---|
| sending-off | `false` | (any) | `true` |
| sending-down | `true` | `http://localhost:1` | `true` |
| sending-up | `true` | (default) | `false` |
| sending-forgotten | `true` | `http://localhost:1` | `false` |
| sending-recovered | `true` | (default) | `false` |

### PRs 4 to 6 — one contract signed in the real sandbox

These runs share one throwaway environment: one seeded contract sent to the real sandbox, with the e-mails of a real person (`QA_CLIENT_EMAIL`, `QA_DRIVER_EMAIL`) as its two parties. They need docker, curl, jq, Java 25 and ports 8080, 5439, 6390 and 8099. From the repository root:

```bash
./mvnw -DskipTests package
export QA_CLIENT_EMAIL=... QA_DRIVER_EMAIL=...
set -a; . ./.env; set +a   # AUTENTIQUE_API_TOKEN and AUTENTIQUE_WEBHOOK_SECRETS
docker run -d --rm --name vanep-qa-signing-db -p 5439:5432 -e POSTGRES_USER=vanep \
  -e POSTGRES_PASSWORD=vanep -e POSTGRES_DB=vanep postgres:17-alpine
docker run -d --rm --name vanep-qa-signing-redis -p 6390:6379 redis:8-alpine
# The Places stub of the service-request-proposal QA (its step 2), on port 8099 instead of 18090
sql() { docker exec vanep-qa-signing-db psql -U vanep -d vanep -Atqc "$1"; }

# api [VARIABLE=value...]: the API on 8080; the last value of a variable wins
api() {
  env -i PATH="$PATH" HOME="$HOME" SPRING_PROFILES_ACTIVE=local SERVER_PORT=8080 \
    POSTGRES_HOST=localhost POSTGRES_PORT=5439 POSTGRES_DB=vanep POSTGRES_USER=vanep POSTGRES_PASSWORD=vanep \
    REDIS_HOST=localhost REDIS_PORT=6390 MEDIA_STORAGE_ROOT=/tmp/vanep-qa-signing/media VANEP_MAIL_ENABLED=false \
    MANAGEMENT_HEALTH_MAIL_ENABLED=false EXPIRY_SWEEP_ENABLED=false VANEP_RATE_LIMIT_ENABLED=false \
    GOOGLE_PLACES_BASE_URL=http://localhost:8099 GOOGLE_PLACES_API_KEY=qa GOOGLE_PLACES_RATE_LIMIT_ENABLED=false \
    VIACEP_BASE_URL=http://localhost:1 VANEP_OAUTH_CLIENT_SECRET=qa GOOGLE_CLIENT_ID=qa GOOGLE_CLIENT_SECRET=qa \
    VANEP_SIGNATURE_ENABLED=true AUTENTIQUE_SANDBOX=true AUTENTIQUE_API_TOKEN="$AUTENTIQUE_API_TOKEN" \
    AUTENTIQUE_WEBHOOK_SECRETS="$AUTENTIQUE_WEBHOOK_SECRETS" VANEP_SEED_ENABLED=false \
    VANEP_OAUTH_ACCESS_TOKEN_TTL_MINUTES=60 "$@" \
    "${JAVA_HOME:+$JAVA_HOME/bin/}java" -jar target/vanep-0.0.1-SNAPSHOT.jar >>/tmp/vanep-qa-signing/api.log 2>&1 &
  API_PID=$!
}
mkdir -p /tmp/vanep-qa-signing

# 1. Seed with the provider unreachable, so nothing is sent to the seeded e-mails
api VANEP_SEED_ENABLED=true AUTENTIQUE_API_URL=http://localhost:1
until [[ $(sql "select count(*) from contract_document where signature_send_job_token is not null") == 1 ]]; do sleep 2; done
kill "$API_PID"; wait "$API_PID"
CONTRACT=$(sql "select c.token from contract c join contract_document d on d.contract_id = c.id")

# 2. The real person's e-mails in place of the seeded ones
PARTY="select p.user_id from contract c join client_driver l on l.id = c.client_driver_id"
sql "update users set email = '$QA_CLIENT_EMAIL' where id = ($PARTY join client p on p.id = l.client_id where c.token = '$CONTRACT');
  update users set email = '$QA_DRIVER_EMAIL' where id = ($PARTY join driver p on p.id = l.driver_id where c.token = '$CONTRACT')"

# 3. Restart with the settings of the run (below) and send now
api <settings of the run>
sql "update jobs set run_at = now() where type = 'SEND_CONTRACT_FOR_SIGNATURE'"
until [[ $(sql "select signature_sent_at is not null from contract_document") == t ]]; do sleep 2; done

# 4. Run the scenarios of the run below, then clean up: the API, the containers and the sandbox document
kill "$API_PID"; wait "$API_PID"
docker rm -f vanep-qa-signing-db vanep-qa-signing-redis
#    Delete the sandbox document with the GraphQL mutation deleteDocument(id) on
#    https://api.autentique.com.br/v2/graphql. Delete /tmp/vanep-qa-signing after reading it: it has personal data.
```

The settings of each run:

| Run | PR | Settings in step 3 | Who signs |
|---|---|---|---|
| signing, webhook | 4 | none; also `ngrok http --url="$QA_TUNNEL_DOMAIN" 8080` | the person, as both parties |
| signing, sweep | 5 | `EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_RECONCILE_AFTER=PT1M` | the person, as both parties; only the sweep tells Vanep |
| closing | 5 | none; between its blocks the API restarts with the sweep at `PT15S` (`EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_SWEEP_INTERVAL=PT15S`), plus `VANEP_SIGNATURE_DEADLINE=PT2M`, `AUTENTIQUE_API_URL=http://localhost:1` or `VANEP_SIGNATURE_ENABLED=false`, and once with `SPRING_PROFILES_ACTIVE=prod`, signing off and no webhook secret; about 20 min | nobody |
| refusing | 5 | none | the person, as the client, then tries as the driver |
| notifying, cancelled | 6 | as below, with `VANEP_SIGNATURE_RECONCILE_AFTER=PT6H`; about 5 min | nobody |
| notifying, signed | 6 | as below, with `VANEP_SIGNATURE_RECONCILE_AFTER=PT1M` | the person, as the client and then as the driver |

`QA_TUNNEL_DOMAIN` is the ngrok domain registered in both Autentique webhook endpoints. In the webhook run the contract becomes `SIGNED` about a minute after the last signature; the final files are downloaded right after that signature and again five minutes later, and the stored ones must be the same as the later ones.

The notifying runs also need ports 1036 and 8036, for a throwaway Mailpit, and send the pushes to a Firebase account that does not exist, generated as in step 2 of the `fcm-push` QA, so they check the stored notification and that its push was tried:

```bash
docker run -d --rm --name vanep-qa-signing-mail -p 127.0.0.1:1036:1025 -p 127.0.0.1:8036:8025 axllent/mailpit:v1.27
# settings in step 3:
VANEP_MAIL_ENABLED=true MAIL_HOST=localhost MAIL_PORT=1036 FIREBASE_CREDENTIALS_PATH=<the generated service account> \
  EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT15S VANEP_SIGNATURE_SWEEP_INTERVAL=PT15S \
  VANEP_SIGNATURE_RECONCILE_AFTER=PT6H   # PT1M for "signed"
```

The e-mails are read from Mailpit's API on `http://localhost:8036/api/v1`.

## Regression and PostgreSQL checks

| Check | Result |
|---|---|
| `contract-generation` QA, on the same database after V91 (seeded from V86) | 173/173, again on PR 6 |
| `service-request-proposal` QA, on PRs 4 and 6 | 563/563 |
| `fcm-push` QA, on PR 6, with push disabled and with FCM unreachable | 61/61 and 62/62 |
| the PR 1 run, on PR 6 | 38/38 |
| sending, on PRs 6 and 7, against the real sandbox | 28/28 |
| closing, on PR 7, against the real sandbox | 68/68 |
| API startup on an empty PostgreSQL 17 | V1 to V91 applied |
| `ContractDocumentRepositoryTest` and `SignatureWebhookEventRepositoryTest` on PostgreSQL 17 instead of H2 | 22/22 |

## Results

### PR 1 — V90 on a database with generated contracts
| id | scenario | expected | result |
|---|---|---|---|
| M1 | V90 applied by Flyway | 1 | PASS |
| M1.1 | every document from before V90 is there, unchanged | t | PASS |
| M2 | no existing document got a signature or a cancellation | 0 | PASS |
| M3 | the API still reads the contract and its document | 200 | PASS |

### PR 1 — the document refuses impossible signature states
| id | scenario | expected | result |
|---|---|---|---|
| S1 | a whole sending | accepted | PASS |
| S2.provider | a sending without signature_provider | rejected by contract_document_signature_sent_check | PASS |
| S2.provider_document_id | a sending without signature_provider_document_id | rejected by contract_document_signature_sent_check | PASS |
| S2.sandbox | a sending without signature_sandbox | rejected by contract_document_signature_sent_check | PASS |
| S2.client_signature_id | a sending without signature_client_signature_id | rejected by contract_document_signature_sent_check | PASS |
| S2.driver_signature_id | a sending without signature_driver_signature_id | rejected by contract_document_signature_sent_check | PASS |
| S2.client_url | a sending without signature_client_url | rejected by contract_document_signature_sent_check | PASS |
| S2.driver_url | a sending without signature_driver_url | rejected by contract_document_signature_sent_check | PASS |
| S2.sent_at | a sending without signature_sent_at | rejected by contract_document_signature_sent_check | PASS |
| S3 | the send job token alone, before the sending | accepted | PASS |
| S4 | an unknown provider | rejected by contract_document_signature_provider_check | PASS |
| S5 | the driver signed and the client did not | rejected by contract_document_signature_order_check | PASS |
| S6 | both signed and finished | accepted | PASS |
| S7 | finished with only the client's signature | rejected by contract_document_signature_finished_check | PASS |
| S8 | a signed PDF pointing to a missing file | rejected by contract_document_signed_pdf_media_id_fkey | PASS |
| S9 | a PAdES pointing to a missing file | rejected by contract_document_pades_media_id_fkey | PASS |
| S10 | two documents with the same provider document | rejected by contract_document_signature_provider_document_key | PASS |

### PR 1 — the document refuses impossible cancellations
| id | scenario | expected | result |
|---|---|---|---|
| C1 | a deadline cancellation | accepted | PASS |
| C2 | a slot taken after both signed | accepted | PASS |
| C3 | a refusal with OTHER and a note | accepted | PASS |
| C4 | a cancel reason without its time | rejected by contract_document_cancelled_check | PASS |
| C5 | a cancellation time without its reason | rejected by contract_document_cancelled_check | PASS |
| C6 | an unknown cancel reason | rejected by contract_document_cancel_reason_check | PASS |
| C7 | a refusal reason on a document that was not cancelled | rejected by contract_document_refusal_check | PASS |
| C8 | a refusal reason on a deadline cancellation | rejected by contract_document_refusal_check | PASS |
| C9 | an unknown refusal reason | rejected by contract_document_refusal_reason_check | PASS |
| C10 | a note without a refusal reason | rejected by contract_document_refusal_note_check | PASS |
| C11 | a note on a reason other than OTHER | rejected by contract_document_refusal_note_check | PASS |
| C12 | a note at the limit of 280 characters | accepted | PASS |
| C13 | a note one character past the limit | rejected by character varying(280) | PASS |

### PR 1 — each webhook event is recorded once
| id | scenario | expected | result |
|---|---|---|---|
| W1 | the same event twice | rejected by signature_webhook_event_key | PASS |
| W2 | the same event twice, ignoring the repetition | accepted | PASS |
| W3 | an unknown provider | rejected by signature_webhook_event_provider_check | PASS |
| W4 | nothing was left behind by the checks | 0|0 | PASS |

### PR 2 — the adapter against the Autentique sandbox
| id | scenario | expected | result |
|---|---|---|---|
| A1 | a wrong key fails as permanent | permanent | PASS |
| A2 | a sandbox document is created, open for signing | true | PASS |
| A3 | the client signs first and the driver last | true | PASS |
| A4 | each signer gets a signing link | true | PASS |
| A5 | the state shows two signers and no signature | true | PASS |
| A6 | the document is found by its reference, only once | 1 | PASS |
| A7 | a cancelled document can no longer be signed | true | PASS |
| A8 | a deleted document reads as missing | true | PASS |

### PR 3 — signing off keeps the phase 3 behaviour
| id | scenario | expected | result |
|---|---|---|---|
| O1 | the printed contract asked for no sending | 0/ | PASS |
| O2 | the link is disabled | 409 | PASS |
| O3 | the retry is disabled | 409 | PASS |
| O4 | the admin still moves the contract to SIGNED | 200 | PASS |

### PR 3 — the provider is unreachable
| id | scenario | expected | result |
|---|---|---|---|
| D1 | the seeded contract asked for its own sending, which waits in the queue | 1 | PASS |
| D2 | the contract shows it was not sent | 200 | PASS |
| D3 | there is no link yet | 409 | PASS |
| D4 | the admin cannot send it twice | 409 | PASS |

### PR 3 and 7 — the network is back
| id | scenario | expected | result |
|---|---|---|---|
| U1 | the contract was sent without anyone acting, in the sandbox | AUTENTIQUE/t/0 | PASS |
| U2 | the contract awaits the client and shows no link | 200 | PASS |
| U3 | the client gets their link, with 48 h to sign | 200 | PASS |
| U4 | the driver waits | 409 | PASS |
| U5 | the admin never gets a signing link (S5) | 403 | PASS |
| U6 | another client is refused | 403 | PASS |
| U7 | no token is refused | 401 | PASS |
| U8 | an invalid token is refused | 401 | PASS |
| U9 | an unknown contract is refused | 403 | PASS |
| U10 | a sent contract is not sent again | 409 | PASS |
| U11 | a party cannot retry | 403 | PASS |
| U12 | the driver gets their own link after the client signs | 200 | PASS |
| U13 | the client's turn is over | 409 | PASS |

### PR 3 — Vanep forgets the document and the network drops again
| id | scenario | expected | result |
|---|---|---|---|
| F1 | the admin asks for the sending | 202 | PASS |
| F2 | the queue gave up and the contract is still unsent | 1/ | PASS |

### PR 3 — the retry finds the document instead of creating another
| id | scenario | expected | result |
|---|---|---|---|
| R1 | the admin retries the failed sending | 202 | PASS |
| R2 | the same provider document was recorded again | the same document id | PASS |
| R3 | the failure was cleared | 0 | PASS |
| R4 | Autentique has exactly one document of the contract | the same document id | PASS |
| R5 | the QA document was deleted | true | PASS |

### PR 4 — the webhook only trusts Autentique
| id | scenario | expected | result |
|---|---|---|---|
| W1 | a wrong signature is refused | 401 | PASS |
| W2 | a missing signature is refused | 401 | PASS |
| W3 | nothing was recorded nor queued | 0/0 | PASS |
| W4 | the first secret is accepted, even with a stale app token | 200 | PASS |
| W5 | the same event again is accepted | 200 | PASS |
| W6 | the repeated event was recorded once | 1 | PASS |
| W7 | the last secret is accepted | 200 | PASS |
| W8 | a production event is answered | 200 | PASS |
| W9 | an event of another type is answered | 200 | PASS |
| W10 | neither was recorded | 2 | PASS |
| W11 | an unknown document changes nothing | AWAITING_SIGNATURES | PASS |
| W12 | an event of a signature nobody made changes nothing | AWAITING_SIGNATURES/ | PASS |
| W13 | there is no signed PDF yet | 409 | PASS |
| W14 | the tunnel reaches the webhook | 401 | PASS |

### PR 4 — after a real signature
Run on 2026-12-04 in the real sandbox, signed by both parties in the browser: 34/34 with the webhook table above, again on PR 7. Both final files were already complete right after the last signature.

| id | scenario | expected | result |
|---|---|---|---|
| F0 | right after both signatures, the contract is finishing (PR 7) | AWAITING_SIGNATURES/FINISHING | PASS |
| F1 | the link is ACTIVE | ACTIVE | PASS |
| F2 | Autentique sent an event per signature and one at the end | document.finished 1, signature.accepted 2 | PASS |
| F3 | both files are stored | 2 | PASS |
| F4 | the signed PDF on disk has the recorded hash | same hash | PASS |
| F5 | the PAdES file has an embedded digital signature | yes | PASS |
| F6 | the client sees the contract signed | 200 | PASS |
| F7 | the client, the driver and the admin open the signed PDF | 200, same hash | PASS |
| F8 | another client is refused | 403 | PASS |
| F9 | no token is refused | 401 | PASS |
| F10 | no route serves the PAdES file | 404 | PASS |
| F11 | the original PDF is the same | same hash | PASS |
| F12 | what the webhooks carry about the signers is not in the log | 0 | PASS |
| F13 | a late event stores nothing again | 2/SIGNED | PASS |
| C1 | the stored signed PDF is the one Autentique serves 5 min later | same hash | PASS |
| C2 | the stored PAdES file is the one Autentique serves 5 min later | same hash | PASS |
| S1 | the second contract is cancelled for the taken slot | 200 | PASS |
| S2 | its signed PDF is kept and opens | 200, same hash | PASS |

### PR 5 — misuse of the refusal changes nothing
| id | scenario | expected | result |
|---|---|---|---|
| M1 | no token | 401 | PASS |
| M2 | an invalid token | 401 | PASS |
| M3 | another client | 403 | PASS |
| M4 | the admin is not a party | 403 | PASS |
| M5 | an unknown contract | 403 | PASS |
| M6 | no reason | 400 | PASS |
| M7 | an unknown reason | 400 | PASS |
| M8 | malformed JSON | 400 | PASS |
| M9 | the client with a reason of the driver | 422 | PASS |
| M10 | the driver with a reason of the client | 422 | PASS |
| M11 | another reason without a note | 422 | PASS |
| M12 | a note one character past the limit | 400 | PASS |
| M13 | the contract is unchanged | AWAITING_SIGNATURES/ | PASS |

### PR 5 — each party refuses
| id | scenario | expected | result |
|---|---|---|---|
| R1 | the client refuses, with a note at the limit | 200 | PASS |
| R2 | the driver sees the reason and not the note | 200 | PASS |
| R3 | the admin reads the note | 200 | PASS |
| R4 | the cancellation reached Autentique | 0 | PASS |
| R5 | Autentique no longer takes signatures | yes | PASS |
| R6 | a refused contract is not refused again | 409 | PASS |
| R7 | the client asks the same driver again for the same child | 201 | PASS |
| R8 | the request of the refused contract stays converted | 1 | PASS |
| R9 | the driver refuses twice at once, before the client signs, and only one counts | 200 409 | PASS |
| R10 | the refusal is the driver's | CANCELLED/DRIVER_REFUSED | PASS |
| R11 | the cancellation reached Autentique | 0 | PASS |

### PR 5 — the admin with signing on
| id | scenario | expected | result |
|---|---|---|---|
| A1 | the admin does not sign for the parties | 409 | PASS |
| A2 | a contract out for signature is not deleted | 409 | PASS |
| A3 | the contract is still there | 200 | PASS |
| A4 | the admin cancels | 200 | PASS |
| A5 | the cancellation reached Autentique | 0 | PASS |
| A6 | a cancelled contract is not cancelled again | 409 | PASS |
| A7 | the cancelled contract is deleted | 204 | PASS |
| A8 | a deleted contract is not deleted again | 404 | PASS |
| A9 | the deleted contract is restored for the next scenarios | 200 | PASS |

### PR 5 — the answer of the sending was lost
| id | scenario | expected | result |
|---|---|---|---|
| L1 | a contract whose document Vanep does not know is cancelled | 200 | PASS |
| L2 | the cancellation reached Autentique | 0 | PASS |
| L3 | the document was found at Autentique and blocked again | yes | PASS |

### PR 5 — each party has its own deadline (2 min here)
| id | scenario | expected | result |
|---|---|---|---|
| D1 | in time, the contract waits for the client | AWAITING_SIGNATURES/ | PASS |
| D2 | the client's deadline cancels it | CANCELLED/SIGNATURE_EXPIRED | PASS |
| D3 | the cancellation reached Autentique | 0 | PASS |
| D4 | long after the sending, the driver still has their own time | AWAITING_SIGNATURES/ | PASS |
| D5 | the driver's deadline cancels it | CANCELLED/SIGNATURE_EXPIRED | PASS |
| D6 | the cancellation reached Autentique | 0 | PASS |

### PR 5 — Autentique does not answer
| id | scenario | expected | result |
|---|---|---|---|
| N1 | nobody refuses | 503 | PASS |
| N2 | the admin does not cancel | 503 | PASS |
| N3 | an overdue contract is kept and tried again | AWAITING_SIGNATURES/ | PASS |
| N4 | the sweep cancels it once Autentique answers | CANCELLED/SIGNATURE_EXPIRED | PASS |
| N5 | the cancellation reached Autentique | 0 | PASS |

### PR 5 — the document is gone from Autentique
| id | scenario | expected | result |
|---|---|---|---|
| G1 | the document is deleted there | true | PASS |
| G2 | the sweep does not cancel it | AWAITING_SIGNATURES/ | PASS |
| G3 | the next rounds do not ask Autentique again | 1 | PASS |
| G4 | after the interval, they ask once more | 2 | PASS |
| G5 | nobody refuses it | 503 | PASS |
| G6 | the admin cancels it | 200 | PASS |
| G7 | the cancellation reached Autentique | 0 | PASS |

### PR 7 — signing off stops new sendings only; what was sent goes on
| id | scenario | expected | result |
|---|---|---|---|
| O1 | a contract sent before keeps its link | 200 | PASS |
| O3 | a contract sent before is not deleted | 409 | PASS |
| O4 | the admin does not sign a contract sent before | 409 | PASS |
| O5 | the admin cancels a contract sent before | 200 | PASS |
| O6 | the cancellation reached Autentique | 0 | PASS |
| O7 | Autentique blocked the document again | yes | PASS |
| O2 | a contract sent before still expires | CANCELLED/SIGNATURE_EXPIRED | PASS |
| O10 | the cancellation reached Autentique | 0 | PASS |
| O11 | a contract sent before can still be refused | 200 | PASS |
| O12 | the cancellation reached Autentique | 0 | PASS |
| O8 | the admin cancels a contract never sent | 200 | PASS |
| O9 | nobody is told and nothing is cancelled at Autentique | 22/0 | PASS |

### PR 4 — production with signing off and no webhook secret
| id | scenario | expected | result |
|---|---|---|---|
| P1 | an event without a signature | 401 | PASS |
| P2 | nothing is recorded | 0 | PASS |

### PR 5 — with a real signature: only the sweep tells Vanep
Signed by both parties in the browser, with no webhook: 20/20 in the signing run with the sweep, again on PR 7.

| id | scenario | expected | result |
|---|---|---|---|
| F0 | right after both signatures, the contract is finishing (PR 7) | AWAITING_SIGNATURES/FINISHING | PASS |
| F1 | the link is ACTIVE | ACTIVE | PASS |
| F2 | no webhook arrived: the sweep found the signatures | 0 | PASS |
| F3 | both files are stored | 2 | PASS |
| F4 | the signed PDF on disk has the recorded hash | same hash | PASS |
| F5 | the PAdES file has an embedded digital signature | yes | PASS |
| F6 | the client sees the contract signed | 200 | PASS |
| F7.CLIENT | opens the signed PDF | 200, same hash | PASS |
| F7.DRIVER | opens the signed PDF | 200, same hash | PASS |
| F7.ADMIN | opens the signed PDF | 200, same hash | PASS |
| F8 | another client is refused | 403 | PASS |
| F9 | no token is refused | 401 | PASS |
| F10 | no route serves the PAdES file | 404 | PASS |
| F11 | the original PDF is the same | 200, same hash | PASS |
| F12 | what the webhooks carry about the signers is not in the log | 0 | PASS |
| F13 | a late event stores nothing again | 2/SIGNED | PASS |
| C1 | the stored signed PDF is the one Autentique serves 5 min later | same hash | PASS |
| C2 | the stored PAdES file is the one Autentique serves 5 min later | same hash | PASS |
| S1 | the second contract is cancelled for the taken slot | 200 | PASS |
| S2 | its signed PDF is kept and opens | 200, same hash | PASS |

### PR 5 — with a real signature: the driver refuses after the client signed
Signed only as the client: 8/8 in the refusing run. After the refusal, the driver's link at Autentique opens a page that says the document does not exist, with no button to sign. The client, who had already signed, still sees the document.

| id | scenario | expected | result |
|---|---|---|---|
| R1 | Vanep has not heard of the signature yet | (empty) | PASS |
| R2 | the client can no longer refuse | 409 | PASS |
| R3 | the denied refusal recorded the signature | 200 | PASS |
| R4 | the driver refuses | 200 | PASS |
| R5 | Autentique no longer takes signatures | yes | PASS |
| L1 | the driver did not manage to sign | no | PASS |
| L2 | late news is accepted | 200 | PASS |
| L3 | the contract is still refused, without the driver's signature | CANCELLED/DRIVER_REFUSED/ | PASS |

### PR 7 — the parties learn that the contract fell, and why
| id | scenario | expected | result |
|---|---|---|---|
| C1 | the client refuses with a note | 200 | PASS |
| C1.1 | the driver gets one push: Contrato cancelado | O contrato com Fernanda Dias foi cancelado. | PASS |
| C1.2 | the driver gets one e-mail: Contrato cancelado | O contrato com Fernanda Dias foi cancelado. | PASS |
| C1.3 | and whoever refused is told nothing | 1/1 | PASS |
| C2 | a second refusal is denied | 409 | PASS |
| C2.1 | and tells nobody again | 1/1 | PASS |
| C3 | the driver refuses | 200 | PASS |
| C3.1 | the client gets one push: Contrato cancelado | O contrato com Helena Costa foi cancelado. Motivo: não há mais vaga na van. | PASS |
| C3.2 | the client gets one e-mail: Contrato cancelado | O contrato com Helena Costa foi cancelado. Motivo: não há mais vaga na van. | PASS |
| C3.3 | and whoever refused is told nothing | 1/1 | PASS |
| C4.1 | the client gets one push: Contrato cancelado | O contrato com Helena Costa foi cancelado. Motivo: o prazo para assinar terminou. | PASS |
| C4.2 | the driver gets one push: Contrato cancelado | O contrato com Fernanda Dias foi cancelado. Motivo: o prazo para assinar terminou. | PASS |
| C4.3 | the client gets one e-mail: Contrato cancelado | O contrato com Helena Costa foi cancelado. Motivo: o prazo para assinar terminou. | PASS |
| C4.4 | the driver gets one e-mail: Contrato cancelado | O contrato com Fernanda Dias foi cancelado. Motivo: o prazo para assinar terminou. | PASS |

### PR 6 — a notice that fails never holds the contract
| id | scenario | expected | result |
|---|---|---|---|
| E1 | the admin cancels while no e-mail can be sent | 200 | PASS |
| E2.CLIENT | the client gets one push: Contrato cancelado | O contrato com Helena Costa foi cancelado. Motivo: decisão da equipe Vanep. | PASS |
| E2.DRIVER | the driver gets one push: Contrato cancelado | O contrato com Fernanda Dias foi cancelado. Motivo: decisão da equipe Vanep. | PASS |
| E3 | both e-mails wait for a new attempt | 2 | PASS |

### PR 6 — with a real signature: the driver learns that it is their turn
Signed by both parties in the browser: 11/11 in the notifying run, signed, with the two tables below.

| id | scenario | expected | result |
|---|---|---|---|
| T1 | the driver gets one push: Contrato aguardando sua assinatura | Fernanda Dias assinou o contrato de transporte de Pedro. Revise e assine até 06/12 às 06:52 para confirmar a vaga. | PASS |
| T2 | no e-mail from Vanep, and nothing for the client | 1/0 | PASS |

### PR 6 — with a real signature: both parties learn that the contract is signed
| id | scenario | expected | result |
|---|---|---|---|
| S1.1 | the client gets one push: Contrato assinado | O contrato com Helena Costa foi assinado pelas duas partes. O transporte começa em 01/01/2027. | PASS |
| S1.2 | the driver gets one push: Contrato assinado | O contrato com Fernanda Dias foi assinado pelas duas partes. O transporte começa em 01/01/2027. | PASS |
| S1.3 | the client gets one e-mail: Contrato assinado | O contrato com Helena Costa foi assinado pelas duas partes. O transporte começa em 01/01/2027. | PASS |
| S1.4 | the driver gets one e-mail: Contrato assinado | O contrato com Fernanda Dias foi assinado pelas duas partes. O transporte começa em 01/01/2027. | PASS |
| S2 | a repeated event tells nobody again | 3/2 | PASS |

### PR 6 — with a real signature: the slot was taken by another contract
| id | scenario | expected | result |
|---|---|---|---|
| L1.1 | the client gets one push: Contrato cancelado | O contrato com Helena Costa foi cancelado. Motivo: a vaga já foi preenchida por outro contrato. | PASS |
| L1.2 | the driver gets one push: Contrato cancelado | O contrato com Fernanda Dias foi cancelado. Motivo: a vaga já foi preenchida por outro contrato. | PASS |
| L1.3 | the client gets one e-mail: Contrato cancelado | O contrato com Helena Costa foi cancelado. Motivo: a vaga já foi preenchida por outro contrato. | PASS |
| L1.4 | the driver gets one e-mail: Contrato cancelado | O contrato com Fernanda Dias foi cancelado. Motivo: a vaga já foi preenchida por outro contrato. | PASS |

### PR 7 — review adjustments and blocking `+` in account e-mails
Covered by the automated test suite (`./mvnw verify`: 3,206 tests passing, JaCoCo >= 75%, `NPlusOneRepositoryAuditTest` passing, `spotless:check` clean) and the PR 7 QA runs (signing, F0 `FINISHING`; notifying, cancelled; sending, U5/U9; closing, signing off).

| id | scenario | expected | result |
|---|---|---|---|
| R7.1 | `POST /api/auth/signup/client` with `ana+vanep@vanep.com` | 400 `validation.failed` (`user.email.plus_not_allowed`), user not persisted | PASS |
| R7.2 | `POST /api/user/me/email-change` with `maria+vanep@gmail.com` | 400 `validation.failed` (`user.email.plus_not_allowed`), `pendingEmail` unchanged | PASS |
| R7.3 | Bean validation on `AccountSignupForm`, `ClientUpdateRequestDTO` (`JsonNullable`) and `AssistantInviteCreateRequestDTO` with `+` | Violation `{user.email.plus_not_allowed}` | PASS |
| R7.4 | `DtoValidationContractTest` + `ErrorContractArchTest` + `./mvnw verify` | All 3,206 tests + coverage checks green | PASS |
