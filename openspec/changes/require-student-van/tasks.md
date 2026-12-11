## Phases

| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| 1 | Van obrigatória no aluno avulso; van em uso não é excluída | — | — |

## Phase 1 — Não nascem alunos sem van (branch `fix/VAN-127-require-student-van`)

- [x] 1.1 Testes: criação sem van, `PATCH` com van nula, exclusão de van com aluno, com contrato em andamento e sem uso; consultas de existência nos repositórios
- [x] 1.2 `vehicleToken` obrigatório na criação; `PATCH` recusa van nula
- [x] 1.3 `VehicleService.delete` recusa van em uso (409 `vehicle.in_use`); sai `clearVehicleId`
- [x] 1.4 Mensagens novas em `messages.properties` e `messages_pt_BR.properties`
- [x] 1.5 `make lint` e `make test-coverage`
- [x] 1.6 QA da regra 55 contra a API rodando, resultado no `qa.md`
