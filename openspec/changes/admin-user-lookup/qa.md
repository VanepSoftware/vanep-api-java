# QA — admin-user-lookup (constitution rule 55)

Run date: 2026-12-11, branch `feat/VAN-27-admin-users`, packaged jar, real PostgreSQL 17 and Redis, empty schema (Flyway ran every migration, V93 included, then the seeder filled the data). Real OAuth tokens for the seeded ADMIN and a seeded CLIENT.

| Group | Scenarios | Result |
|---|---|---|
| Migration V93 | M1–M3 | 3/3 |
| Search | S1–S14 | 18/18 (S9 runs once per type) |
| Misuse of the search | X1–X15 | 15/15 |
| Detail | D1–D10 | 10/10 |
| Personal data in the log | L1 | 1/1 |
| **Total** | | **45/45** |

Not covered on the running API: the ASSISTANT detail with its driver link. The seed has no assistant, so `UserControllerTest` and `UserLookupServiceTest` (H2) cover it. Only the login of the seeded ADMIN and CLIENT was exercised; no phone or mobile client was used.

## How to run

The script is self-contained: it starts a throwaway Postgres (port 5441) and Redis (port 6391), boots the jar on port 8087 and removes everything at the end. It needs docker, `jq`, `curl`, Java 25 and the jar.

```bash
./mvnw package -DskipTests
scripts/qa/admin-user-lookup/qa.sh
```

`QA_JAR` points to another jar. A failure keeps the API log in a temporary folder; it holds the seeded personal data, so delete it afterwards.
