# QA — VAN-120: caches and counters in Redis (constitution rule 55)

Latest run: API built from `feat/VAN-120-redis-caches` on the dev compose stack (profile `redis`). Run date: 2026-11-29. Result: **23/23 passed**.

## How to run

The script stops and starts the `redis` container and restarts `vanep`, so run it on dev only. It writes only throwaway lock counters (`qa-van120-*@vanep.test`, no account behind them) and a CEP cache entry. It needs Docker, curl and jq, and the seeded admin (`admin@vanep.com.br` / `password`). The CEP lookup calls the real ViaCEP (free, no key). Places Details is not called, to avoid spending Google quota: its cache uses the same `FailSafeCache` + `CacheConfig` path as ViaCEP, and `PlacesClientTest` covers it.

```bash
make up            # API + worker + postgres + redis
scripts/qa/van-120-redis-caches/qa.sh
```

## Scenarios

R = Redis up, D = survives a deploy (restart), X = Redis down, B = Redis back, L = auth rate limit on the token endpoint.

| id | scenario | expected | result |
|---|---|---|---|
| R1 | login with Redis up | HTTP 200 (0.301088s) | PASS |
| R2 | CEP lookup with Redis up | HTTP 200 (0.557173s) | PASS |
| R3 | ViaCEP answer cached in Redis with the 7-day TTL | TTL=604800 | PASS |
| R4 | cache entry is plain JSON (no Java class names) | {"cep":"70040-010","logradouro":"SBN Quadra 1","bairro":"Asa Norte","localidade":"Brasília","uf":"DF","ibge":"5300108","erro":null,"error":false} | PASS |
| R5 | e-mail locked after 5 failures | HTTP 400 (0.006078s) | PASS |
| R6 | lock counter lives in Redis with the 15-min TTL | count=5 ttl=900 | PASS |
| R7 | lock ignores e-mail case | HTTP 400 (0.003805s) | PASS |
| R8 | ViaCEP rate-limit counter lives in Redis | keys=1 | PASS |
| D1 | lock survives an API restart | HTTP 400 (0.178518s) | PASS |
| D2 | CEP served after restart | HTTP 200 (0.041697s) | PASS |
| X1 | login with Redis down | HTTP 200 (1.083291s) | PASS |
| X2 | next login skips Redis (no timeout paid) | 0.035614s | PASS |
| X3 | CEP lookup with Redis down (straight to ViaCEP) | HTTP 200 (1.533847s) | PASS |
| X4 | lockout still works with Redis down (memory) | HTTP 400 (0.002246s) | PASS |
| X5 | an unrelated e-mail is not locked | HTTP 400 (0.020711s) | PASS |
| X6 | outage logged | warnings=1 | PASS |
| B1 | login works after Redis comes back | HTTP 400 (0.065008s) | PASS |
| B2 | counters are written to Redis again | count=1 | PASS |
| B3 | CEP lookup after Redis comes back | HTTP 200 (0.466901s) | PASS |
| B4 | cache is filled in Redis again | TTL=604800 | PASS |
| L1 | password grant hits 429 within capacity + 1 requests | HTTP 429 after 20 requests | PASS |
| L2 | token rate-limit counter lives in Redis | vanep:rate-limit:auth:172.18.0.1|/oauth2/token | PASS |
| L3 | refresh grant is not rate limited (web server shares one IP) | HTTP 400 | PASS |

## Notes

- X1 pays the 1s Redis timeout once (the call that detects the outage); X2 shows the following calls skip Redis for 30s.
- X3 pays the same single timeout for the ViaCEP cache, plus the ViaCEP round trip.
- Found during this run and **fixed in this change**: the auth `RateLimitingFilter` never saw `POST /oauth2/token` nor `POST /login`, because it was a plain servlet filter ordered after Spring Security, which answers those endpoints itself. It now runs right before the Security chain. On `/oauth2/token` it limits only the mobile password grant: the web frontend's server exchanges codes and refreshes tokens for every web user from a single IP, and those grants cannot guess passwords (L3). L1 reaches 429 before 31 requests because the earlier scenarios already used part of the same 60s window.
