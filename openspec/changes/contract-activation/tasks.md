> **Fase 5 do spike "Propostas e Contratos" (V2).** Esta change é dividida em 6 PRs pelas regras 36 a 43, **em sequência** sobre a branch `VAN-33/spec-contract-activation`, que só traz esta change do openspec: cada branch nasce da anterior e cada PR aponta a anterior como `--base`. Ver o grafo no fim do `design.md`. A task no Genwork é a **VAN-33**: a chave vai no título e na branch de cada PR (regra 47).
>
> ```
> main ─ spec ─ PR 1 ─ PR 2 ─ PR 3 ─ PR 4 ─ PR 5 ─ PR 6
> ```

> [!IMPORTANT]
> **As decisões de produto estão no D1 do `design.md`.** A regra "um horário por dependente" passa a considerar o período (D2) e vale igual no envio, no aceite, na assinatura, na restauração e na retirada.

> [!NOTE]
> **A ocupação por data é da VAN-127 (#396).** Esta change não mexe no `DriverOccupancyService`. Se a VAN-127 entrar antes do PR 5, conferir que a lista de alunos e a ocupação leem os mesmos estados.

## Preparação

- [x] Ler `constitution.md` inteiro antes de qualquer trabalho (`openspec/rules.md` regra 1)
- [x] Revisar `proposal.md`, `design.md` e os specs (`contract-slot-period`, `service-request-slot-check`, `competing-negotiation-retirement`, `contract-term-transitions`, `driver-students-upcoming`, `contract-activation-notifications`, `notification-delivery`)
- [x] Atualizar a `main` local (`git pull`): ela precisa da `contract-signature` e da `deeplinks` (VAN-100)
- [x] **Confirmar o número de Flyway** na `main` e nas branches remotas (`git ls-tree`) e com `make check-migrations`. Esta change usa `V95`, com a `main` em `V92` e `V93`/`V94` em PRs abertos. **Reconfirmar antes do merge do PR 3** (R7)
- [ ] Atualizar a descrição da VAN-33 no Genwork com o escopo desta change e as decisões do D1
- [x] Branch `VAN-33/spec-contract-activation` a partir da `main`, só com `openspec/changes/contract-activation/`. É a base da pilha

## 1. PR 1 — Horário reservado pelo período

> Goal: um contrato só toma o horário do dependente durante o próprio período; o contrato do ano que vem com outro motorista deixa de colidir com o deste ano.
> Depends on: `VAN-33/spec-contract-activation` | Parallel with: —
> Order: test → repository → service

- [x] 1.1 Criar branch `VAN-33/1-slot-by-period` a partir da `VAN-33/spec-contract-activation`
- [x] 1.2 Testes no `ContractItemRepositoryTest`: a busca dos horários com período devolve só contratos `SIGNED`, `ACTIVE` ou `SUSPENDED` cujo período cruza o pedido, inclusive quando um termina no mesmo dia em que o outro começa
- [x] 1.3 Testes de serviço dos cenários de `contract-slot-period`:
    - **aceite:** proposta de 2028 com um contrato `ACTIVE` de 2027 gera o contrato; períodos que se cruzam continuam com 409 `proposal.accept.slot_taken`;
    - **assinatura:** `PATCH` para `SIGNED` e `markSignedBySignature` (`SLOT_TAKEN`) só com período cruzado;
    - **restauração:** 409 `contract.item.slot_conflict` só com período cruzado;
    - **outro trecho:** nunca colide.
- [x] 1.4 `ContractItemRepository.findSlotsByDependentIdAndContractStatusIn` com `from` e `to`; `ContractService.collidesWithSignedContract` recebe o período; os quatro chamadores passam o período do próprio contrato (D2). Testes 1.2 e 1.3 verdes, e os testes de aceite, assinatura e restauração que já existem continuam verdes
- [x] 1.5 `make lint` + testes afetados (`ContractItemRepositoryTest`, `ContractServiceTest`, `ContractGenerationServiceTest`, `ContractSignatureReconcilerTest`)
- [x] 1.6 QA da regra 55, registrado no `qa.md`: rematrícula com outro motorista (contrato `ACTIVE` no ano atual, aceite e assinatura no ano seguinte) e períodos cruzados recusados; regressão do aceite e da assinatura da `contract-signature`

## 2. PR 2 — Recusa no envio da solicitação

> Goal: a família não consegue pedir a outro motorista um horário que o dependente já tem contratado.
> Depends on: PR 1 | Parallel with: —
> Order: test → repository → policy → service → mensagens

- [x] 2.1 Criar branch `VAN-33/2-request-slot-check` de dentro da branch do PR 1
- [x] 2.2 Testes do `ServiceRequestSlotPolicyTest` (unitário): `needsOutbound` bate com `OUTBOUND`, `needsReturn` com `RETURN`; dia sem o trecho não bate; irmãos devolvem só os horários de quem bate
- [x] 2.3 Testes do `ContractItemRepositoryTest`: `findContractedSlotsOfDependents` devolve os horários e o `ends_on` de contratos `SIGNED`, `ACTIVE` ou `SUSPENDED` com `ends_on` a partir da data pedida, numa consulta para vários dependentes; `AWAITING_SIGNATURES` fica de fora
- [x] 2.4 Testes do controller dos cenários de `service-request-slot-check`: 422 `service_request.item.slot_taken` com `takenSlots` (`dependentToken`, `weekday`, `leg`); nada gravado (solicitação, vínculo, conversa); só o trecho livre, contrato que termina antes e `AWAITING_SIGNATURES` deixam enviar
- [x] 2.4a Testes do `ContractReadinessServiceTest` e do `ContractReadinessControllerTest` dos cenários de `contractedSlots`: horário contratado com motorista e fim; `AWAITING_SIGNATURES` e `ENDED` fora; sem `dependentTokens`, lista vazia; `ready` e `missing` sem mudança
- [x] 2.5 `findContractedSlotsOfDependents`, `ServiceRequestSlotPolicy` e a conferência em `ServiceRequestService.send` depois de montar o rascunho e antes do vínculo (D3); `service_request.item.slot_taken` em `messages*.properties`. Testes 2.2 a 2.4 verdes
- [x] 2.5a `ContractedSlotResponseDTO` e `contractedSlots` em `ContractReadinessResponseDTO`, lidos pela mesma consulta com `ends_on >= hoje` (D3). Testes 2.4a verdes
- [x] 2.6 `make lint` + testes afetados + `make audit-n-plus-one-suite`
- [x] 2.7 QA da regra 55, registrado no `qa.md`: envio para um horário contratado (422 com `takenSlots`), envio só do trecho livre, envio para depois do fim do contrato, prontidão com `contractedSlots`; regressão do envio da `service-request-proposal`

## 3. PR 3 — Retirada dos concorrentes

> Goal: quando um contrato fica `SIGNED`, as solicitações abertas com outros motoristas para o mesmo horário saem, e os contratos concorrentes aguardando assinatura são cancelados.
> Depends on: PR 2 | Parallel with: —
> Order: test → migration → model → policy → service → job → visões

- [x] 3.1 Criar branch `VAN-33/3-competing-retirement` de dentro da branch do PR 2
- [x] 3.2 Testes do `CompetingNegotiationPolicyTest` (unitário): solicitação ou contrato concorre só com (dependente, dia, trecho) em comum; um irmão que bate leva a solicitação inteira; solicitação com início depois do `ends_on` não concorre; contrato com período que não cruza não concorre
- [x] 3.3 Testes do `CompetingNegotiationServiceTest` dos cenários de `competing-negotiation-retirement`:
    - **solicitação:** `WITHDRAWN` com `CONTRACTED_ELSEWHERE`, proposta `SENT` fechada como `DECLINED`, evento `RetiredForCompetingContract`;
    - **contrato:** `CANCELLED` com `CONTRACTED_ELSEWHERE` e `CANCEL_SIGNATURE_DOCUMENT` só quando o envio foi pedido; contrato sem documento cancelado pelo `changeStatus`; contrato que já saiu de `AWAITING_SIGNATURES` fica como está;
    - **idempotência:** rodar duas vezes não muda nada nem publica evento de novo;
    - **contrato que deixou de estar `SIGNED`/`ACTIVE`:** nada acontece.
- [x] 3.4 Testes do pedido do job: `changeStatus` para `SIGNED` (admin e assinatura) e `restore` de contrato `SIGNED`/`ACTIVE` enfileiram `RETIRE_COMPETING_NEGOTIATIONS` no mesmo commit; rollback não deixa job
- [x] 3.5 Migration `V95__contract_activation.sql` (D10): `service_request.withdrawal_reason` com os dois `CHECK`s e comment; `contract_document_cancel_reason_check` com `CONTRACTED_ELSEWHERE`. Conferir que sobe sobre um banco com solicitações e contratos da fase 4
- [x] 3.6 `ServiceRequestWithdrawalReason`, coluna no `ServiceRequestModel`; `ContractCancelReason.CONTRACTED_ELSEWHERE` com o aviso só ao motorista no `ContractNoticeService` e `contract.cancel.reason.CONTRACTED_ELSEWHERE` em `messages*.properties`; teste no `ContractNoticeServiceTest`
- [x] 3.7 `ServiceRequestEvent.RetiredForCompetingContract(requestToken, driverUid)`, publicado só pelo `withdrawForCompetingContract`; o `withdraw` da família, a recusa da proposta e o bloqueio continuam sem ele (teste do `withdraw` sem evento)
- [x] 3.8 Pacote `competingnegotiation`: `CompetingNegotiationPolicy`, `CompetingNegotiationService`, `RetireCompetingNegotiationsJobHandler` e `JobType.RETIRE_COMPETING_NEGOTIATIONS` com a política de tentativas da fila; consultas das candidatas com itens e dias numa busca cada (regra 17). Testes 3.2 a 3.4 verdes
- [x] 3.9 `withdrawalReason` nas duas visões da solicitação (DTO e mapper); teste do controller
- [x] 3.10 `ServiceRequestSeeder` com uma solicitação `WITHDRAWN` e `CONTRACTED_ELSEWHERE` (D11); seed rodando num banco limpo
- [x] 3.10a `contract` (token, status e motivo do cancelamento) no resumo da proposta atual e filtro `awaitingSignature` na lista do responsável; testes do mapper, do serviço e do controller
- [x] 3.11 `make lint` + testes afetados + `make audit-n-plus-one-suite`
- [x] 3.12 QA da regra 55, registrado no `qa.md`: duas solicitações e duas propostas aceitas para o mesmo horário, assinatura de uma no sandbox; a outra solicitação `WITHDRAWN` com o motivo, o outro contrato `CANCELLED` com o documento bloqueado na Autentique; outro trecho continua aberto; regressão do QA da `contract-signature`

## 4. PR 4 — Ativação, encerramento e limite do admin

> Goal: o contrato entra em vigor na data de início e encerra depois do fim sem ninguém agir; o admin só ativa a partir da data de início.
> Depends on: PR 3 | Parallel with: —
> Order: test → service → varredura

- [x] 4.1 Criar branch `VAN-33/4-contract-term` de dentro da branch do PR 3
- [x] 4.2 Testes do `ContractTermServiceTest` dos cenários de `contract-term-transitions`: ativa `SIGNED` com `starts_on <= hoje`; não ativa antes; encerra `ACTIVE` e `SUSPENDED` com `ends_on < hoje`; encerra antes de ativar na mesma rodada; um contrato que falha não para os outros e continua como estava; o aluno juntado sai na ativação; o vínculo é recalculado no encerramento; `ContractTermEvent.Started` só quando `starts_on == hoje`
- [x] 4.3 Testes do `PATCH` do admin: `ACTIVE` antes de `starts_on` responde 422 `contract.activation.before_start` e não muda nada; na data de início, ativa
- [x] 4.4 `Clock` no `ContractService` (`inForce` e a data de hoje); `changeStatus` recusa `ACTIVE` antes de `starts_on` (D7); `contract.activation.before_start` em `messages*.properties`
- [x] 4.5 `ContractTermService` com `endDue` e `activateDue`, um contrato por transação, em lotes de `vanep.expiry-sweep.batch-size`, com `WARN` na falha (D6); `ContractTermEvent.Started`
- [x] 4.6 `ExpirySweepService` chama `endDue` e depois `activateDue`, depois de propostas e solicitações, e loga as contagens. Testes 4.2 e 4.3 verdes e o `ExpirySweepServiceTest` atualizado
- [x] 4.7 Conferir o `ContractSeeder` num banco limpo: a ativação continua passando porque o contrato semeado começa hoje (D11)
- [x] 4.8 `make lint` + testes afetados
- [x] 4.9 QA da regra 55, registrado no `qa.md`: contrato `SIGNED` com `starts_on` hoje ativado pela varredura acelerada (dependente na rota do dia, aluno juntado retirado); contrato com `ends_on` ontem encerrado; `PATCH` antes do início recusado. Antes do deploy no staging, contar com SQL os contratos que a primeira rodada vai mudar (R2)

## 5. PR 5 — Lista de alunos com contrato assinado

> Goal: o motorista vê na lista de alunos quem começa depois, com a data de início, sem que a rota do dia mude.
> Depends on: PR 4 | Parallel with: —
> Order: test → repository → service → DTO

- [ ] 5.1 Criar branch `VAN-33/5-students-upcoming` de dentro da branch do PR 4
- [ ] 5.2 Testes do repositório: `findStudentsOfDriver` traz `ACTIVE` em vigor e `SIGNED` com `ends_on >= hoje`, com `startsOn`, respeitando o filtro de veículo; a lista de não vinculados esconde o juntado cujo dependente tem contrato `SIGNED` com o motorista
- [ ] 5.3 Testes do controller dos cenários de `driver-students-upcoming`: `startsOn` na linha de contrato e `null` na de não vinculado; o juntado aparece uma vez; o contrato cancelado não aparece; a rota do dia não traz o `SIGNED`
- [ ] 5.4 `findActiveStudentsOfDriver` vira `findStudentsOfDriver`; `ContractStudentRowDTO` e `DriverStudentResponseDTO` com `startsOn`; consulta dos não vinculados ajustada (D8). Testes 5.2 e 5.3 verdes
- [ ] 5.5 `make lint` + testes afetados + `make audit-n-plus-one-suite`
- [ ] 5.6 QA da regra 55, registrado no `qa.md`: contrato `SIGNED` que começa em 30 dias na lista com `startsOn` e fora da rota; ativado, continua na lista e entra na rota; regressão do QA da `driver-students-family`

## 6. PR 6 — Avisos

> Goal: o motorista sabe quando uma solicitação é retirada, e as duas partes recebem o "início do transporte" pela manhã.
> Depends on: PR 5 | Parallel with: —
> Order: test → push agendado → ouvintes → textos

- [ ] 6.1 Criar branch `VAN-33/6-activation-notices` de dentro da branch do PR 5
- [ ] 6.2 Testes do `NotificationService`: a sobrecarga com `pushAt` grava a notificação na hora e enfileira `SEND_PUSH` com `runAt` igual a `max(agora, pushAt)`
- [ ] 6.3 Testes do ouvinte dos cenários de `contract-activation-notifications`:
    - **`SERVICE_REQUEST_WITHDRAWN`:** só ao motorista e só na retirada automática, sem o nome do outro motorista, com o deeplink da solicitação; a retirada pela família e a recusa da proposta não mandam;
    - **`CONTRACT_STARTED`:** às duas partes com o deeplink do contrato e o push às 6 h; ativação atrasada ou pelo admin não manda.
- [ ] 6.4 `NotificationType.SERVICE_REQUEST_WITHDRAWN` e `CONTRACT_STARTED`; títulos e textos do D9 em `messages*.properties`; métodos no `NotificationEventListener` (`BEFORE_COMMIT`)
- [ ] 6.5 `vanep.contract-term.start-notice-time=06:00` no `application.properties`; sobrecarga de `notifyUser` com `pushAt`. Testes 6.2 e 6.3 verdes
- [ ] 6.6 Testes inteiros verdes (`./mvnw verify -B`), `make lint` e `make audit-n-plus-one-suite`
- [ ] 6.7 QA da regra 55, registrado no `qa.md`: retirada automática com o push no app de teste e retirada pela família sem push; contrato ativado no dia com o push agendado; regressão do QA da `fcm-push`

## Depois do merge

- [ ] Arquivar esta change no `openspec/specs`, junto da `contract-generation`, da `service-request-proposal` e da `driver-students-family` se ainda não estiverem arquivadas
- [ ] Atualizar o spike de Propostas e Contratos (Andamento: fase 5 entregue; "Momento da retirada" decidido)
- [ ] App (vanep-mobile), change própria a partir do estudo "Estudo · Ativação do contrato (VAN-33)" do canvas: "Início em" e "Em vigor" no contrato e na lista de alunos, solicitação retirada, folha de horário já contratado no envio, motivo novo no contrato cancelado e os dois pushes com deeplink
