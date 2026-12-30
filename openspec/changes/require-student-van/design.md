## Context

Ver `proposal.md` (Why) e `specs/require-student-van/spec.md`.

O que já existia antes desta change:

- **Aluno avulso (`UnlinkedPassengerService` / `UnlinkedPassengerCreateRequestDTO`):** `vehicleToken` era opcional na criação e podia ser limpo com `vehicleToken: null` no `PATCH`. A validação de posse da van usava `OwnVehicleService.requireOwnActiveVehicle` em transação somente leitura, sem lock na linha do veículo.
- **Exclusão de van (`VehicleService.delete`):** adquiria lock no motorista (`driverRepository.lockById`), executava `unlinkedPassengers.clearVehicleId(vehicle.getId())` (zerando `vehicle_id` de todos os alunos avulsos da van) e fazia soft-delete do veículo sem checar alunos avulsos nem contratos em andamento.
- **Contratos (`ContractStatus`):** `ContractStatus.IN_PROGRESS` já agrupa os status em andamento (`AWAITING_SIGNATURES`, `SIGNED`, `ACTIVE`, `SUSPENDED`), e o aceite de proposta já trava a linha da van via `vehicleRepository.lockById`.

## Goals / Non-Goals

**Goals:**
- Impedir que qualquer aluno avulso seja criado sem van ou perca a van via `PATCH`.
- Impedir que uma van seja excluída enquanto possuir alunos avulsos ou contratos em andamento (`AWAITING_SIGNATURES`, `SIGNED`, `ACTIVE`, `SUSPENDED`), sem nunca zerar `vehicle_id` de nenhum aluno.
- Garantir serialização sob concorrência entre exclusão de van e criação/movimentação de aluno avulso (ou aceite de proposta), impedindo que um aluno fique apontando para uma van excluída.

**Non-Goals:**
- Migração de backfill ou endpoint para atribuir van a dados legados sem van (decidido na revisão da PR #395: o problema não chega à produção porque esta change fecha todas as portas antes do lançamento; em staging eventuais ajustes são manuais).
- Mudanças no aplicativo mobile (tratadas em change própria no `vanep-mobile`).
- Desativação de van (`is_active` não muda em nenhum fluxo atual).

## Decisions

### D1. `vehicleToken` obrigatório na criação e não-anulável no `PATCH`

`UnlinkedPassengerCreateRequestDTO.vehicleToken` recebe `@NotBlank(message = "{unlinked_passenger.vehicle_token.required}")`, rejeitando ausência ou string em branco com `400` (`unlinked_passenger.vehicle_token.required`) na camada de validação.

No `PATCH`, `UnlinkedPassengerService.applyVehicle` mantém a semântica de `JsonNullable`:
- campo ausente (`!isPresent()`): mantém a van atual;
- campo presente com `null`: passa por `requireNonNullField(...)` e devolve `400` (`unlinked_passenger.field.null`), mantendo a van atual;
- campo presente com token: valida posse/atividade da van e atualiza `vehicleId`.

### D2. `VehicleService.delete` bloqueia van em uso e remove `clearVehicleId`

Antes do soft-delete, `VehicleService.delete` verifica:
- `unlinkedPassengers.existsByVehicleId(vehicle.getId())` (substituindo `UnlinkedPassengerRepository.clearVehicleId`, que é removido);
- `contracts.existsByVehicleIdAndStatusIn(vehicle.getId(), ContractStatus.IN_PROGRESS)`.

Se qualquer uma retornar `true`, lança `ApiProblemException.conflict("vehicle.in_use")` (`409`). Contratos encerrados ou cancelados (`ENDED`, `CANCELLED`) não bloqueiam a exclusão e preservam o `vehicle_id` original como histórico.

### D3. Lock pessimista na linha da van (`vehicleRepository.lockById`)

Sem lock na mesma linha, uma transação de exclusão poderia checar "van vazia" enquanto outra transação vincula um aluno avulso à mesma van e faz commit, deixando um aluno apontando para uma van excluída.

- `OwnVehicleService.requireOwnActiveVehicle` é substituído por `OwnVehicleService.lockOwnActiveVehicle(DriverModel, String)` (`@Transactional`), que valida posse/atividade da van e adquire lock pessimista (`vehicleRepository.lockById(vehicle.getId())`). Se a van tiver sido excluída concorrentemente antes do lock, falha com `422` (`unlinked_passenger.vehicle.not_owned`).
- `VehicleService.delete` troca `driverRepository.lockById(...)` por `vehicleRepository.lockById(vehicle.getId())` — a mesma linha travada pelo aceite de proposta e pelas escritas de aluno avulso. Se a van já tiver sido removida concorrentemente, devolve `404` (`vehicle.not_found`).

**Alternativa descartada:** travar a linha do motorista (`driverRepository.lockById`) em todos os fluxos de escrita. Aumentaria contenção entre vans diferentes do mesmo motorista e não compartilhava a mesma trava já usada no aceite de proposta.

### Plano de PR

Entrega em 1 PR único (`fix/VAN-127-require-student-van`) a partir da `main`, dentro do limite de tamanho da constituição (~100 linhas produtivas alteradas, 0 arquivos produtivos novos, sem migration).

| Fase | Conteúdo | Depende de | Paralela com |
|---|---|---|---|
| PR 1 | Van obrigatória no aluno avulso, bloqueio de exclusão de van em uso e lock pessimista na linha da van | — | — |

```
main ─ PR 1
```

## Risks / Trade-offs

- [Contenção de lock na linha da van sob escritas simultâneas na mesma van] → Escopo restrito à mesma van e transações curtas (validação + escrita), exatamente o que garante integridade sem serializar vans distintas do mesmo motorista.
- [Clientes antigos omitindo `vehicleToken` na criação de aluno avulso] → O app já envia `vehicleToken` no cadastro; eventual cliente desatualizado recebe `400` explícito com `unlinked_passenger.vehicle_token.required`.

## Migration Plan

Nenhuma migration de schema ou dados. Para desfazer, basta reverter o PR.
