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

# QA — VAN-93: dependent guardian, phase 2 (invite)

Run date: 2026-12-08. Result: **60/60 passed**.

Same setup as phase 1, with the API from `feat/VAN-93-guardian-invite` on a fresh copy of the dev seed. Every step went through the new routes; SQL only moved `expires_at` into the past and read the `notification` table. `diego.alves` played a late client trying a used code. In A2, Bruno and Carla sent the accept at the same moment from two background `curl` calls.

## Scenarios

### Invite

| id | scenario | expected | result |
|---|---|---|---|
| I1 | no token | 401 | PASS |
| I2 | another client's child | 403 | PASS |
| I3 | a missing permission | 400 | PASS |
| I4 | unknown child | 404 | PASS |
| I5 | the owner invites | 201 | PASS |
| I6 | expires in 72h | 72 | PASS |
| I7 | a second invite while valid | 409 | PASS |
| I8 | the owner sees the pending code | 200 | PASS |
| I9 | nobody else sees it | 403 | PASS |

### Preview

| id | scenario | expected | result |
|---|---|---|---|
| P1 | the invited parent previews | 200 | PASS |
| P2 | the owner's own code | 422 | PASS |
| P3 | unknown code | 404 | PASS |
| P4 | no token | 401 | PASS |
| P5 | Bruno registers the same child on his own | 201 | PASS |
| P6 | possible duplicate is flagged, nothing merged | 200 | PASS |
| P7 | (cleanup of Bruno's copy) | 204 | PASS |

### Accept

| id | scenario | expected | result |
|---|---|---|---|
| A1 | the owner cannot accept | 422 | PASS |
| A2 | Bruno and Carla accept at once: one wins | 204 409 | PASS |
| A3 | the row is waiting for approval | AWAITING_APPROVAL | PASS |
| A4 | a used code | 409 | PASS |
| A5 | the owner was told | GUARDIAN_INVITE_ACCEPTED · Bruno aceitou o convite para acompanhar Lucas Souza. Aprove para liberar o acesso. · 6eaad7e5b0af4badb535df066 | PASS |
| A6 | the owner sees who accepted, no code | 200 | PASS |
| A7 | no access before approval | 403 | PASS |

### Approval

| id | scenario | expected | result |
|---|---|---|---|
| V1 | the guardian cannot approve himself | 403 | PASS |
| V2 | the owner approves | 200 | PASS |
| V3 | approving twice | 409 | PASS |
| V4 | the guardian was told | GUARDIAN_APPROVED · Ana liberou o seu acesso a Lucas Souza. · 6eaad7e5b0af4badb535df066 | PASS |
| V5 | the guardian reads the child | 200 | PASS |
| V6 | and sees it in the shared list | 200 | PASS |
| V7 | the 72h only limit the invite, not the access | 200 | PASS |

### Permissions

| id | scenario | expected | result |
|---|---|---|---|
| E1 | the guardian cannot change them | 403 | PASS |
| E2 | the owner turns everything on | 200 | PASS |
| E3 | the guardian was told | GUARDIAN_PERMISSIONS_CHANGED · Ana alterou o que você pode fazer em Lucas Souza. · 6eaad7e5b0af4badb535df066 | PASS |
| E4 | and sees the new flags | 200 | PASS |
| E5 | a new invite with an active guardian | 409 | PASS |

### The guardian leaves

| id | scenario | expected | result |
|---|---|---|---|
| L1 | a stranger cannot leave for him | 404 | PASS |
| L2 | nor can the owner through this route | 404 | PASS |
| L3 | the guardian leaves | 204 | PASS |
| L4 | the owner was told | GUARDIAN_LEFT · Bruno deixou de acompanhar Lucas Souza. · 6eaad7e5b0af4badb535df066 | PASS |
| L5 | access is gone | 403 | PASS |
| L6 | the slot is free | 404 | PASS |

### The owner removes

| id | scenario | expected | result |
|---|---|---|---|
| R1 | the owner cancels an unused invite | 204 | PASS |
| R2 | the cancelled code is dead | 404 | PASS |
| R3 | the guardian cannot use the owner's route | 403 | PASS |
| R4 | the owner removes the active guardian | 204 | PASS |
| R5 | the guardian was told | GUARDIAN_REMOVED · Ana removeu o seu acesso a Lucas Souza. · 6eaad7e5b0af4badb535df066 | PASS |
| R6 | access is gone | 403 | PASS |
| R7 | notifications only for real people (cancel sent none) | 7 | PASS |

### Expired invite

| id | scenario | expected | result |
|---|---|---|---|
| T1 | preview of an expired code | 422 | PASS |
| T2 | accept of an expired code | 422 | PASS |
| T3 | the owner creates a fresh one | 201 | PASS |
| T4 | with another code | true | PASS |
| T5 | the old code is gone | 404 | PASS |

### The owner deletes the child

| id | scenario | expected | result |
|---|---|---|---|
| X1 | the owner deletes Marina | 204 | PASS |
| X2 | the guardian was told | GUARDIAN_REMOVED · Ana removeu o seu acesso a Marina Souza. · e7b68f70b55d41b7a6ef47913 | PASS |
| X3 | the owner restores her | 200 | PASS |
| X4 | the access does not come back | 403 | PASS |
| X5 | nor does the guardian row | 404 | PASS |

### Database

| id | scenario | expected | result |
|---|---|---|---|
| B1 | at most one live row per child | 0 | PASS |
| B2 | every live code is unique | 0 | PASS |

# QA — VAN-93: dependent guardian, phase 3 (permissions)

Run date: 2026-12-08. Result: **32/32 passed**.

Same setup as phase 2, with the API from `feat/VAN-93-guardian-permissions` on a fresh copy of the dev seed. Ana shared Marina (no contract) and Lucas (active contract with Fabio) with Bruno through the real invite, accept and approve routes, then changed the switches between steps. Carla played a stranger and, at the end, a guardian still awaiting approval. SQL only read the school days and the users' names and phones.

## Scenarios

### Writes follow the permissions (Marina, no contract)

| id | scenario | expected | result |
|---|---|---|---|
| W1 | every switch off: details | 403 | PASS |
| W2 | every switch off: school days | 403 | PASS |
| W3 | details on: name and phone | 200 | PASS |
| W4 | details on: address | 200 | PASS |
| W5 | the CPF stays with the owner | 403 | PASS |
| W6 | "is me" stays with the owner | 403 | PASS |
| W7 | details on does not open school days | 403 | PASS |
| W8 | school days on: replaced | 200 | PASS |
| W9 | two live school days in the database | 2 | PASS |
| W10 | school days on does not open details | 403 | PASS |
| W11 | revoked: the next request is refused | 403 | PASS |
| W12 | the school days stayed | 2 | PASS |
| W13 | every switch on: still cannot delete | 403 | PASS |
| W14 | a stranger cannot write | 403 | PASS |
| W15 | no token | 401 | PASS |
| W16 | the owner sees the guardian's edits | 200 | PASS |

### Open contract (Lucas, active contract)

| id | scenario | expected | result |
|---|---|---|---|
| O1 | school days are locked by the contract | 422 | PASS |
| O2 | the school too | 422 | PASS |
| O3 | a detail the contract did not copy changes | 200 | PASS |

### Contract summary

| id | scenario | expected | result |
|---|---|---|---|
| C1 | the guardian reads it | 200 | PASS |
| C2 | no amounts, client data or document | 200 | PASS |
| C3 | the owner reads the same | 200 | PASS |
| C4 | contract switch off | 403 | PASS |
| C5 | a child without a contract | 404 | PASS |
| C6 | a stranger | 403 | PASS |
| C7 | no token | 401 | PASS |

### The driver sees both guardians

| id | scenario | expected | result |
|---|---|---|---|
| D1 | owner first, then the secondary | 200 | PASS |
| D2 | with their phones (Bruno has none: null) | 200 | PASS |
| D3 | Bruno leaves Lucas | 204 | PASS |
| D4 | the driver sees only the owner | 200 | PASS |
| D5 | a guardian awaiting approval is not shown | 200 | PASS |
| D6 | a client cannot list students | 403 | PASS |
