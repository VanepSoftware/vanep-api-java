## Context

Esta change é a **fase 5** do spike "Propostas e Contratos" (V2). A motivação está no `proposal.md`, e os requisitos nos specs. Este documento registra como eles são construídos.

O que existe hoje e importa aqui:

- **Máquina de estados:** `ContractTransitionPolicy` permite `SIGNED → ACTIVE | CANCELLED`, `ACTIVE → SUSPENDED | ENDED | TERMINATED | SUPERSEDED` e `SUSPENDED → ACTIVE | ENDED | TERMINATED`. Toda transição passa por `ContractService.changeStatus`, que trava o vínculo, confere o contrato `ACTIVE` único do par (`ensureNoActiveContract`, índice `contract_client_driver_active_key`), recalcula o vínculo e, no `ACTIVE` em vigor, retira os alunos não vinculados juntados (`retireMergedPassengers`).
- **Quem chega a `ACTIVE` hoje:** só o `PATCH` do admin, por `ContractAdminStatusService.update`, sem olhar a data. A criação de contrato pelo admin saiu na `V89`.
- **Vaga do dependente:** `ContractService.collidesWithSignedContract(item)` busca os horários do dependente em contratos `SIGNED_AND_NOT_ENDED` (`findSlotsByDependentIdAndContractStatusIn`) e compara (dia, trecho), **sem olhar datas**. É usada no aceite (`ContractGenerationService`, 409 `proposal.accept.slot_taken`), na transição para `SIGNED` (`ensureSlotsFree`, 409 `contract.item.slot_conflict`), na conclusão da assinatura (`markSignedBySignature`, `SLOT_TAKEN`) e na restauração. Antes de conferir, trava os dependentes em ordem de id.
- **Assinatura (fase 4):** `ContractSignatureReconciler.finish` trava o documento, grava os arquivos, chama `markSignedBySignature` e publica `ContractSignatureEvent.Signed`. `ContractCancellationService.cancel(documentoTravado, motivo, …)` cancela o contrato, grava o desfecho, enfileira `CANCEL_SIGNATURE_DOCUMENT` quando o envio foi pedido e publica `Cancelled`; `ContractNoticeService` decide quem recebe cada motivo.
- **Solicitação:** `ServiceRequestService.send` trava os dependentes do cliente, confere a prontidão e monta o rascunho antes de criar o vínculo e a conversa. A retirada pela família (`withdraw`) muda a solicitação para `WITHDRAWN`, fecha a proposta vigente como `DECLINED` e **não publica evento**. `service_request` tem `decline_reason` (texto do motorista) e nenhum motivo de retirada.
- **Varredura de prazos:** `ExpirySweepService.expireOverdue`, `@Scheduled` com `vanep.expiry-sweep.interval` e `batch-size`, ligada por `vanep.expiry-sweep.enabled`. Expira propostas e depois solicitações. A varredura da assinatura tem agendador próprio (`SignatureSweepScheduler`), porque espera a Autentique; o agendador tem 4 threads.
- **Índices de datas:** `contract_signed_starts_on_idx (starts_on) where status = 'SIGNED'` e `contract_active_ends_on_idx (ends_on) where status = 'ACTIVE'` existem desde a fase 1, à espera desta fase.
- **Lista de alunos:** `DriverStudentService.findMyStudents` junta `findActiveStudentsOfDriver` (contratos `ACTIVE` em vigor hoje) e `UnlinkedPassengerRepository.findStudentsOfDriver` (alunos não vinculados, menos os juntados a um dependente com contrato `ACTIVE` em vigor). A ocupação (`DriverOccupancyService`) é tratada pela VAN-127 (#396), com a ocupação por data.
- **Avisos:** `NotificationEventListener` (`BEFORE_COMMIT`) grava a notificação e enfileira `SEND_PUSH` pelo `NotificationService.notifyUser`; o `data` leva o `deeplink` (`Deeplinks.serviceRequest`, `Deeplinks.contract`). `JobService.enqueue(tipo, payload, runAt)` já aceita uma hora futura.
- **Erros:** `ApiProblemException` com `code` igual à chave da mensagem (regra 57) e `withProperty` para dados extras, como o `failedCredentials` da proposta.

## Goals / Non-Goals

**Goals**

- O contrato segue o próprio período sem ninguém agir: entra em vigor no `starts_on`, encerra depois do `ends_on`.
- Assinado um contrato, nenhuma outra negociação disputa o mesmo horário do mesmo dependente no mesmo período, e quem perdeu fica sabendo.
- A regra "um horário por dependente" passa a ser uma só em todo lugar (envio, aceite, assinatura, restauração, retirada): mesmo (dia, trecho) e períodos que se cruzam.
- Nenhuma tabela nova e nenhum agendador novo: a fase usa a varredura de prazos, a fila e o cancelamento que já existem.

**Non-Goals**

- Ocupação por data e vaga segurada por contrato aguardando assinatura (VAN-127).
- Renovação, lembrete de renovação, arrependimento, aditivo, rescisão (fase 8). O encerramento daqui é só a mudança de estado no fim do período.
- Agrupar os avisos de início do motorista num só por dia.
- Avisar o responsável secundário (VAN-93): os avisos vão ao titular, como os das fases anteriores.

## Decisions

### D1 — Decisões de produto (16/12/2026)

Fechadas com o João a partir da explicação da fase:

| # | Pergunta | Decisão |
| --- | --- | --- |
| P1 | Quando retirar os concorrentes | Na conclusão da assinatura, no commit que leva o contrato a `SIGNED` (D4) |
| P2 | O que é concorrente | Só quem disputa o mesmo (dia, trecho) do mesmo dependente; a ida com um motorista e a volta com outro continuam possíveis |
| P3 | Solicitação com irmãos em que só um bate | Sai a solicitação inteira: o preço foi dado para a família |
| P4 | Solicitação para horário já contratado | O app trava o horário antes, com os horários contratados vindos da prontidão; o envio recusa o que escapar, com os horários ocupados no corpo (D3) |
| P5 | Aluno assinado na lista do motorista | Aparece com "Início em"; a rota do dia continua só com quem está em vigor (D8). A contagem na ocupação fica com a VAN-127 |
| P6 | Encerramento no fim do período | Entra nesta fase, pelo mesmo mecanismo da ativação (D6) |
| P7 | Admin ativando na mão | Continua, mas só a partir da data de início (D7) |
| P8 | Motivo da retirada | Um motivo simples, `CONTRACTED_ELSEWHERE`, sem dizer quem (D5) |
| P9 | Aviso ao motorista na retirada pela família | Não: seria aviso demais. A solicitação aparece como cancelada na lista do motorista, como hoje (D9) |
| P10 | Aviso no dia do início | Push às duas partes, sem e-mail (D9) |
| P11 | Horário reservado com contrato de outro ano | Só colide quando os períodos se cruzam; a rematrícula com outro motorista fica possível (D2) |

Duas escolhas complementam essas e seguem o padrão da fase 4 (quem causou não é avisado, S29): o contrato concorrente cancelado avisa só o motorista dele, e a retirada da solicitação avisa só o motorista.

### D2 — O horário reservado vale pelo período do contrato

A conferência de vaga passa a considerar o período: um horário está tomado só por outro contrato `SIGNED`, `ACTIVE` ou `SUSPENDED` cujo período (`starts_on` a `ends_on`, inclusive nos dois lados) cruza o período do contrato conferido.

- `ContractItemRepository.findSlotsByDependentIdAndContractStatusIn` ganha o período (`from`, `to`) e filtra `contract.startsOn <= :to and contract.endsOn >= :from`.
- `collidesWithSignedContract` passa a receber o período explicitamente, porque no aceite o item é montado antes de ser ligado ao contrato. Os quatro chamadores passam o período do próprio contrato.
- A trava dos dependentes antes da conferência continua igual.

**Por quê:** sem as datas, um contrato de 2027 impede o de 2028 com outro motorista, e a recusa no envio (D3) impediria até de pedir orçamento na rematrícula, justamente quando as famílias negociam o ano seguinte. Com o encerramento automático (D6) o contrato velho sai de cena depois do fim, mas a rematrícula acontece antes dele.

**Alternativa descartada:** manter a regra sem datas e depender só do encerramento. Resolve o ano seguinte só depois de 15/12, e não resolve um contrato de semestre seguido de outro.

### D3 — Recusa no envio da solicitação

Em `ServiceRequestService.send`, depois de travar os dependentes e montar o rascunho e **antes** de criar o vínculo e a conversa, a API confere os horários pedidos:

- uma consulta só (`ContractItemRepository.findContractedSlotsOfDependents`) devolve (dependente, dia, trecho, `ends_on`) dos contratos `SIGNED`, `ACTIVE` ou `SUSPENDED` dos dependentes escolhidos com `ends_on >= desiredStartDate`;
- uma política pura (`ServiceRequestSlotPolicy`) cruza esses horários com os dias do rascunho: `needsOutbound` com `OUTBOUND`, `needsReturn` com `RETURN`;
- se algum bate, responde 422 `service_request.item.slot_taken` com `takenSlots` (`dependentToken`, `weekday`, `leg`) por `withProperty`, e nada é gravado.

A mensagem é genérica ("Um ou mais horários pedidos já têm contrato com outro motorista."). O par do próprio motorista já é recusado antes por `service_request.link.has_contract`.

**Trava antes do envio, pela prontidão:** o app já chama `GET /api/clients/me/contract-readiness?dependentTokens=…` ao abrir o pedido de orçamento, com todos os dependentes. A resposta ganha `contractedSlots`, a lista dos horários contratados dos dependentes pedidos: `dependentToken`, `weekday`, `leg` e `endsOn`. Sai da mesma consulta do envio, com `ends_on >= hoje` (fuso de Brasília), numa ida ao banco para todos os dependentes. O app trava na tabela de dias e trechos o horário cujo `endsOn` é igual ou posterior à data de início escolhida, com um aviso genérico de que o trecho já possui contrato. A data de início é escolhida depois de a prontidão carregar, por isso a comparação fica no app, que recalcula a trava quando a data muda, sem nova chamada. Com a trava, o 422 só aparece quando outra assinatura termina entre a abertura do pedido e o envio, e o app mostra a mensagem genérica.

**Alternativa descartada:** `startsOn` como parâmetro da prontidão, com a API decidindo quais horários travar. Custaria uma chamada a cada troca de data, sem ganho: a regra continua conferida no envio.

**Corrida com uma assinatura:** o envio trava os dependentes, e a conclusão da assinatura também (`lockAndCheckSlots`), então os dois se enfileiram. Se a solicitação passar antes da assinatura, a retirada (D4) a encerra logo depois.

### D4 — Retirada por job, pedida no commit que leva o contrato a `SIGNED`

`ContractService.changeStatus`, quando o destino é `SIGNED`, e `restore`, quando o contrato restaurado está `SIGNED` ou `ACTIVE`, enfileiram `RETIRE_COMPETING_NEGOTIATIONS` com o token do contrato. O `enqueue` é `MANDATORY`: o pedido entra no mesmo commit da assinatura, então não existe contrato assinado sem retirada pedida. O job roda segundos depois.

`CompetingNegotiationService.retireFor(contractToken)` levanta as candidatas numa transação só de leitura (passos 1 a 3) e retira cada solicitação e cancela cada contrato na sua própria transação (passos 4 e 5; o `RetireCompetingNegotiationsJobHandler` retorna `transactional() == false`):

1. Lê o contrato com os itens e os horários. Se ele não está mais `SIGNED` nem `ACTIVE`, para.
2. Busca as candidatas numa consulta cada, por id dos dependentes do contrato e sem N+1 (regra 17):
   - solicitações `OPEN` ou `ANSWERED` de outros vínculos com `desired_start_date <= ends_on`, com itens e dias;
   - contratos `AWAITING_SIGNATURES` de outros vínculos, com período que cruza o deste, com itens e horários.
3. `CompetingNegotiationPolicy`, pura, escolhe as que pedem algum (dependente, dia, trecho) do contrato (P2). Uma solicitação que bate em um irmão sai inteira (P3).
4. Em sua própria transação, cada solicitação escolhida é retirada por `ServiceRequestService.withdrawForCompetingContract`: escrita condicional de `OPEN`/`ANSWERED` para `WITHDRAWN` com `withdrawal_reason = CONTRACTED_ELSEWHERE`, a proposta `SENT` fecha como `DECLINED` sem publicar `ProposalEvent.Declined`, e sai `ServiceRequestEvent.RetiredForCompetingContract`.
5. Em sua própria transação, cada contrato escolhido tem o documento travado (`lockByContractToken`). Se ainda está `AWAITING_SIGNATURES`, é cancelado por `ContractCancellationService.cancel(documento, CONTRACTED_ELSEWHERE, null, null)`, que já cuida do bloqueio na Autentique e do evento. Um contrato antigo sem documento trava o vínculo e é cancelado pelo `changeStatus`, como o `ContractAdminStatusService` já faz.

**Por que uma transação só de leitura e uma transação por alvo:** trava apenas um documento (ou vínculo) por vez, evitando deadlock entre concorrentes e leitura de cópia velha no cache da sessão; uma falha num alvo não desfaz o que já foi encerrado, e a nova tentativa do job pula com segurança o que já saiu, sem repetir avisos.

**Por que job, e não na mesma transação da assinatura:**

- **Trava:** a conclusão da assinatura trava documento, vínculo e dependentes. Cancelar o concorrente ali travaria o documento dele, que a reconciliação dele trava primeiro: duas conclusões ao mesmo tempo se bloqueariam. No job, a ordem é a mesma da reconciliação (documento, depois vínculo), e os dependentes não são travados.
- **Isolamento:** uma falha na retirada não desfaz a assinatura; a fila tenta de novo com backoff e replay.
- **A janela de segundos é coberta pelas regras que já existem:** um aceite da proposta concorrente nesse meio recebe 409 `proposal.accept.slot_taken`, e um contrato concorrente que termine de assinar cai com `SLOT_TAKEN`.

**Sem consulta à Autentique antes de cancelar o concorrente:** a recusa e o cancelamento do admin consultam o provedor para não derrubar um contrato já assinado. Aqui não precisa: com este contrato `SIGNED` e a vaga levada, o concorrente cairia de qualquer jeito com `SLOT_TAKEN`. Se ele já tinha as duas assinaturas na Autentique, o bloqueio encontra o documento concluído, e isso conta como feito.

**Idempotência:** as escritas são condicionais, o cancelamento só acontece em `AWAITING_SIGNATURES`, e o evento só sai quando uma linha mudou. Rodar de novo não muda nada nem avisa de novo.

### D5 — Motivo da retirada e motivo do cancelamento

- `service_request.withdrawal_reason`, nulo, com `CHECK (withdrawal_reason in ('CONTRACTED_ELSEWHERE'))`, e o enum `ServiceRequestWithdrawalReason`. Só a retirada automática grava; a retirada pela família, a recusa da proposta e o bloqueio deixam nulo. As duas visões da solicitação ganham `withdrawalReason`.
- `ContractCancelReason.CONTRACTED_ELSEWHERE`, com o `CHECK` de `contract_document.cancel_reason` ampliado. É diferente de `SLOT_TAKEN` porque quem perde é outro: no `SLOT_TAKEN` o próprio contrato terminou de assinar tarde; aqui ele é cancelado porque a família assinou outro. E o aviso também é outro (D9).

**Por que enum de um valor, e não boolean:** o app lê o motivo e mostra o texto dele, como faz com o `cancelReason`, e os enums são a regra para conjuntos fixos (regra 14). Não entram outros motivos especulativos.

**Por que não o `decline_reason`:** é o texto livre do motorista na recusa dele.

### D6 — Ativação e encerramento na varredura de prazos

`ContractTermService`, no pacote `contract.service` (precisa do `changeStatus`, que é do pacote), com dois métodos chamados pelo `ExpirySweepService` depois de propostas e solicitações:

1. `endDue(today, limite)`: contratos `ACTIVE` ou `SUSPENDED` com `ends_on < today` → `ENDED`.
2. `activateDue(today, limite)`: contratos `SIGNED` com `starts_on <= today` → `ACTIVE`.

O encerramento vem antes, para que o contrato seguinte do mesmo par possa entrar em vigor na mesma rodada sem bater no `ACTIVE` único. `today` é a data em America/Sao_Paulo pelo `Clock`. O limite é o `vanep.expiry-sweep.batch-size`.

Cada contrato roda na própria transação (`TransactionTemplate`), pelo `changeStatus`, com os efeitos que ele já tem: vínculo recalculado, `ACTIVE` único conferido e alunos juntados retirados no `ACTIVE`. Uma falha (por exemplo, `contract.active_conflict`) é logada em `WARN` com o token, o contrato fica como está, e a rodada segue; a próxima tenta de novo. A ativação na data de início publica `ContractTermEvent.Started` para o aviso (D9) só quando `starts_on == today`.

**Por que na varredura de prazos, e não num agendador próprio:** são escritas locais e rápidas, sem chamada externa; a assinatura ganhou agendador próprio só porque espera a Autentique. Fica sem thread nova no agendador e sem configuração nova.

**Por que não um job por contrato:** a varredura veria o mesmo contrato vencido a cada rodada até ele mudar e enfileiraria repetido. A condição de data já é a idempotência.

**Consultas:** usam `contract_signed_starts_on_idx` e `contract_active_ends_on_idx`. O `SUSPENDED` não tem índice de data; são poucos, e a consulta filtra por estado.

### D7 — O admin só ativa a partir da data de início

`changeStatus` recusa `ACTIVE` com `starts_on` depois de hoje (422 `contract.activation.before_start`). Fica no `changeStatus`, e não no serviço do admin, para que nenhum caminho ative cedo. A reativação de um `SUSPENDED` nunca cai aqui, porque o contrato já começou.

**Por quê:** hoje um contrato ativado cedo nunca retira o aluno juntado, porque `retireMergedPassengers` só age no contrato em vigor e ninguém o chama depois.

O `ContractService` passa a usar o `Clock` também no `inForce`, que hoje lê `LocalDate.now` direto.

### D8 — Lista de alunos com quem vai começar

- `findActiveStudentsOfDriver` vira `findStudentsOfDriver`, com contratos `ACTIVE` em vigor hoje **ou** `SIGNED` com `ends_on >= today`, e a linha ganha `startsOn`.
- A consulta dos alunos não vinculados deixa de mostrar o juntado cujo dependente tem contrato `SIGNED` com o motorista, para o aluno aparecer uma vez, como linha de contrato.
- `DriverStudentResponseDTO` ganha `startsOn` (nulo para o aluno não vinculado).
- A lista de passageiros da rota e a ocupação não mudam aqui. A ocupação é da VAN-127; quem vier depois do merge dela confere se as duas leem os mesmos estados.

### D9 — Avisos

| Tipo | Quem recebe | Quando | Canal | Deeplink |
| --- | --- | --- | --- | --- |
| `SERVICE_REQUEST_WITHDRAWN` | Motorista da solicitação | Só na retirada automática | Push e notificação no app | Solicitação |
| `CONTRACT_CANCELLED` (motivo `CONTRACTED_ELSEWHERE`) | Só o motorista do contrato concorrente | Cancelamento pela retirada | Push, notificação e e-mail, como os outros cancelamentos | Contrato |
| `CONTRACT_STARTED` | Responsável e motorista | Ativação na própria data de início | Push (às 6 h) e notificação | Contrato |

Textos (pt-BR, em `messages_pt_BR.properties`):

- `SERVICE_REQUEST_WITHDRAWN`: título "Solicitação encerrada"; corpo "A família de {responsável} contratou outro motorista." Nunca o nome do outro motorista.
- Cancelado: o motivo `contract.cancel.reason.CONTRACTED_ELSEWHERE` é "a família contratou outro motorista", no texto que a fase 4 já monta.
- `CONTRACT_STARTED`: título "Início do transporte"; ao responsável "O transporte de {alunos} com {motorista} tem início hoje."; ao motorista "O transporte de {alunos} ({responsável}) tem início hoje." Os nomes vêm da foto dos itens (`findDependentNamesByContractIdIn`).

**Evento da retirada:** `ServiceRequestEvent.RetiredForCompetingContract(requestToken, driverUid)`, publicado só pela retirada automática. A retirada pela família, a recusa da proposta e o bloqueio continuam sem evento de retirada (P9).

**Push às 6 h:** a ativação roda pouco depois da meia-noite. `NotificationService.notifyUser` ganha uma sobrecarga com `pushAt`: grava a notificação na hora e enfileira o `SEND_PUSH` com `runAt = max(agora, hoje às vanep.contract-term.start-notice-time)`. O horário fica em `application.properties` (padrão `06:00`), porque é regra do produto, não do ambiente (regra 3).

**Sem aviso de início no contrato ativado atrasado ou pelo admin:** o "Contrato assinado" da fase 4 já disse a data de início, e "início hoje" seria falso.

### D10 — Modelo de dados (`V94`)

```sql
alter table service_request
    add column withdrawal_reason varchar(32),
    add constraint service_request_withdrawal_reason_check
        check (withdrawal_reason in ('CONTRACTED_ELSEWHERE')),
    add constraint service_request_withdrawal_reason_status_check
        check (withdrawal_reason is null or status = 'WITHDRAWN');

alter table contract_document
    drop constraint contract_document_cancel_reason_check,
    add constraint contract_document_cancel_reason_check check (
        cancel_reason in ('CLIENT_REFUSED', 'DRIVER_REFUSED', 'SIGNATURE_EXPIRED',
                          'SLOT_TAKEN', 'ADMIN_CANCELLED', 'CONTRACTED_ELSEWHERE'));
```

Com `comment on column` para a coluna nova. O número é o primeiro livre na hora do PR 3: hoje a `main` está em `V92`, a VAN-27 (#402) usa `V93`, a VAN-93 (#399) usa `V94`, e a #397 precisa renumerar a `V92` dela. Conferir com `make check-migrations` e nas branches remotas.

### D11 — Seeders

Mantidos em dia (regra 54: sem teste):

- `ContractSeeder`: continua ativando o contrato pelo `update`, o que só passa com D7 porque a proposta semeada começa no `desiredStartDate` da solicitação, que é hoje. Conferir isso no PR 4, com o seed rodando num banco limpo.
- `ServiceRequestSeeder`: uma solicitação `WITHDRAWN` com `CONTRACTED_ELSEWHERE`, para a tela do motorista (PR 3).

O contrato `SIGNED` que começa depois exigiria um segundo vínculo pronto no seed; o "Início em" é conferido no QA do PR 5.

## Desvios do texto do spike

| Spike | Esta change | Por quê |
| --- | --- | --- |
| "Um dependente não pode ter o mesmo (dia, trecho) em dois contratos assinados e não encerrados" | Só em contratos com períodos que se cruzam | A rematrícula com outro motorista acontece antes do fim do contrato atual (D2) |
| Encerramento no fim do período na fase 8 | Nesta fase; a renovação continua na 8 | O contrato vencido travava horário, vínculo e cadastro (P6) |
| Fase 5 sem ocupação | Lista de alunos com "Início em" aqui; a contagem na ocupação pela VAN-127 | A VAN-127 já entrega a ocupação por data (P5) |
| Avisos de "solicitação retirada" e "contrato em vigor" na fase 10 | Nesta fase | A fase 10 é feita junto da fase que cria cada evento |

## Risks / Trade-offs

| # | Risco | Mitigação |
| --- | --- | --- |
| R1 | A mudança da colisão (D2) mexe em aceite, assinatura e restauração, que já estão em produção | Os testes atuais continuam valendo (períodos iguais se cruzam) e ganham os casos de período; o QA da regra 55 repete aceite e assinatura |
| R2 | O primeiro deploy encerra de uma vez os contratos `ACTIVE` vencidos que existirem (dados antigos de staging) e ativa os `SIGNED` atrasados | É o comportamento certo. Antes do deploy, contar com SQL quantos serão afetados no staging e avisar quem usa o ambiente |
| R3 | O motorista recebe um push de início por contrato no começo do ano letivo | Android e iOS agrupam as notificações do mesmo app; juntar por dia fica para uma change própria, se incomodar |
| R4 | Um contrato que não ativa (`contract.active_conflict`) loga a cada rodada | Só acontece com dois contratos do mesmo par em vigor, o que só existirá com a renovação (fase 8), que trata o caso |
| R5 | Por segundos depois da assinatura, o motorista concorrente ainda vê a solicitação aberta | O aceite da proposta dele recebe 409, e o job fecha a solicitação logo depois (D4) |
| R6 | Com a varredura desligada (`vanep.expiry-sweep.enabled=false`), nada ativa nem encerra | Produção e staging a mantêm ligada; o admin continua podendo ativar a partir da data |
| R7 | O número da migration colide com os PRs abertos | Confirmar antes do merge do PR 3 (D10) |

## Migration Plan

1. Os PRs entram em sequência. A `V94` só acrescenta (coluna nula, `CHECK` ampliado), então voltar o código não exige voltar o banco.
2. Antes do deploy do PR 4 no staging, rodar a contagem de R2 e avisar o time.
3. O app pode subir antes ou depois: os campos são novos, e o 422 novo segue o formato da VAN-89, que o app já trata de forma genérica.

## Rollout — grafo de dependência e plano de PRs

```
main ─ spec ─ PR 1 ─ PR 2 ─ PR 3 ─ PR 4 ─ PR 5 ─ PR 6
```

A pilha é em sequência, como nas fases 3 e 4: cada branch nasce da anterior, e cada PR aponta a anterior como `--base`. Os PRs 4 e 5 não dependem dos PRs 1 a 3 e poderiam andar em paralelo; ficam na pilha para a revisão seguir a ordem da explicação e não haver conflito no `ContractService`.

| Phase | Contents | Depends on | Parallel with |
| --- | --- | --- | --- |
| PR 1 | Horário reservado pelo período (D2): consulta com período, `collidesWithSignedContract` com período nos quatro chamadores, testes de período no aceite, na assinatura e na restauração | spec | — |
| PR 2 | Recusa no envio da solicitação (D3): consulta dos horários contratados, `ServiceRequestSlotPolicy`, 422 `service_request.item.slot_taken` com `takenSlots`, mensagens, `contractedSlots` na prontidão | PR 1 | — |
| PR 3 | Retirada dos concorrentes (D4, D5): `V94`, `ServiceRequestWithdrawalReason`, `ContractCancelReason.CONTRACTED_ELSEWHERE` com o aviso só ao motorista, `RETIRE_COMPETING_NEGOTIATIONS`, `CompetingNegotiationService` e `CompetingNegotiationPolicy`, pedido no `SIGNED` e na restauração, `withdrawalReason` nas visões, `ServiceRequestEvent.RetiredForCompetingContract` na retirada automática, seeder | PR 2 | — |
| PR 4 | Ativação, encerramento e limite do admin (D6, D7): `ContractTermService`, passos na varredura de prazos, `contract.activation.before_start`, `Clock` no `ContractService`, `ContractTermEvent.Started`, seeder | PR 3 | — |
| PR 5 | Lista de alunos com contrato assinado (D8): consultas, `startsOn` na linha e no DTO, juntado sem linha duplicada | PR 4 | — |
| PR 6 | Avisos (D9): push agendado no `NotificationService`, `SERVICE_REQUEST_WITHDRAWN`, `CONTRACT_STARTED`, ouvintes, textos, `vanep.contract-term.start-notice-time` | PR 5 | — |
