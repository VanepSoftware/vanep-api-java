## Phase 1 — Vagas por data (branch `feat/VAN-127-seats-by-start-date`)

| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| 1 | `date` na ocupação, status que reservam vaga | — | `keep-current-proposal` |

- [x] 1.1 Testes: repositórios (status e data), serviço (com e sem data) e controller (data válida e inválida)
- [x] 1.2 Repositórios recebem os status; serviço escolhe ativos (hoje) ou que reservam vaga (com data)
- [x] 1.3 Controller aceita `date` ISO
- [x] 1.4 `make lint` e `make test-coverage`
- [x] 1.5 QA da regra 55 contra a API rodando, resultado no `qa.md`
