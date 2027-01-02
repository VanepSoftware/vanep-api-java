# QA — admin-user-lookup (constitution rule 55)

Run date: 2026-12-24, branch `feat/VAN-27-admin-users`, packaged jar, real PostgreSQL 17 and Redis, empty schema (Flyway ran every migration, V96 included, then the seeder filled the data). Real OAuth tokens for the seeded ADMIN and a seeded CLIENT.

| Group | Scenarios | Result |
|---|---|---|
| Migration V96 | M1–M3 | 3/3 |
| Search | S1–S14 | 18/18 (S9 runs once per type) |
| Misuse of the search | X1–X15 | 15/15 |
| Detail | D1–D10 | 10/10 |
| Personal data in the log | L1 | 1/1 |
| **Total** | | **45/45** |

Not covered on the running API: the ASSISTANT detail with its driver link. The seed has no assistant, so `UserControllerTest` and `UserLookupServiceTest` (H2) cover it. Only the login of the seeded ADMIN and CLIENT was exercised; no phone or mobile client was used.

## How to run

The run uses a throwaway Postgres (port 5441) and Redis (port 6391) with the jar on port 8087. It needs docker, `jq`, `curl` and Java 25.

```bash
# 1. Jar, throwaway Postgres and Redis
./mvnw package -DskipTests
docker run -d --rm --name vanep-qa-user-lookup-db -p 127.0.0.1:5441:5432 -e POSTGRES_USER=vanep \
  -e POSTGRES_PASSWORD=vanep -e POSTGRES_DB=vanep postgres:17-alpine
docker run -d --rm --name vanep-qa-user-lookup-redis -p 127.0.0.1:6391:6379 redis:8-alpine

# 2. The API, on an empty schema with the seed on (wait for the seeded drivers)
SPRING_PROFILES_ACTIVE=local SERVER_PORT=8087 POSTGRES_HOST=localhost POSTGRES_PORT=5441 \
  POSTGRES_DB=vanep POSTGRES_USER=vanep POSTGRES_PASSWORD=vanep REDIS_HOST=localhost REDIS_PORT=6391 \
  MEDIA_STORAGE_ROOT=/tmp/vanep-qa-user-lookup-media VANEP_MAIL_ENABLED=false \
  MANAGEMENT_HEALTH_MAIL_ENABLED=false EXPIRY_SWEEP_ENABLED=false VANEP_RATE_LIMIT_ENABLED=false \
  GOOGLE_PLACES_BASE_URL=http://localhost:1 GOOGLE_PLACES_API_KEY=qa GOOGLE_PLACES_RATE_LIMIT_ENABLED=false \
  VIACEP_BASE_URL=http://localhost:1 VANEP_OAUTH_CLIENT_SECRET=qa GOOGLE_CLIENT_ID=qa GOOGLE_CLIENT_SECRET=qa \
  VANEP_SIGNATURE_ENABLED=false VANEP_SEED_ENABLED=true \
  java -jar target/vanep-0.0.1-SNAPSHOT.jar

# 3. Run the scenarios above with curl and jq, using tokens from the mobile password grant

# 4. Clean up (all data is lost)
docker rm -f vanep-qa-user-lookup-db vanep-qa-user-lookup-redis
```

The API log holds the seeded personal data, so delete it afterwards.
