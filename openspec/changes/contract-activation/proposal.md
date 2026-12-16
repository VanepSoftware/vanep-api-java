## Why

A fase 4 (`contract-signature`) leva o contrato gerado até `SIGNED`, e ele para ali. Ninguém o coloca em vigor na data de início: só o `PATCH` do admin chega a `ACTIVE`, e a lista de passageiros da rota só olha contrato `ACTIVE`. As outras negociações do mesmo dependente continuam abertas: o motorista que perdeu a família segue montando proposta, e um contrato concorrente aguardando assinatura só cai quando a assinatura dele termina (`SLOT_TAKEN`) ou pelo prazo de 48 h. Nada encerra o contrato no fim do período, e o contrato vencido continua segurando o horário do dependente, o vínculo e a trava do cadastro.

Esta change é a **fase 5 do spike de Propostas e Contratos** (VAN-33). As decisões de produto foram fechadas com o João em 16/12/2026 e estão em `design.md`.

## What Changes

- **O horário reservado vale pelo período do contrato:** um dependente não pode ter o mesmo (dia, trecho) em dois contratos `SIGNED`, `ACTIVE` ou `SUSPENDED` **cujos períodos se cruzam**. Hoje a conferência ignora as datas, e um contrato de 2027 impede assinar o de 2028 com outro motorista. Vale para o aceite, a transição para `SIGNED` e a restauração.
- **Solicitação com horário já contratado é recusada no envio:** se um dependente já tem o mesmo (dia, trecho) num contrato `SIGNED`, `ACTIVE` ou `SUSPENDED` que ainda vale na data de início pedida, o envio responde 422 `service_request.item.slot_taken`, com os horários ocupados no corpo. Hoje a solicitação sai e só falha no aceite. Para o app travar esses horários antes do envio, a prontidão (`GET /api/clients/me/contract-readiness`) passa a trazer `contractedSlots`, com o motorista e o fim de cada contrato.
- **Retirada das negociações concorrentes quando o contrato fica `SIGNED`:** no mesmo commit da assinatura, entra na fila um job que:
  - retira as solicitações abertas (`OPEN`, `ANSWERED`) com outros motoristas que pedem algum (dia, trecho) desse contrato no mesmo período. A solicitação inteira sai, mesmo quando só um dos irmãos bate, e fica `WITHDRAWN` com o motivo `CONTRACTED_ELSEWHERE`; a proposta vigente fecha como recusada;
  - cancela os contratos `AWAITING_SIGNATURES` concorrentes, com o motivo de cancelamento `CONTRACTED_ELSEWHERE`, e bloqueia o documento deles na Autentique pelo caminho da fase 4.

  Concorrente é só quem disputa o mesmo (dia, trecho): a ida com um motorista e a volta com outro continuam possíveis.
- **Ativação automática na data de início:** a varredura de prazos move para `ACTIVE` os contratos `SIGNED` cujo `starts_on` chegou (fuso de Brasília). Com isso os dependentes entram na lista de passageiros da rota, e o aluno não vinculado juntado ao dependente sai, como a fase 7 já faz. Contrato assinado depois da data de início entra em vigor na rodada seguinte.
- **Encerramento automático no fim do período:** a mesma varredura move para `ENDED` os contratos `ACTIVE` e `SUSPENDED` cujo `ends_on` já passou. O vínculo é recalculado, e o horário do dependente fica livre.
- **Admin só ativa a partir da data de início:** o `PATCH /api/contracts/{token}` para `ACTIVE` antes do `starts_on` responde 422 `contract.activation.before_start`. Continua sendo a ferramenta de correção.
- **Lista de alunos do motorista com quem vai começar:** `GET /api/drivers/me/students` passa a trazer os alunos de contratos `SIGNED`, com `startsOn`, para o app mostrar "Início em 03/02". A lista de passageiros da rota continua só com contrato em vigor.
- **Motivo da retirada nas visões da solicitação:** as duas visões ganham `withdrawalReason` (`CONTRACTED_ELSEWHERE`, ou nulo).
- **Avisos:**
  - ao motorista, um push quando a retirada automática encerra a solicitação dele ("Solicitação encerrada"), sem dizer com quem a família fechou. A retirada feita pela própria família continua sem aviso: a solicitação só aparece como cancelada na lista do motorista;
  - ao motorista do contrato concorrente cancelado, o aviso de "Contrato cancelado" da fase 4, com o motivo novo. A família não é avisada: foi ela que contratou outro motorista;
  - às duas partes, um push no dia do início ("Início do transporte"), às 6 h, só para o contrato que entrou em vigor na própria data de início.

**Fora de escopo:**

