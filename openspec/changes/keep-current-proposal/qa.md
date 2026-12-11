# QA — VAN-127: keep the current proposal (constitution rule 55)

Run date: 2026-12-07. Result: **22/22 passed** (same run as `driver-seats-by-date`, 34/34 overall).

## How to run

The API ran from `feat/VAN-127-seats-by-start-date` and `feat/VAN-127-keep-current-proposal` combined in one local build (both phases touch the same flow), on `:8081`, with the job worker off, against a disposable `postgres:17-alpine` container loaded with a copy of the dev seed; Flyway applied V87..V92 on it (this migration was V92 then; it became V93 because `fix/VAN-127-assign-student-van` took V92). Tokens came from the mobile password grant on `/oauth2/token` for the seed driver (`gustavo.santos`), another driver (`helena.costa`) and the client (`ana.souza`). Requests used `curl` + `jq`; the helper script stays out of the repository (rule 55).

Setup done through SQL on the disposable database only: the seed's open adjustment on proposal v3 is answered first so the run starts with nothing pending, and the child's existing contract with another driver is cancelled so the acceptance can go through.

## Scenarios

| id | scenario | expected | result |
|---|---|---|---|
| K1 | no token | 401 | PASS |
| K2 | invalid token | 401 | PASS |
| K3 | the client cannot keep | 403 | PASS |
| K4 | another driver's proposal | 404 | PASS |
| K5 | unknown proposal | 404 | PASS |
| K6 | nothing pending yet | 409 | PASS |
| K7 | the refusal notified nobody | 0 | PASS |
| K8 | the client asks for an adjustment | 201 | PASS |
| K9 | the driver sees it pending | 200 | PASS |
| K10 | the driver keeps the terms | 200 | PASS |
| K11 | validity not renewed | 2026-12-09 01:08:59.23138+00 | PASS |
| K12 | the driver summary is no longer pending | 200 | PASS |
| K13 | the client summary is no longer pending | 200 | PASS |
| K14 | the client sees the answer | 200 | PASS |
| K15 | the client got one PROPOSAL_KEPT | 1 | PASS |
| K16 | the notice reads in Portuguese | 200 | PASS |
| K17 | keeping twice | 409 | PASS |
| K18 | no limit: a new request after keeping | 201 | PASS |
| K19 | the new request is pending again | 200 | PASS |
| K20 | two keeps at once answer once | 200 409 | PASS |
| K21 | nothing left pending | 0 | PASS |
| K22 | one notice per keep | 2 | PASS |

## Review fixes (2026-12-10): 13/13 passed

Same method: this branch alone against a disposable `postgres:17-alpine` loaded with a copy of the dev seed (Flyway applied V87..V92), mobile password grant tokens, job worker off. Seed proposal v3 was reopened and its validity set through SQL on the disposable database only. K11 of the run above (validity not renewed) now only holds when 24 hours or more are left.

| id | scenario | expected | result |
|---|---|---|---|
| R1 | keep without token | 401 | PASS |
| R2 | the client cannot keep | 403 | PASS |
| R3 | another driver's proposal | 404 | PASS |
| R4 | two keeps at once | 200 and 409 | PASS |
| R5 | less than 24h left is extended to 24h | 24h | PASS |
| R6 | the family summary carries `keptAt` | set | PASS |
| R7 | a new adjustment after the keep | 201 | PASS |
| R8 | `keptAt` hidden while an adjustment is pending | absent | PASS |
| R9 | keep with 10 days left | 200 | PASS |
| R10 | long validity unchanged | 240h | PASS |
| R11 | keep on an expired proposal | 409 `proposal.expired` | PASS |
| R12 | accept on an expired proposal | 409 `proposal.expired` | PASS |
| R13 | adjustment on an expired proposal | 409 `proposal.expired` | PASS |
