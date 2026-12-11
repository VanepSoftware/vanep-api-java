# QA — VAN-127: every student has a van, phase 1 (constitution rule 55)

Run date: 2026-12-07. Result: **28/28 passed**.

## How to run

The API ran from `fix/VAN-127-require-student-van` on `:8081`, with the job worker off, against a disposable `postgres:17-alpine` container loaded with a copy of the dev seed; Flyway applied the pending migrations on it. Tokens came from the mobile password grant on `/oauth2/token` for the seed driver (`gustavo.santos`), another driver (`helena.costa`, who owns the only contract used here) and a client (`ana.souza`). Vans were created through `POST /api/vehicles/me`. Requests used `curl` + `jq`; the helper script stays out of the repository (rule 55).

Setup done through SQL on the disposable database only: Helena's contract is moved to a new van of hers and its status is switched among the in-progress ones, then to `ENDED`, and restored at the end. The dev seed already had 12 unlinked passengers without a van; P7 and D12 check that the count never grows.

## Scenarios

### van obrigatória no aluno avulso

| id | scenario | expected | result |
|---|---|---|---|
| P1 | no token | 401 | PASS |
| P2 | a client cannot register | 403 | PASS |
| P3 | without a van | 400 | PASS |
| P4 | a blank van | 400 | PASS |
| P5 | another driver's van | 422 | PASS |
| P6 | an unknown van | 422 | PASS |
| P7 | the refusals saved nobody without a van | 12 | PASS |
| P8 | with one of the driver's vans | 201 | PASS |
| P9 | clearing the van | 400 | PASS |
| P10 | the student keeps the van | 200 | PASS |
| P11 | moving to another driver's van | 422 | PASS |
| P12 | a patch without the van keeps it | 200 | PASS |
| P13 | moving to another of the driver's vans | 200 | PASS |

### van em uso não é excluída

| id | scenario | expected | result |
|---|---|---|---|
| D1 | no token | 401 | PASS |
| D2 | another driver | 403 | PASS |
| D3 | a van with a student | 409 | PASS |
| D4 | the van stays | 200 | PASS |
| D5 | and the student keeps it | 200 | PASS |
| D6-ACTIVE | a van with a contract ACTIVE | 409 | PASS |
| D6-SIGNED | a van with a contract SIGNED | 409 | PASS |
| D6-AWAITING_SIGNATURES | a van with a contract AWAITING_SIGNATURES | 409 | PASS |
| D6-SUSPENDED | a van with a contract SUSPENDED | 409 | PASS |
| D7 | once the contract ended | 204 | PASS |
| D8 | the student is removed | 204 | PASS |
| D9 | then the van goes | 204 | PASS |
| D10 | and is gone | 404 | PASS |
| D11 | a van nobody rides | 204 | PASS |
| D12 | no student lost the van | 12 | PASS |

## Review fixes (2026-12-10): 6/6 passed

This branch against a disposable `postgres:17-alpine` loaded with a copy of the dev seed, mobile password grant tokens, job worker off. The competing transaction was a `psql` session holding `select ... for update` on the van row for 5 seconds.

| id | scenario | expected | result |
|---|---|---|---|
| L1 | delete another driver's van | 403/404 | PASS |
| L2 | delete an empty van | 204 | PASS |
| L3 | delete while a student is being assigned | waits for the lock | PASS |
| L4 | ... and then | 409 `vehicle.in_use` | PASS |
| L5 | assign a student while the van is being deleted | waits for the lock | PASS |
| L6 | ... and then | 422, van not active | PASS |