- Ocupação da van por data e vaga segurada por contrato aguardando assinatura: VAN-127 (`driver-seats-by-date`, PR #396).
- Lembrete de renovação, arrependimento, aditivo, rescisão e cronograma de parcelas: fase 8.
- Mensagens tipadas no chat: fase 6.
- Telas do app: change própria no vanep-mobile, a partir do estudo "Estudo · Ativação do contrato (VAN-33)" no artefato "Vanep — Telas Mobile".

## Capabilities

### New Capabilities

- `contract-slot-period`: o horário reservado do dependente vale pelo período do contrato, no aceite, na assinatura e na restauração.
- `service-request-slot-check`: a recusa no envio da solicitação com horário já contratado e os horários contratados na prontidão.
- `competing-negotiation-retirement`: a retirada das solicitações e o cancelamento dos contratos concorrentes quando um contrato fica `SIGNED`, e o motivo da retirada.
- `contract-term-transitions`: ativação e encerramento automáticos pelas datas, e o limite do admin.
- `driver-students-upcoming`: os alunos de contrato assinado na lista de alunos do motorista, com a data de início.
- `contract-activation-notifications`: os avisos de solicitação retirada e de início do transporte.

### Modified Capabilities

- `notification-delivery`: o push de uma notificação pode ser agendado para mais tarde; a notificação continua gravada na hora.

A `contract-generation`, a `service-request-proposal` e a `driver-students-family` ainda não foram arquivadas. Ao arquivar, esta change estende:
- `contract-signed-slot-conflict`: a colisão passa a considerar o período;
- `service-request`: o envio ganha a recusa por horário contratado, e a visão ganha `withdrawalReason`;
- `contract-readiness`: a prontidão ganha os horários contratados dos dependentes;
- `driver-students`: a lista ganha os alunos de contrato assinado.

## Impact

- **Schema:** uma migration (`V95`, a confirmar: `V93` e `V94` estão em PRs abertos, e a #397 precisa renumerar a sua):
  - `service_request.withdrawal_reason`, com `CHECK` (`CONTRACTED_ELSEWHERE`);
  - `contract_document_cancel_reason_check` aceita `CONTRACTED_ELSEWHERE`.
- **Pacote novo:** `br.com.vanep.competingnegotiation` (serviço, política e job da retirada).
- **Pacotes alterados:**
  - `contract`: período na colisão (`ContractService`, `ContractGenerationService`, `ContractItemRepository`); `ContractTermService` (ativação e encerramento); limite do admin em `changeStatus`; job da retirada pedido na transição para `SIGNED` e na restauração;
  - `servicerequest`: recusa por horário no envio, `withdrawalReason`, evento `RetiredForCompetingContract`;
  - `contractreadiness`: `contractedSlots` na prontidão;
  - `contractsignature`: motivo `CONTRACTED_ELSEWHERE` e o texto do aviso de cancelado;
  - `driverstudent` e `unlinkedpassenger`: lista de alunos com contrato assinado e `startsOn`;
  - `notification`: tipos `SERVICE_REQUEST_WITHDRAWN` e `CONTRACT_STARTED`, push agendado;
  - `job`: tipo `RETIRE_COMPETING_NEGOTIATIONS`;
  - `shared.service.ExpirySweepService`: passos de encerramento e ativação.
- **Configuração:** `vanep.contract-term.start-notice-time` (padrão `06:00`) em `application.properties`; nada novo no `.env`.
- **API:**
  - `POST /api/clients/me/service-requests` responde 422 `service_request.item.slot_taken` com `takenSlots`;
  - `GET /api/clients/me/contract-readiness` ganha `contractedSlots`;
  - as visões da solicitação ganham `withdrawalReason`;
  - `GET /api/drivers/me/students` traz alunos de contrato `SIGNED` e ganha `startsOn`;
  - `PATCH /api/contracts/{token}` para `ACTIVE` antes do início responde 422 `contract.activation.before_start`;
  - o bloco `signature` do contrato pode trazer `cancelReason` `CONTRACTED_ELSEWHERE`;
  - erros novos pela `ApiProblemException` (regra 57).
- **App (vanep-mobile, change própria):** "Início em" e "Em vigor" no contrato e na lista de alunos, o texto da solicitação retirada, o horário já contratado travado na tabela de dias e trechos do pedido, o motivo novo no contrato cancelado e os dois pushes novos. Nada quebra o app atual: os campos são novos, e o 422 novo usa o formato de erro da VAN-89.
- **Changes de que depende, todas já na `main`:** `contract-signature` (VAN-32), `contract-generation` (VAN-31), `service-request-proposal` (VAN-30), `driver-students-family` (VAN-57), `async-job-queue` (VAN-106/107), `fcm-push` (VAN-18) e `deeplinks` (VAN-100).
- **Task:** VAN-33 no Genwork.
