## Why

Todo aluno do motorista deveria estar ligado a uma van, mas alguns ficam sem: o aluno avulso cadastrado sem van (a API aceita, só o app sempre manda), o aluno cuja van foi removida num `PATCH` com `vehicleToken: null`, os alunos de uma van excluída (a exclusão zera a van deles) e os contratos criados pelo admin antes da V87. Um aluno sem van conta na ocupação de **todas** as vans do motorista e some da organização por van (VAN-127, situação 6).

## What Changes

**Fase 1 — não nascem mais alunos sem van**

- `POST /api/drivers/me/unlinked-passengers` passa a exigir `vehicleToken` (400 `unlinked_passenger.vehicle_token.required`).
- `PATCH /api/drivers/me/unlinked-passengers/{token}` recusa `vehicleToken: null` (400 `unlinked_passenger.field.null`); trocar de van continua valendo.
- `DELETE /api/vehicles/{token}` recusa a van que ainda tem alunos avulsos ou contratos em andamento (aguardando assinaturas, assinado, ativo ou suspenso) com 409 `vehicle.in_use`. A exclusão não zera mais a van de ninguém.

**Fase 2 — os que já existem** (empilhada na fase 1)

- Migração: aluno ou contrato apontando para uma van excluída fica sem van; quando o motorista tem uma única van ativa, os sem van recebem essa van.
- O motorista escolhe a van de um contrato sem van; a lista de alunos mostra quem está sem van.

**Fora de escopo:** o app (change própria no `vanep-mobile`); desativar van (`is_active` não muda em nenhum fluxo hoje).

## Impact

- **Código (fase 1):** `UnlinkedPassengerCreateRequestDTO`, `UnlinkedPassengerService`, `VehicleService.delete`, `UnlinkedPassengerRepository.existsByVehicleId` (sai `clearVehicleId`), `ContractRepository.existsByVehicleIdAndStatusIn`, mensagens novas nos dois idiomas.
- **Schema (fase 1):** nenhum.
- **Contrato da API (fase 1):** `vehicleToken` obrigatório na criação; `DELETE /api/vehicles/{token}` pode responder 409. O app já manda a van ao cadastrar e não tem botão de excluir van.
