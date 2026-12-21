| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| 1 | Tabela, leitura pelo secundário, lista compartilhada, "Meu dia" | — | — |
| 2 | Convite, aceite, aprovação, remoção, saída, notificações | 1 | — |
| 3 | Escrita conforme as permissões, resumo do contrato, visão do motorista | 2 | app (`vanep-mobile`) |

## Phase 1 — Base (branch `feat/VAN-93-guardian-base`)

- [x] 1.1 Testes: acesso do secundário ativo, convite ainda não aprovado, outro cliente, removido, escrita negada, lista compartilhada e sonda de N+1; "Meu dia" com dependente compartilhado
- [x] 1.2 `V94` com `dependent_guardian`; modelo, repositório e serviço
- [x] 1.3 `DependentService`: leitura pelo secundário ativo, `guardianAccess` e `GET /api/dependent/shared`
- [x] 1.4 `ClientDayService` com os itens dos dependentes compartilhados
- [x] 1.5 `make lint` e `make test-coverage`
- [x] 1.6 QA da regra 55 contra a API rodando, resultado no `qa.md`
