## Why

Todo aluno do motorista deve estar ligado a uma van ativa, mas hoje ainda há portas que permitem alunos sem van: o aluno avulso cadastrado sem `vehicleToken` (a API aceita, só o app sempre manda), o aluno cuja van é removida num `PATCH` com `vehicleToken: null`, e a exclusão de uma van em uso (que zera o `vehicle_id` dos alunos dela). Um aluno sem van conta na ocupação de **todas** as vans do motorista e some da organização por van (VAN-127, situação 6).

## What Changes

**Não nascem mais alunos sem van**

- `POST /api/drivers/me/unlinked-passengers` passa a exigir `vehicleToken` (400 `unlinked_passenger.vehicle_token.required`).
- `PATCH /api/drivers/me/unlinked-passengers/{token}` recusa `vehicleToken: null` (400 `unlinked_passenger.field.null`); omitir o campo mantém a van atual e enviar outra van ativa do motorista continua trocando.
- `DELETE /api/vehicles/{token}` recusa a van que ainda tem alunos avulsos ou contratos em andamento (`AWAITING_SIGNATURES`, `SIGNED`, `ACTIVE` ou `SUSPENDED`) com 409 `vehicle.in_use`. A exclusão não zera mais a van de ninguém.
- A exclusão da van (`VehicleService.delete`) e o vínculo de aluno avulso (`OwnVehicleService.lockOwnActiveVehicle`) passam a travar a mesma linha da van (`vehicleRepository.lockById`) para impedir intercalação concorrente entre excluir a van e vincular aluno/contrato.

**Fora de escopo:** migração de backfill/endpoint para dados legados (descartado na revisão da PR #395 — sem dados em produção e staging limpo); mudanças no app (change própria no `vanep-mobile`); desativar van (`is_active` não muda em nenhum fluxo hoje).

## Impact

- **Código:** `UnlinkedPassengerCreateRequestDTO`, `UnlinkedPassengerService`, `OwnVehicleService.lockOwnActiveVehicle`, `VehicleService.delete`, `UnlinkedPassengerRepository.existsByVehicleId` (sai `clearVehicleId`), `ContractRepository.existsByVehicleIdAndStatusIn`, mensagens novas nos dois idiomas (`messages.properties` e `messages_pt_BR.properties`).
- **Schema:** nenhum.
- **Contrato da API:** `vehicleToken` obrigatório na criação; `PATCH` com `vehicleToken: null` responde 400; `DELETE /api/vehicles/{token}` pode responder 409 (`vehicle.in_use`). O app já manda a van ao cadastrar e não tem botão de excluir van.
