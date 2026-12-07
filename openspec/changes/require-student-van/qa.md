# QA — VAN-127: every student has a van (constitution rule 55)

Run date: 2026-12-07. Result: phase 1 **28/28 passed**; phase 2 **26/26 passed**.

## Phase 1

### How to run

The API ran from `fix/VAN-127-require-student-van` on `:8081`, with the job worker off, against a disposable `postgres:17-alpine` container loaded with a copy of the dev seed; Flyway applied the pending migrations on it. Tokens came from the mobile password grant on `/oauth2/token` for the seed driver (`gustavo.santos`), another driver (`helena.costa`, who owns the only contract used here) and a client (`ana.souza`). Vans were created through `POST /api/vehicles/me`. Requests used `curl` + `jq`; the helper script stays out of the repository (rule 55).

Setup done through SQL on the disposable database only: Helena's contract is moved to a new van of hers and its status is switched among the in-progress ones, then to `ENDED`, and restored at the end. The dev seed already had 12 unlinked passengers without a van; P7 and D12 check that the count never grows.

### Scenarios

#### van obrigatória no aluno avulso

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

#### van em uso não é excluída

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

## Phase 2

### How to run

The API ran from `fix/VAN-127-assign-student-van` (phase 1 underneath) on `:8081`, with the job worker off, against a fresh disposable copy of the dev seed; Flyway applied the pending migrations up to `V92` at startup, so M1–M5 check `V92` on the seed's real rows (Gustavo has several vans and 12 students without one; the other seed drivers have one van each). Then legacy rows were built through SQL on the disposable database only (a student and two contracts pointing at vans soft-deleted directly, as deleting used to allow) and `V92` was applied again with `apply_migration` (M6–M8). The route ran with tokens from the mobile password grant for `gustavo.santos`, `helena.costa` and the client `ana.souza`; for the contract scenarios Helena's contract was set back to no van through SQL, and to `ENDED` for R17, then restored. The helper script stays out of the repository (rule 55).

### Scenarios

#### migração V92 (aplicada no boot sobre a cópia do seed)

| id | scenario | expected | result |
|---|---|---|---|
| M1 | no passenger of a single-van driver is left without a van | 0 | PASS |
| M2 | no contract in progress of a single-van driver is left without a van | 0 | PASS |
| M3 | Gustavo has several vans | t | PASS |
| M4 | so his 12 seed students without a van still wait for him | 12 | PASS |
| M5 | nothing points at a deleted van | 0 | PASS |

#### migração V92 (reaplicada sobre linhas antigas)

| id | scenario | expected | result |
|---|---|---|---|
| M6 | a student on a deleted van of a driver with several vans is left without one |  | PASS |
| M7 | a contract on a deleted van of a single-van driver moves to that van | 3 | PASS |
| M8 | an ended contract keeps its van as history | 8 | PASS |

#### o motorista escolhe a van do aluno

| id | scenario | expected | result |
|---|---|---|---|
| R1 | no token | 401 | PASS |
| R2 | a client | 403 | PASS |
| R3 | no van in the body | 400 | PASS |
| R4 | another driver's student | 404 | PASS |
| R5 | an unknown student | 404 | PASS |
| R6 | another driver's van | 422 | PASS |
| R7 | a deleted van | 422 | PASS |
| R8 | the driver chooses a van for the student | 204 | PASS |
| R9 | the list shows the student in that van | 200 | PASS |
| R10 | an unlinked student can move again | 204 | PASS |
| R11 | the list shows the new van | 200 | PASS |
| R12 | another driver's contract student | 404 | PASS |
| R13 | the driver chooses the van of a contract without one | 204 | PASS |
| R14 | the whole contract gets it | 3 | PASS |
| R15 | a contract with a van keeps it | 409 | PASS |
| R16 | two choices at once fill it once | 204 409 | PASS |
| R17 | a contract no longer in progress | 404 | PASS |
| R18 | and it stays untouched |  | PASS |
