## Phases

| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| 1 | Van obrigatória no aluno avulso; van em uso não é excluída | — | — |
| 2 | Migração dos sem van; motorista escolhe a van do aluno | 1 | — |

## Phase 1 — Não nascem alunos sem van (branch `fix/VAN-127-require-student-van`)

- [x] 1.1 Testes: criação sem van, `PATCH` com van nula, exclusão de van com aluno, com contrato em andamento e sem uso; consultas de existência nos repositórios
- [x] 1.2 `vehicleToken` obrigatório na criação; `PATCH` recusa van nula
- [x] 1.3 `VehicleService.delete` recusa van em uso (409 `vehicle.in_use`); sai `clearVehicleId`
- [x] 1.4 Mensagens novas em `messages.properties` e `messages_pt_BR.properties`
- [x] 1.5 `make lint` e `make test-coverage`
- [x] 1.6 QA da regra 55 contra a API rodando, resultado no `qa.md`

## Phase 2 — Os que já existem (branch `fix/VAN-127-assign-student-van`, empilhada na fase 1)

- [x] 2.1 Testes da rota (aluno avulso, contrato sem van, contrato com van, contrato encerrado, acesso, van alheia, corpo vazio)
- [x] 2.2 Migração `V92`: van excluída vira sem van; motorista com uma única van ativa preenche os sem van (verificada no QA contra Postgres, já que os testes rodam em H2 sem Flyway)
- [x] 2.3 `PUT /api/drivers/me/students/{token}/vehicle`
- [x] 2.4 Lista de alunos: já expõe `vehicleToken: null`; nada a mudar
- [x] 2.5 `make lint` e `make test-coverage`
- [x] 2.6 QA da regra 55 contra a API rodando, resultado no `qa.md`
