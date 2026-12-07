## Why

Todo aluno do motorista deveria estar ligado a uma van, mas alguns ficam sem: o aluno avulso cadastrado sem van (a API aceita, só o app sempre manda), o aluno cuja van foi removida num `PATCH` com `vehicleToken: null`, os alunos de uma van excluída (a exclusão zera a van deles) e os contratos criados pelo admin antes da V87. Um aluno sem van conta na ocupação de **todas** as vans do motorista e some da organização por van (VAN-127, situação 6).

## What Changes

**Fase 1 — não nascem mais alunos sem van**

- `POST /api/drivers/me/unlinked-passengers` passa a exigir `vehicleToken` (400 `unlinked_passenger.vehicle_token.required`).
- `PATCH /api/drivers/me/unlinked-passengers/{token}` recusa `vehicleToken: null` (400 `unlinked_passenger.field.null`); trocar de van continua valendo.
- `DELETE /api/vehicles/{token}` recusa a van que ainda tem alunos avulsos ou contratos em andamento (aguardando assinaturas, assinado, ativo ou suspenso) com 409 `vehicle.in_use`. A exclusão não zera mais a van de ninguém.

**Fase 2 — os que já existem** (empilhada na fase 1)

- Migração `V92`: aluno avulso ou contrato em andamento apontando para uma van excluída fica sem van; quando o motorista tem uma única van ativa, os sem van recebem essa van. Contratos encerrados e cancelados ficam como estão.
- `PUT /api/drivers/me/students/{token}/vehicle` (`{"vehicleToken": "..."}`, 204): o motorista escolhe a van de um aluno da lista. Para o aluno avulso, a van muda; para o aluno de contrato (token do item), a van vale para o contrato inteiro e só é preenchida quando está vazia (409 `driver_student.vehicle.already_set`), porque a van faz parte do que foi combinado.
- A lista `GET /api/drivers/me/students` já responde `vehicleToken: null` para quem está sem van; nada muda nela.

**Fora de escopo:** o app (change própria no `vanep-mobile`); desativar van (`is_active` não muda em nenhum fluxo hoje).

## Impact

- **Código (fase 1):** `UnlinkedPassengerCreateRequestDTO`, `UnlinkedPassengerService`, `VehicleService.delete`, `UnlinkedPassengerRepository.existsByVehicleId` (sai `clearVehicleId`), `ContractRepository.existsByVehicleIdAndStatusIn`, mensagens novas nos dois idiomas.
- **Schema (fase 1):** nenhum.
- **Contrato da API (fase 1):** `vehicleToken` obrigatório na criação; `DELETE /api/vehicles/{token}` pode responder 409. O app já manda a van ao cadastrar e não tem botão de excluir van.
- **Código (fase 2):** `DriverStudentController`, `DriverStudentService.assignVehicle`, `DriverStudentVehicleRequestDTO`, `ContractRepository.findByItemTokenAndDriverIdAndStatusIn` e `fillVehicle`, mensagens novas.
- **Schema (fase 2):** `V92__students_without_a_van.sql`, só dados e o comentário de `contract.vehicle_id`. A V92 também é usada pela branch `feat/VAN-127-keep-current-proposal`: a que entrar depois na `main` renumera (o `make check-migrations` acusa).
- **Contrato da API (fase 2):** rota nova; nenhuma resposta existente muda.
