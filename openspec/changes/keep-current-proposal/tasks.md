## Phase 1 — Manter atual (branch `feat/VAN-127-keep-current-proposal`)

| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| 1 | Rota `keep`, `answered_at`, notificação | — | `driver-seats-by-date` |

- [x] 1.1 Testes: repositório (responder uma vez, resumo), serviço (manter, nada pendente, versão antiga), listener e controller
- [x] 1.2 `V92` com `answered_at`; repositório e resumo
- [x] 1.3 Serviço, evento, notificação e rota
- [x] 1.4 `make lint` e `make test-coverage`
- [x] 1.5 QA da regra 55 contra a API rodando, resultado no `qa.md`
