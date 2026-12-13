# QA — VAN-93: dependent guardian, phase 1 (constitution rule 55)

Run date: 2026-12-08. Result: **37/37 passed**.

## How to run

The API ran from `feat/VAN-93-guardian-base` on `:8081`, with the job worker off, against a disposable `postgres:17-alpine` container loaded with a copy of the dev seed; Flyway applied V87..V91 and V94 on it. Tokens came from the mobile password grant on `/oauth2/token` for the seed clients `ana.souza` (owner of Lucas and Marina), `bruno.lima` (secondary guardian) and `carla.nunes` (unrelated). Requests used `curl` + `jq`; the helper script stays out of the repository (rule 55).

Phase 1 has no invite route yet, so the guardian rows were written through SQL on the disposable database only, walking the statuses `INVITED` → `AWAITING_APPROVAL` → `ACTIVE` and then a soft delete.

## Scenarios

| id | scenario | expected | result |
|---|---|---|---|
| M1 | Flyway applied V94 | 1 | PASS |
| M2 | the table starts empty | 0 | PASS |
| S1 | no token | 401 | PASS |
| S2 | nothing shared yet | 200 | PASS |
| S3 | another client's child | 403 | PASS |
| S4 | invited only | 403 | PASS |
| S5 | invited only stays out of the list | 200 | PASS |
| S6 | accepted but not approved | 403 | PASS |
| S7 | the guardian reads the child | 200 | PASS |
| S8 | no phone or e-mail of the owner | 200 | PASS |
| S9 | the owner sees no guardian block | 200 | PASS |
| S10 | the shared list has the child | 200 | PASS |
| S11 | the guardian's own list stays his own | 200 | PASS |
| S12 | nothing is shared with the owner | 200 | PASS |
| S13 | the guardian reads the school days | 200 | PASS |
| S14 | a third client still cannot | 403 | PASS |
| S15 | nor its school days | 403 | PASS |
| W1 | edit details | 403 | PASS |
| W2 | replace school days | 403 | PASS |
| W3 | delete | 403 | PASS |
| W4 | the child is untouched | Lucas Souza| | PASS |
| D1 | the guardian's day | 200 | PASS |
| D2 | the shared child rides in the guardian's day as in the owner's | true | PASS |
| D3 | and it is not empty | true | PASS |
| D4 | the shared child is not listed as waiting for a van | 0 | PASS |
| D5 | a third client's day has no van | 0 | PASS |
| B1 | a second guardian for the same child | rejected by dependent_guardian_dependent_active_key | PASS |
| B2 | a code already in use | rejected by dependent_guardian_code_active_key | PASS |
| R1 | a removed guardian loses access | 403 | PASS |
| R2 | and the child leaves the list | 200 | PASS |
| R3 | and the guardian's day | 0 | PASS |
| B3 | a new invite after the removal | accepted | PASS |
| X1 | the owner deletes the child | 204 | PASS |
| X2 | the guardian gets not found | 404 | PASS |
| X3 | and cannot restore it | 403 | PASS |
| X4 | nor sees it in the list | 200 | PASS |
| X5 | the owner restores it (cleanup) | 200 | PASS |
