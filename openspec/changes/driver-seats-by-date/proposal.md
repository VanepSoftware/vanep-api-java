## Why

Ao montar uma proposta, o motorista vê as vagas da van pela ocupação de **hoje** (`GET /api/drivers/me/occupancy`). Um contrato que só começa em fevereiro não aparece em dezembro, e uma proposta aceita que ainda espera as assinaturas não ocupa vaga nenhuma. Assim, a mesma última vaga pode ser oferecida e aceita por mais de uma família (VAN-127, item 1).

## What Changes

- `GET /api/drivers/me/occupancy` aceita `date` (ISO, `2027-02-01`), opcional.
- Com `date`, os passageiros por turno contam os contratos em vigor naquele dia que **reservam vaga**: aguardando assinaturas, assinado, ativo ou suspenso. O passageiro avulso já ligado a um desses alunos continua contando uma vez só.
- Sem `date`, nada muda: a ocupação é a de hoje, só com contratos ativos (Van Central e auxiliar).
- Com `date`, `students` e `studentsWithFamily` contam os mesmos status das vagas.

**Fora de escopo:** barrar o aceite de uma proposta quando a van está cheia; o app (change própria no `vanep-mobile`).

## Impact

- **Código:** `DriverOccupancyController`, `DriverOccupancyService`, `ContractItemRepository.countPassengersByShift` (antes `countActivePassengersByShift`) e `UnlinkedPassengerRepository.countPassengersByShift` recebem os status.
- **Schema:** nenhum.
- **Contrato da API:** parâmetro novo e opcional; nenhuma resposta muda sem ele.
