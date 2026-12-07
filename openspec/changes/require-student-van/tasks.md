## Phases

| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| 1 | Van obrigatória no aluno avulso; van em uso não é excluída | — | — |
| 2 | Migração dos sem van; motorista escolhe a van do contrato; lista mostra os sem van | 1 | — |

## Phase 1 — Não nascem alunos sem van (branch `fix/VAN-127-require-student-van`)

- [x] 1.1 Testes: criação sem van, `PATCH` com van nula, exclusão de van com aluno, com contrato em andamento e sem uso; consultas de existência nos repositórios
- [x] 1.2 `vehicleToken` obrigatório na criação; `PATCH` recusa van nula
- [x] 1.3 `VehicleService.delete` recusa van em uso (409 `vehicle.in_use`); sai `clearVehicleId`
- [x] 1.4 Mensagens novas em `messages.properties` e `messages_pt_BR.properties`
- [x] 1.5 `make lint` e `make test-coverage`
- [x] 1.6 QA da regra 55 contra a API rodando, resultado no `qa.md`

## Phase 2 — Os que já existem (branch empilhada na fase 1)

- [ ] 2.1 Testes da migração e dos endpoints
- [ ] 2.2 Migração: van excluída vira sem van; motorista com uma única van ativa preenche os sem van
- [ ] 2.3 Endpoint para o motorista escolher a van de um contrato
- [ ] 2.4 Lista de alunos expõe os sem van
- [ ] 2.5 `make lint`, `make test-coverage` e QA da regra 55
