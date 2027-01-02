# QA — student-detail-pattern (constitution rule 55)

Run from `VAN-144/student-detail-pattern`. Run date: 2026-12-16. Result: **40/40 passed**.

## How to run

The script writes rows (a school without address, dependents, a two-sibling service request and proposal, temporary updates to wait tolerance and school address) and must only point at a throwaway database seeded on an empty schema.

```bash
# 1. Throwaway Postgres (5437) and the API from the branch (8084), seed on
./mvnw -DskipTests package
docker run -d --rm --name vanep-student-detail-qa-db -e POSTGRES_USER=vanep -e POSTGRES_PASSWORD=vanep \
  -e POSTGRES_DB=vanep -p 127.0.0.1:5437:5432 postgres:17-alpine
set -a && source .env && set +a
SPRING_PROFILES_ACTIVE=local SERVER_PORT=8084 POSTGRES_PORT=5437 POSTGRES_USER=vanep POSTGRES_PASSWORD=vanep \
  POSTGRES_DB=vanep VANEP_MAIL_ENABLED=false VANEP_SEED_ENABLED=true VANEP_OAUTH_ISSUER= \
  VANEP_DEEPLINK_BASE_URL=https://www.vanep.com.br VANEP_REDIS_ENABLED=false SPRING_CACHE_TYPE=simple \
  MEDIA_STORAGE_ROOT=/tmp/vanep-student-detail-qa-db-media \
  java -jar target/vanep-0.0.1-SNAPSHOT.jar

# 2. Run the scenarios below with curl and jq

# 3. Clean up (stop the API first)
docker rm -f vanep-student-detail-qa-db
```

Tokens come from the mobile password grant on `/oauth2/token` for Fabio, Gustavo and Helena (drivers), Ana, Bruno and Carla (clients) and the admin, so every request carries the real `uid` and the real permission bundles.

## Results

### Seed defaults
| id | scenario | expected | result |
|---|---|---|---|
| S1 | seeded drivers have default wait tolerance 5 | 5 | PASS |
| S2 | seeded school has an address | Rua Vergueiro | PASS |

### Service Request (driver view & client unchanged)
| id | scenario | expected | result |
|---|---|---|---|
| R1 | driver request detail has schoolAddress when present and null when absent, no pickup street | 200 | PASS |
| R2 | driver request list includes schoolAddress on items | 200 | PASS |
| R3 | school address update reflects live on driver request | 200 | PASS |
| R4 | client request view stays unchanged (no schoolAddress, no pickupAddress) | 200 | PASS |
| R5a | driver request without token -> 401 | 401 | PASS |
| R5b | driver request with invalid token -> 401 | 401 | PASS |
| R5c | client calling driver request route -> 403 | 403 | PASS |
| R5d | another driver reading request -> 404 | 404 | PASS |
| R5e | unknown request token -> 404 | 404 | PASS |

### Proposal (two siblings, two schools, privacy & live tolerance)
| id | scenario | expected | result |
|---|---|---|---|
| P1 | driver send proposal returns age, schoolAddress, summary pickup, wait tolerance, no pickupAddress or surname | 201 | PASS |
| P2a | driver proposal detail keeps pickupAddress null and dependentAge populated | 200 | PASS |
| P2b | driver proposal chain keeps pickupAddress null and dependentAge populated | 200 | PASS |
| P3a | client proposal detail has pickupAddress, schoolAddress and null dependentAge | 200 | PASS |
| P3b | client proposal chain has pickupAddress and null dependentAge | 200 | PASS |
| P4 | client proposal with dependent without address returns null pickupAddress and 200 | 200 | PASS |
| P5a | updated driver tolerance (12) appears on client proposal | 200 | PASS |
| P5b | updated driver tolerance (12) appears on driver proposal | 200 | PASS |
| P5c | null driver tolerance returns null and 200 on proposal | 200 | PASS |
| P6a | another driver cannot read proposal -> 404 | 404 | PASS |
| P6b | another client cannot read proposal -> 404 | 404 | PASS |
| P6c | driver on client proposal route -> 403 | 403 | PASS |
| P6d | client on driver proposal route -> 403 | 403 | PASS |
| P6e | proposal without token -> 401 | 401 | PASS |
| P6f | proposal with invalid token -> 401 | 401 | PASS |

### Contract (client, driver, admin, link listing & live tolerance)
| id | scenario | expected | result |
|---|---|---|---|
| C1 | client reads contract with schoolAddress, dependentAge, pickupStateUf and wait tolerance | 200 | PASS |
| C2 | driver reads same contract with new fields | 200 | PASS |
| C3a | admin reads same contract with new fields | 200 | PASS |
| C3b | admin contract list includes new fields | 200 | PASS |
| C4a | client link contracts list includes new fields | 200 | PASS |
| C4b | driver link contracts list includes new fields | 200 | PASS |
| C5a | updated driver tolerance (15) reflects on next contract read | 200 | PASS |
| C5b | null driver tolerance returns null and 200 on contract | 200 | PASS |
| C6 | school address update reflects live on contract read | 200 | PASS |
| C7a | third-party client reading contract -> 403 | 403 | PASS |
| C7b | third-party client listing link contracts -> 403 | 403 | PASS |
| C7c | contract without token -> 401 | 401 | PASS |
| C7d | contract with invalid token -> 401 | 401 | PASS |
| C7e | admin reading unknown contract -> 404 | 404 | PASS |
