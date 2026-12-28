# QA — VAN-158, phase 1: decline reasons and contract data

Run date: 2026-12-28. Result: **51/51 passed**.

## How to run

The API ran from `feat/VAN-158-1-decline-reasons-contract-data` on `:8081`, against `vanep_van158`, a copy of the local dev database in PostgreSQL. Flyway applied V98 on it at boot. Job worker on, e-mails read in the local Mailpit; seed, expiry sweep and signature provider off; its own Redis index and media folder. Tokens came from the mobile password grant on `/oauth2/token` for the seed clients (`ana.souza`, `fernanda.dias`) and drivers (`gustavo.santos`, `helena.costa`, `fabio.teixeira`). Requests used `curl` + `jq`; the helper script stays out of the repository (rule 55).

Setup done through SQL on the copy only: one request and one proposal were reopened, two students were renamed to "Inês Prado" and "Davi Prado" and put in the same contract, and a contract with a signed PDF was set to `CANCELLED` for F2 to F4 and back to `ACTIVE` after them.

The script first expected 422 in D2, D4 and P4. The API answers 400, as `specs/decline-reasons` asks; the expectation was wrong and no code changed.

Not covered here: the administrator's view (covered by `ContractControllerTest`) and the cancellation of a signed contract through the app, which does not exist yet.

## Scenarios

In C1 to C3, C6, C7 and F2 the three booleans are `vehicle`, `vehicleToken` and `clientPhone` being filled. In S1 to S7 the values are the status, the total and the contract found.

| id | scenario | expected | result |
|---|---|---|---|
| M1 | V98 applied on the copy | 98 | PASS |
| M2 | the old free text became the note, without a reason | note set, reason null | PASS |
| M3 | an old decline is still readable | 200 null true | PASS |
| O1 | open without token | 401 | PASS |
| O2 | another driver opens the request | 404 | PASS |
| O3 | a client opens: same answer as the driver's GET | 403 | PASS |
| O4 | unknown request | 404 | PASS |
| O5 | reading does not open | 200 null | PASS |
| O6 | first open | 204 | PASS |
| O7 | openedAt filled for the driver | true | PASS |
| O8 | second open | 204 | PASS |
| O9 | openedAt keeps the first moment | the first moment | PASS |
| O10 | updated_at untouched | unchanged | PASS |
| O11 | the client's view has no openedAt | 200 false | PASS |
| D1 | driver declines without a body | 400 | PASS |
| D2 | without a reason | 400 | PASS |
| D3 | a reason outside the list | 400 | PASS |
| D4 | note over 500 characters | 400 | PASS |
| D5 | another driver declines | 404 | PASS |
| D6 | driver declines with reason and note | 200 DECLINED NO_SEATS Volto a ter vaga em março. | PASS |
| D7 | the client reads both | NO_SEATS Volto a ter vaga em março. | PASS |
| D8 | declining twice | 409 | PASS |
| P1 | the client's proposal has no van | 200 null | PASS |
| P2 | nor in the list of the request | 200 null | PASS |
| P3 | the driver sees the van with its token | 200 true | PASS |
| P4 | client declines without a reason | 400 | PASS |
| P5 | a reason of the other list | 400 | PASS |
| P6 | client declines without a note | 200 DECLINED PRICE_TOO_HIGH null null | PASS |
| P7 | the driver reads the reason | PRICE_TOO_HIGH null | PASS |
| S1 | driver searches a student without the accent | 200 1 the contract | PASS |
| S2 | with accent and capitals | 200 1 the contract | PASS |
| S3 | two students match: one row, total 1 | 200 1 the contract | PASS |
| S4 | the client finds it too | 200 1 the contract | PASS |
| S5 | another driver does not find it | 200 0 | PASS |
| S6 | another client does not find it | 200 0 | PASS |
| S7 | the search by the other party still works | 200 1 the contract | PASS |
| C1 | awaiting signatures, client: no van, no token, no phone | 200 false false false | PASS |
| C2 | awaiting signatures, driver: van, no phone | 200 true true false | PASS |
| C3 | same rule in the contracts of the link | 200 false false false | PASS |
| C4 | summary before signing, client: no van | 200 null | PASS |
| C5 | summary before signing, driver: van | 200 true | PASS |
| C6 | active, client: van with year, no phone | 200 true true false number | PASS |
| C7 | active, driver: van and phone | 200 true true true | PASS |
| C8 | summary of an active contract, client: van | 200 true | PASS |
| C9 | a third party | 403 | PASS |
| F1 | signed PDF of a contract nobody signed | 409 contract.signature.not_signed | PASS |
| F2 | cancelled after signing: hash filled, van hidden again | 200 true false false false | PASS |
| F3 | its signed PDF still opens | 200 %PDF | PASS |
| F4 | a third party cannot open it | 403 | PASS |
| E1 | e-mail to the driver, proposal declined without a note | "Motivo: Valor acima do esperado", no "Mensagem" line | PASS |
| E2 | e-mail to the client, request declined with a note | "Motivo: Sem vaga na van" and the "Mensagem" line | PASS |
