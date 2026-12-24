# QA — VAN-132: client rating protection and recalculation (constitution rule 55)

Latest run: API built from `fix/VAN-132-client-rating-patch` against a throwaway PostgreSQL 17 container (`vanep-van132-qa-db` on `127.0.0.1:5441`). Run date: 2026-12-24. Result: **19/19 passed**.

## How to run

```bash
scripts/qa/van-132-client-rating/local-env.sh start
scripts/qa/van-132-client-rating/qa.sh
scripts/qa/van-132-client-rating/local-env.sh stop
```

## Scenarios

| id | scenario | expected | result |
|---|---|---|---|
| M1 | V95 Flyway migration applied | `t` | PASS |
| M2 | all active clients match calculated `client_rating` average | `0` | PASS |
| A1 | unauthenticated `PATCH /api/clients/{token}` returns `401` | `401` (`auth.unauthenticated`) | PASS |
| A2 | invalid bearer token returns `401` | `401` (`auth.unauthenticated`) | PASS |
| C1 | owner sending `{"rating":5.0}` gets `400` | `400` (`request.body_unreadable`) | PASS |
| C1b | owner rating unchanged in DB | `5.00` | PASS |
| C2 | owner sending `{"name":"Outro Nome"}` gets `403` | `403` (`auth.forbidden`) | PASS |
| C2b | owner name unchanged in DB | `Ana Souza` | PASS |
| C3 | other client gets `403` | `403` (`auth.forbidden`) | PASS |
| D1 | admin sending `{"rating":5.0}` gets `400` | `400` (`request.body_unreadable`) | PASS |
| D1b | rating unchanged in DB after admin `400` | `5.00` | PASS |
| D2 | admin sending `{"name":"Ana Alterada","rating":5.0}` gets `400` and changes nothing | `400` (`request.body_unreadable`) | PASS |
| D2b | name unchanged after mixed payload `400` | `Ana Souza` | PASS |
| D3 | admin can still update `name` | `200` | PASS |
| D3b | admin restores `name` | `200` | PASS |
| D4 | legacy unknown field `photo` stays ignored with `200` | `200` | PASS |
| R1 | admin deletes last `client_rating` | `204` | PASS |
| R2 | `GET /api/clients/{token}` returns `rating: null` instead of `5.00` | `200` (`.rating == null`) | PASS |
| V1 | `V95` migration repairs drifted `4.99` rating back to `null` | `NULL` | PASS |
