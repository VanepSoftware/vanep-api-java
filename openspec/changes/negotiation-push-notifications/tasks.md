> Task no Genwork: **VAN-38**. Uma PR de implementação (`feat/VAN-38-negotiation-push-notifications`) sobre a branch da spec (`chore/VAN-38-push-notifications-spec`), executada em três etapas em sequência. O grafo está no fim do `design.md`.

## Preparação

- [x] Ler `constitution.md` inteiro (`openspec/rules.md`, regra 1)
- [x] João revisar as tabelas de texto do D5 e as escolhas P5 a P7 do D1
- [ ] Atualizar a descrição da VAN-38 no Genwork com o escopo desta change
- [x] Conferir se a VAN-169 (PR #445) e a VAN-65 já entraram na `staging` (R3, R4)
- [x] Branch `chore/VAN-38-push-notifications-spec` a partir da `staging`, só com esta change

## 1. Textos curtos (`feat/VAN-38-negotiation-push-notifications`)

> Goal: toda notificação que existe hoje tem título curto e uma linha, e os e-mails continuam iguais.

- [ ] 1.1 Testes: título e linha de cada tipo existente, com os cenários de `notification-texts`; um teste que percorre `NotificationType` e exige as chaves nos dois `messages*.properties`
- [ ] 1.2 Testes: e-mail de contrato assinado e cancelado com assunto e mensagem de hoje
- [ ] 1.3 `NegotiationNoticeService` com os textos de proposta e solicitação; nome a partir do `client_driver` (D2); primeiro nome antes do contrato (P7)
- [ ] 1.4 `NotificationEventListener` usando o serviço nos métodos que existem; `CHAT_MESSAGE` com o nome na linha
- [ ] 1.5 `ContractNoticeService.Notice` com texto do push e do e-mail; chaves `contract.signed.email.message` e `contract.cancelled.email.message`; motivos curtos (D5, D6)
- [ ] 1.6 `CONTRACT_DOCUMENT_READY` com o prazo calculado, ou "Revise o contrato" sem envio pedido; `@Order` no `ContractSignatureDispatchListener`
- [ ] 1.7 Remover as chaves de texto que ficarem sem uso

## 2. Pushes da negociação

> Goal: pedido recebido, ajuste pedido, pedido recusado e proposta retirada avisam na hora.

- [ ] 2.1 Testes do ouvinte para os cenários de `negotiation-notifications`: destinatário, tipo, texto, `deeplink`, sem a mensagem livre, destinatário inexistente
- [ ] 2.2 Teste de entrega: notificação e `SEND_PUSH` no mesmo commit; nada quando a transação é desfeita depois do evento; proposta retirada sem e-mail
- [ ] 2.3 Quatro valores em `NotificationType`, textos nos dois `messages*.properties` e quatro métodos no ouvinte; `AdjustmentRequested` com o campo pedido
- [ ] 2.4 Testes dos links (D7): cada parte lê o próprio item encerrado com 200; terceiro recebe 404 no pedido e na proposta e 403 no contrato

## 3. Prazo acabando e validação final

> Goal: quem está na vez recebe um aviso 24 h antes de o prazo acabar.

- [ ] 3.1 Testes de `DeadlineReminderService.schedule`: hora do job; nada com 24 h ou menos; exige transação aberta
- [ ] 3.2 Testes de `DeadlineReminderService.remind`: cada linha da tabela do D4; item já respondido; prazo trocado; prazo vencido; diferença só de precisão; item inexistente
- [ ] 3.3 `JobType.REMIND_DEADLINE` e `vanep.deadline-reminder.lead-time=PT24H`, validado ao subir e documentado no `.env.example`
- [ ] 3.4 Pacote `deadlinereminder`: `DeadlineKind`, `DeadlineReminderService`, `RemindDeadlineJobHandler`, `DeadlineApproachingEvent`
- [ ] 3.5 Quatro valores em `NotificationType`, textos e o método no ouvinte
- [ ] 3.6 Testes e chamadas do `schedule` nos cinco pontos do D3; `keepCurrent` sem agendar
- [ ] 3.7 Teste ponta a ponta com o relógio controlado: pedido enviado, proposta retirada, pedido reaberto, só o segundo job avisa; proposta vencida expira, reabre o pedido e agenda o lembrete novo. O `ServiceRequestService` passa a usar o `Clock` injetado
- [ ] 3.8 `make lint`, `make test-coverage` e `make audit-n-plus-one-suite`

## Conferência com a API rodando

- [ ] Pedido, ajuste, recusa e retirada entre duas contas: notificação na lista das duas, com o texto do D5
- [ ] Avisos de prazo em minutos, só no ambiente local: `vanep.deadline-reminder.lead-time` um pouco menor que o prazo testado (`PT71H58M` para o pedido, `PT47H58M` para a assinatura)
- [ ] Push num aparelho de verdade para um tipo novo, tocando para abrir o app

## Depois do merge

- [ ] Change do app: VAN-142 (abrir o item certo) e VAN-162 (tela de notificações)
- [ ] Atualizar o spike de Propostas e Contratos (fase 10) e arquivar esta change
