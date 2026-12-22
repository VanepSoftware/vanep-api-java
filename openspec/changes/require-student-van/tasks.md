## Phases

| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| 1 | Van obrigatória no aluno avulso, bloqueio de exclusão de van em uso e lock pessimista na linha da van | — | — |

## Phase 1 — Não nascem alunos sem van (branch `fix/VAN-127-require-student-van`)

- [x] 1.1 Testes: criação sem van, `PATCH` com van nula, exclusão de van com aluno, com contrato em andamento e sem uso; consultas de existência nos repositórios
- [x] 1.2 `vehicleToken` obrigatório na criação (`@NotBlank`); `PATCH` recusa van nula (`unlinked_passenger.field.null`)
- [x] 1.3 `VehicleService.delete` recusa van em uso (409 `vehicle.in_use`); sai `clearVehicleId`
- [x] 1.4 Lock pessimista na linha da van (`vehicleRepository.lockById`) em `VehicleService.delete` e `OwnVehicleService.lockOwnActiveVehicle`, com testes atualizados
- [x] 1.5 Mensagens novas em `messages.properties` e `messages_pt_BR.properties`
- [x] 1.6 `make lint` e `make test-coverage` (`./mvnw clean verify -B`)
- [x] 1.7 QA da regra 55 contra a API rodando (incluindo cenários de lock concorrente `L1`–`L6`), resultado no `qa.md`
