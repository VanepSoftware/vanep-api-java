# QA — `contract-activation` (VAN-33)

Registro da validação ponta a ponta da Regra 55 da `constitution.md` contra PostgreSQL 17 descartável (`vanep-van33-qa-db` em `127.0.0.1:5439`, API em `http://localhost:8085`, `VANEP_SEED_ENABLED=true`, `WORKER_ENABLED=true`, `EXPIRY_SWEEP_ENABLED=true`, `EXPIRY_SWEEP_INTERVAL=PT2S`, `VANEP_SIGNATURE_ENABLED=false`, `VANEP_MAIL_ENABLED=false`). O banco local de desenvolvimento não foi tocado.

- **Executado em:** 2026-12-19 (branch `VAN-33/6-activation-notices`)
- **Resultado:** 34/34 cenários **PASS**

## Como rodar

```bash
./mvnw -DskipTests package
docker run -d --rm --name vanep-van33-qa-db -e POSTGRES_USER=vanep -e POSTGRES_PASSWORD=vanep \
  -e POSTGRES_DB=vanep -p 127.0.0.1:5439:5432 postgres:17-alpine
set -a && source .env && set +a
SPRING_PROFILES_ACTIVE=local SERVER_PORT=8085 POSTGRES_PORT=5439 POSTGRES_USER=vanep POSTGRES_PASSWORD=vanep \
  POSTGRES_DB=vanep VANEP_MAIL_ENABLED=false VANEP_SEED_ENABLED=true VANEP_OAUTH_ISSUER= \
  VANEP_DEEPLINK_BASE_URL=https://www.vanep.com.br VANEP_REDIS_ENABLED=false SPRING_CACHE_TYPE=simple \
  MEDIA_STORAGE_ROOT=/tmp/vanep-van33-qa-db-media VANEP_SIGNATURE_ENABLED=false WORKER_ENABLED=true \
  EXPIRY_SWEEP_ENABLED=true EXPIRY_SWEEP_INTERVAL=PT2S \
  java -jar target/vanep-0.0.1-SNAPSHOT.jar

# Rodar os cenários abaixo com curl e jq e, ao terminar, apagar o banco descartável
docker rm -f vanep-van33-qa-db
```

## Gates automatizados

- `make lint` (`./mvnw spotless:check` + `./mvnw -B -q compile`): **PASS** (1.132 arquivos limpos)
- `/opt/homebrew/bin/bash scripts/check-migrations.sh`: **PASS** (`Migrations OK: 89 arquivos, sem versão repetida nem atrás de origin/main`)
- `./mvnw clean verify -B`: **PASS** (3.404 testes, 0 falhas, 0 erros, 0 pulados; JaCoCo >= 75% aprovado)
- Detector de N+1 (`NPlusOneDetector` + `NPlusOneRepositoryAuditTest` sobre as suites da VAN-33): **PASS** (0 regressões de N+1)

## Cenários executados contra PostgreSQL 17 descartável

### Migration `V94` e Seeders

| id | scenario | expected | result |
|---|---|---|---|
| M1 | V94 applied by Flyway | 94 | PASS |
| M2 | withdrawal_reason rejects unknown value | rejected by `service_request_withdrawal_reason_check` | PASS |
| M3 | withdrawal_reason rejected when status is OPEN | rejected by `service_request_withdrawal_reason_status_check` | PASS |
| M4 | contract_document cancel_reason rejects invalid value | rejected by `contract_document_cancel_reason_check` | PASS |
| M5 | contract_document cancel_reason accepts CONTRACTED_ELSEWHERE | accepted | PASS |
| M6 | seeded ACTIVE contract starts today and seeded WITHDRAWN(CONTRACTED_ELSEWHERE) exists | t | PASS |

### PR 1 e PR 2 — Colisão por período e recusa no envio

| id | scenario | expected | result |
|---|---|---|---|
| S1 | Bruno sends initial request to Fabio | 201 | PASS |
| S2 | overlapping request refused with 422 `service_request.item.slot_taken` and `takenSlots` | 422 | PASS |
| S2b | refused request creates no link | 5 | PASS |
| S2c | refused request creates no `service_request` | 5 | PASS |
| S3 | other leg (`RETURN`) in same period is allowed | 201 | PASS |
| S4 | non-overlapping renewal (`endsOn + 1`) is allowed | 201 | PASS |
| S4b | renewal contract signed without collision | SIGNED | PASS |
| S4c | readiness lists both contracted Monday outbound slots with their end | 200 | PASS |
| S5 | unauthenticated send refused | 401 | PASS |
| S6 | driver calling client request endpoint refused | 403 | PASS |

### PR 3 e PR 6 — Retirada de concorrentes e avisos

| id | scenario | expected | result |
|---|---|---|---|
| R1a | Carla sends open request to Gustavo | 201 | PASS |
| R1b | Carla sends request to Helena | 201 | PASS |
| R1e | Carla sends request to Fabio (winner) | 201 | PASS |
| R2 | worker retired Gustavo's competing open request | WITHDRAWN / CONTRACTED_ELSEWHERE | PASS |
| R2b | driver view exposes `withdrawalReason=CONTRACTED_ELSEWHERE` | 200 | PASS |
| R2c | client view exposes `withdrawalReason=CONTRACTED_ELSEWHERE` | 200 | PASS |
| R3 | Helena's competing contract cancelled with `CONTRACTED_ELSEWHERE` | CONTRACTED_ELSEWHERE | PASS |
| R4 | Gustavo received `SERVICE_REQUEST_WITHDRAWN` without winner name and with deeplink | 200 | PASS |
| R5 | Helena received `CONTRACT_CANCELLED` with `CONTRACTED_ELSEWHERE` reason | 200 | PASS |
| R6 | Carla received neither `SERVICE_REQUEST_WITHDRAWN` nor `CONTRACT_CANCELLED` for competing contract | 200 | PASS |
| R7 | manual client withdraw succeeds with `withdrawalReason` null | 200 | PASS |
| R7b | manual withdraw sends no `SERVICE_REQUEST_WITHDRAWN` | 200 | PASS |

### PR 5 — Lista de alunos com contratos `SIGNED` futuros

| id | scenario | expected | result |
|---|---|---|---|
| U1 | upcoming `SIGNED` contract appears once with `startsOn` and hides merged unlinked row | 200 | PASS |

### PR 4 e PR 6 — Bloqueio `before_start`, varredura automática e `CONTRACT_STARTED`

| id | scenario | expected | result |
|---|---|---|---|
| T1 | admin cannot activate future `SIGNED` contract before `startsOn` | 422 | PASS |
| T2 | accelerated sweep activated `SIGNED` contract on `startsOn` | ACTIVE | PASS |
| T3a | Diego received `CONTRACT_STARTED` notification with deeplink | 200 | PASS |
| T3b | Gustavo received `CONTRACT_STARTED` notification with deeplink | 200 | PASS |
| T4 | accelerated sweep ended `ACTIVE` contract past `endsOn` | ENDED | PASS |
