# QA — VAN-127: seats held on a chosen day (constitution rule 55)

Run date: 2026-12-07. Result: **12/12 passed** (same run as `keep-current-proposal`, 34/34 overall).

## How to run

The API ran from `feat/VAN-127-seats-by-start-date` and `feat/VAN-127-keep-current-proposal` combined in one local build (both phases touch the same flow), on `:8081`, with the job worker off, against a disposable `postgres:17-alpine` container loaded with a copy of the dev seed; Flyway applied V87..V92 on it. Tokens came from the mobile password grant on `/oauth2/token` for the seed driver (`gustavo.santos`), another driver (`helena.costa`) and the client (`ana.souza`). Requests used `curl` + `jq`; the helper script stays out of the repository (rule 55).

Setup done through SQL on the disposable database only: the seed's open adjustment on proposal v3 is answered first so the run starts with nothing pending, and the child's existing contract with another driver is cancelled so the acceptance can go through.

## Scenarios

| id | scenario | expected | result |
|---|---|---|---|
| S1 | no token | 401 | PASS |
| S2 | a client cannot read seats | 403 | PASS |
| S3 | month 13 | 400 | PASS |
| S4 | not ISO | 400 | PASS |
| S5 | another driver's van | 404 | PASS |
| S6 | seats on the start date before the acceptance | 200 | PASS |
| S7 | the client accepts | 200 | PASS |
| S8 | the contract waits for the signatures | AWAITING_SIGNATURES | PASS |
| S9 | on the start date the accepted students hold their seats | 200 | PASS |
| S10 | the day before the start they do not | 200 | PASS |
| S11 | without date: today's active contracts only | 200 | PASS |
| S12 | all vans on the start date | 200 | PASS |

Observed on van VAN2B34 after the acceptance (contract `AWAITING_SIGNATURES` from 2027-01-01):

| request | morning | afternoon |
|---|---|---|
| `?date=2027-01-01` | 13 | 16 |
| `?date=2026-12-31` | 12 | 16 |
| no `date` (today) | 12 | 16 |

The afternoon stays at 16 because the same child was already an unlinked afternoon passenger of that van: counted once.

## Review follow-up: suspended contracts and student totals

Run date: 2026-12-10. Result: **4/4 passed**, against a disposable database. Setup through SQL: van VAN2B34 without unlinked passengers and one `SUSPENDED` contract with two students from 2027-03-01.

| id | request | morning | afternoon | students | studentsWithFamily | result |
|---|---|---|---|---|---|---|
| R1 | `?date=2027-03-01` | 2 | 2 | 2 | 2 | PASS |
| R2 | `?date=2027-01-01` (before the start) | 0 | 0 | 0 | 0 | PASS |
| R3 | `?date=2026-12-10` | 0 | 0 | 0 | 0 | PASS |
| R4 | no `date` (today) | 0 | 0 | 0 | 0 | PASS |
