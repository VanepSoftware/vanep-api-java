## Context

O que existe hoje e importa aqui:

- **Eventos:** `ServiceRequestEvent.Sent`, `ServiceRequestEvent.Declined`, `ProposalEvent.AdjustmentRequested` e `ProposalEvent.Withdrawn` já são publicados. Os três primeiros são ouvidos pelo `NegotiationEmailService`, e os quatro pelo `NegotiationChangePublisher`, que atualiza o app aberto. O `NotificationEventListener` não ouve nenhum.
- **Entrega:** `NotificationService.notifyUser` grava a notificação e enfileira `SEND_PUSH` na mesma transação. O ouvinte roda em `BEFORE_COMMIT`: uma exceção nele desfaz a negociação, então a busca que não acha nada só registra um aviso no log.
- **Prazos:**

| Prazo | Onde está | Começa | Duração |
| --- | --- | --- | --- |
| Pedido | `service_request.expires_at` | envio, ou reabertura quando a proposta é retirada ou vence | 72 h |
| Proposta | `proposal.valid_until` | envio de cada versão | 1 a 7 dias |
| Assinatura | `SignatureDeadlinePolicy.findTurnDeadline` | envio à Autentique (família); assinatura da família (motorista) | 48 h por parte |

  `ProposalService.keepCurrent` estende a validade para dar pelo menos 24 h à família.
- **Fila:** `JobService.enqueue` aceita `runAt`. O aviso de início do transporte já usa isso para sair às 6 h.
- **Textos:** título e corpo são montados uma vez, em pt-BR, e gravados. O `ContractNoticeService` escreve o texto do push **e** do e-mail de contrato assinado e cancelado.
- **Links:** `Deeplinks` monta `/deeplink/solicitacoes/{token}`, `/propostas/{token}` e `/contratos/{token}`, e toda notificação já leva `data.deeplink`.

## Goals / Non-Goals

**Goals**

- Quem precisa agir na negociação recebe push na hora.
- Ninguém perde um prazo sem ter sido avisado, salvo quando o prazo inteiro é de 24 h ou menos.
- Todo texto cabe em um título curto e uma linha, igual ao canvas.
- Nenhuma tabela, coluna ou agendador novo.

**Non-Goals**

- Mudar o app, os e-mails ou a entrega do push.
- Agrupar notificações ou respeitar horário de silêncio.

## Decisions

### D1. Decisões de produto (29/12/2026)

| # | Pergunta | Decisão |
| --- | --- | --- |
| P1 | Quando avisar que o prazo está acabando | 24 h antes, uma vez. É quando o app já destaca o prazo, e cai na mesma hora do dia em que o prazo começou |
| P2 | Quais prazos avisam | Pedido sem resposta, proposta sem resposta e assinatura do contrato |
| P3 | Proposta com ajuste sem resposta | O aviso vai ao motorista, não à família: a vez é dele |
| P4 | Textos | Todas as notificações ficam curtas agora, no padrão do canvas, sem esperar a tela nova (VAN-162) |

Escolhas que completam essas, a confirmar na revisão desta spec:

| # | Escolha | Motivo |
| --- | --- | --- |
| P5 | Proposta retirada avisa só por push, sem e-mail | O pedido foi por push; o pedido da família reabre sozinho por mais 72 h |
| P6 | Pedido reaberto também tem aviso de prazo | É o mesmo prazo de 72 h, contado de novo |
| P7 | Motorista vê só o primeiro nome do responsável até existir contrato, nas notificações de pedido e proposta. `CHAT_MESSAGE` é exceção e leva o nome completo | É o que a tela do pedido mostra (`clientFirstName`). A conversa já entrega o nome completo ao motorista antes do contrato, então esconder só na notificação não protegeria nada |

### D2. Os quatro pushes entram no ouvinte que já existe

| Evento | Tipo novo | Recebe | Link |
| --- | --- | --- | --- |
| `ServiceRequestEvent.Sent` | `SERVICE_REQUEST_RECEIVED` | motorista | solicitação |
| `ServiceRequestEvent.Declined` | `SERVICE_REQUEST_DECLINED` | família | solicitação |
| `ProposalEvent.AdjustmentRequested` | `PROPOSAL_ADJUSTMENT_REQUESTED` | motorista | proposta |
| `ProposalEvent.Withdrawn` | `PROPOSAL_WITHDRAWN` | família | proposta |

O `NotificationEventListener` ganha um método por evento. `ProposalEvent.AdjustmentRequested` passa a levar o campo pedido (`ProposalAdjustmentField`), para o texto não depender de uma busca do último ajuste. A montagem do texto sai para um `NegotiationNoticeService` (`notification.service`), no papel que o `ContractNoticeService` tem no contrato: o ouvinte já passa de 300 linhas, e os textos agora precisam do nome da outra parte. Os métodos de proposta que já existem passam a usá-lo.

O nome vem do `client_driver` da proposta ou do pedido, nunca de `proposal.serviceRequest`: a proposta de renovação (VAN-65) não tem solicitação.

### D3. O lembrete é um job marcado para a hora certa

Quando um prazo começa, a mesma transação enfileira `REMIND_DEADLINE` para `prazo − 24 h`. Se essa hora já passou ou é agora, nada é enfileirado: um prazo de 24 h ou menos acabou de ser avisado pela própria notificação do evento.

Payload: `kind` (`SERVICE_REQUEST`, `PROPOSAL`, `CONTRACT_SIGNATURE`), `token` (do pedido, da proposta ou do contrato) e `deadline`.

| Onde agendar | Prazo |
| --- | --- |
| `ServiceRequestService.send` | `expires_at` |
| `ProposalService.closeAndReopenRequest` (retirada e vencimento) | novo `expires_at` do pedido; o token do pedido é lido antes do `reopen`, que limpa o contexto do JPA |
| `ProposalService.send` | `valid_until` |
| `ContractSignatureService.send`, depois do `markSent` | vez da família |
| `ContractSignatureReconciler.recordSignatures`, junto do `ClientSigned` | vez do motorista |

O `keepCurrent` não agenda. Se faltam mais de 24 h, o job da proposta continua valendo; se faltam menos, o aviso já saiu e a extensão é de exatamente 24 h.

**Alternativa descartada:** um passo novo no `ExpirySweepService`. Precisaria de uma coluna "já avisado" em três tabelas, zerada a cada mudança de prazo, e de três consultas por minuto. O job usa a fila que já existe e não muda o banco.

### D4. O job confere tudo de novo antes de avisar

Entre agendar e rodar passam dias. O job só avisa se as três condições valem:

1. **Ainda está esperando:** pedido `OPEN`; proposta `SENT`; contrato `AWAITING_SIGNATURES` com o documento em `AWAITING_CLIENT` ou `AWAITING_DRIVER`.
2. **O prazo é o mesmo do payload**, com tolerância de 1 segundo. O Postgres guarda microssegundos e o `Instant` do Java tem nanossegundos, então a igualdade exata falharia. Um prazo diferente tem o próprio job, ou veio do `keepCurrent`.
3. **O prazo ainda não passou:** depois de uma parada longa do worker, "quase vencendo" seria mentira.

Se alguma falha, o job termina sem erro. O destinatário é decidido nessa hora, não no agendamento:

| `kind` | Situação | Tipo | Recebe |
| --- | --- | --- | --- |
| `SERVICE_REQUEST` | `OPEN` | `SERVICE_REQUEST_EXPIRING` | motorista |
| `PROPOSAL` | sem ajuste pendente | `PROPOSAL_EXPIRING` | família |
| `PROPOSAL` | com ajuste pendente (`answered_at` nulo) | `PROPOSAL_ADJUSTMENT_EXPIRING` | motorista |
| `CONTRACT_SIGNATURE` | `AWAITING_CLIENT` | `CONTRACT_SIGNATURE_EXPIRING` | família |
| `CONTRACT_SIGNATURE` | `AWAITING_DRIVER` | `CONTRACT_SIGNATURE_EXPIRING` | motorista |

O pacote `br.com.vanep.deadlinereminder` tem o `DeadlineReminderService` (`schedule` e `remind`), o `RemindDeadlineJobHandler`, o enum `DeadlineKind` e o evento `DeadlineApproachingEvent` (tipo da notificação, token do item, usuário e prazo). O `remind` publica o evento, e o `NotificationEventListener` grava a notificação como as outras. A antecedência é `vanep.deadline-reminder.lead-time`; zero ou negativo impede a API de subir, porque todo lembrete seria descartado.

`REMIND_DEADLINE` usa a política de tentativas de `RETIRE_COMPETING_NEGOTIATIONS`. Uma nova tentativa horas depois passa pelas mesmas três conferências.

### D5. Um título curto e uma linha

O padrão vem das telas 5a e 5b do canvas: o título diz o que houve; a linha diz quem, ou até quando. Sem ponto final e sem "Toque para…".

**Já existem**

| Tipo | Título | Linha |
| --- | --- | --- |
| `CHAT_MESSAGE` | Nova mensagem | Carlos Souza |
| `PROPOSAL_RECEIVED` | Nova proposta | Carlos Souza |
| `PROPOSAL_ACCEPTED` | Proposta aceita | Maria Oliveira |
| `PROPOSAL_DECLINED` | Proposta recusada | Maria |
| `PROPOSAL_KEPT` | Proposta mantida | Carlos Souza |
| `SERVICE_REQUEST_WITHDRAWN` | Pedido encerrado | Maria fechou com outro motorista |
| `CONTRACT_DOCUMENT_READY` | Seu contrato está pronto | Revise e assine até 27/12 |
| `CONTRACT_AWAITING_DRIVER_SIGNATURE` | Contrato para assinar | Maria Oliveira · até 27/12 |
| `CONTRACT_SIGNED` | Contrato assinado | Pelas duas partes |
| `CONTRACT_STARTED` (família) | Início do transporte | Ana com Carlos Souza |
| `CONTRACT_STARTED` (motorista) | Início do transporte | Ana · Maria Oliveira |
| `CONTRACT_CANCELLED` | Contrato cancelado | Carlos Souza · prazo vencido |
| `DRIVER_APPROVED` | Cadastro aprovado | Você já pode receber pedidos |
| `DRIVER_REJECTED` | Cadastro recusado | Veja o motivo |

**Novas**

| Tipo | Título | Linha |
| --- | --- | --- |
| `SERVICE_REQUEST_RECEIVED` | Novo pedido | Maria |
| `SERVICE_REQUEST_DECLINED` | Pedido recusado | Carlos Souza |
| `PROPOSAL_ADJUSTMENT_REQUESTED` | Ajuste pedido | Maria · Valor |
| `PROPOSAL_WITHDRAWN` | Proposta retirada | Carlos Souza |
| `SERVICE_REQUEST_EXPIRING` | Pedido quase vencendo | Maria · até 31/12 |
| `PROPOSAL_EXPIRING` | Proposta quase vencendo | Carlos Souza · até 04/01 |
| `PROPOSAL_ADJUSTMENT_EXPIRING` | Ajuste sem resposta | Maria · até 04/01 |
| `CONTRACT_SIGNATURE_EXPIRING` | Assinatura quase vencendo | Carlos Souza · até 27/12 |

Estão no canvas: `CHAT_MESSAGE`, `PROPOSAL_RECEIVED`, `PROPOSAL_ACCEPTED`, `CONTRACT_DOCUMENT_READY`, `CONTRACT_AWAITING_DRIVER_SIGNATURE`, `CONTRACT_SIGNED`, `CONTRACT_STARTED` (família) e `DRIVER_APPROVED`. Os outros textos foram escritos aqui, no mesmo padrão.

Regras dos valores:

- **Motorista:** nome de exibição, inclusive em `CONTRACT_STARTED`, como hoje. Nos avisos de assinatura e de cancelamento do contrato, o nome legal que está no documento.
- **`CONTRACT_STARTED`:** tem uma chave de corpo por parte (`client.body` e `driver.body`), sem a chave `body` única dos outros tipos.
- **Responsável:** primeiro nome até existir contrato; nome completo depois. No chat, sempre o nome completo (P7).
- **Data:** `dd/MM` no fuso de Brasília. O horário exato fica na tela.
- **Ajuste:** o rótulo vem de `proposal.adjustment.field.*`, que já existe.
- **`CONTRACT_DOCUMENT_READY`:** nessa hora o contrato ainda está indo para a Autentique, então o prazo é calculado como agora + `vanep.signature.deadline`. O prazo real nunca é menor que o avisado. Se o envio para assinatura não foi pedido (assinatura digital desligada), a linha é "Revise o contrato". O pedido de envio é gravado no mesmo evento, também em `BEFORE_COMMIT`, então o `ContractSignatureDispatchListener` leva `@Order(HIGHEST_PRECEDENCE)` para rodar antes do `NotificationEventListener`.
- **`CONTRACT_CANCELLED`:** os motivos ganham uma versão curta, só da notificação:

| Motivo | Texto curto |
| --- | --- |
| `SIGNATURE_EXPIRED` | prazo vencido |
| `SLOT_TAKEN` | vaga já preenchida |
| `ADMIN_CANCELLED` | pela equipe Vanep |
| `CONTRACTED_ELSEWHERE` | fechou com outro motorista |
| `FOUND_ANOTHER_TRANSPORT` | encontrou outro transporte |
| `NO_LONGER_NEEDED` | não precisa mais |
| `DISAGREE_WITH_TERMS` | não concordou com os termos |
| `WRONG_CONTRACT_DATA` | dados errados |
| `NO_SEATS` | sem vaga na van |
| `CANNOT_SERVE_ROUTE` | não atende o trajeto |
| `OTHER` | só o nome, sem motivo |

As notificações já gravadas ficam com o texto antigo.

### D6. O e-mail deixa de usar o texto do push

`ContractNoticeService.Notice` passa a trazer o texto do push e o do e-mail. O do e-mail sai de chaves próprias (`contract.signed.email.message`, `contract.cancelled.email.message` e a versão sem motivo) com as frases de hoje. O assunto continua igual ao título, que não muda nesses dois tipos.

### D7. O que o toque precisa (VAN-142)

O back já entrega quase tudo; falta garantir com teste. Para cada tipo, o destinatário lê o item do link com 200, inclusive encerrado:

| Link | Família | Motorista |
| --- | --- | --- |
| `/solicitacoes/{token}` | `GET /api/clients/me/service-requests/{token}` | `GET /api/drivers/me/service-requests/{token}` |
| `/propostas/{token}` | `GET /api/clients/me/proposals/{token}` | `GET /api/drivers/me/proposals/{token}` |
| `/contratos/{token}` | `GET /api/contracts/{token}` | `GET /api/contracts/{token}` |

A proposta devolve `serviceRequestToken`, que o app usa para abrir a negociação. Nenhuma rota nova é necessária.

O que falta é do app (conferido na `staging` em 29/12/2026):

- **família:** a proposta já abre direto; a solicitação cai na lista de propostas, e o contrato, na aba Vans;
- **motorista:** proposta, solicitação e contrato caem na aba Propostas;
- **item de outra pessoa ou removido** (404 no pedido e na proposta; 403 `auth.forbidden` no contrato): abrir a home do papel com uma mensagem.

## Risks / Trade-offs

- **R1. O que já está em aberto no deploy não ganha lembrete.** Só prazos que começam depois recebem. O maior dura 7 dias; aceito.
- **R2. Aviso repetido se o worker cair entre gravar a notificação e concluir o job.** São duas transações. É raro, e o efeito é um push a mais; aceito.
- **R3. A VAN-169 (PR #445) já está na `staging`** e trocou o liga-desliga da assinatura por contrato (`isDigitalSignature`). O D5 decide pelo pedido de envio gravado no documento (`isSendingRequested`), e não por `isDigitalSignature`: ele só existe quando o envio foi mesmo pedido, e vale também para contrato antigo enviado pelo admin.
- **R4. VAN-65 cria propostas sem passar pelo `ProposalService.send`.** Quem entrar por último chama o `schedule` no envio da renovação e confere que a retirada sem solicitação não agenda o pedido.
- **R5. Mais pushes por negociação.** Cada prazo avisa uma vez só, e só quem está na vez.
- **R6. A família assina e a API ainda não soube** (webhook atrasado): o lembrete pode chegar a quem já assinou. A reconciliação reduz a janela; aceito.

## Plano de PRs

```
staging ─ spec ─ PR 1 (textos, pushes e prazos)
```

| Phase | Contents | Depends on | Parallel with |
| --- | --- | --- | --- |
| 1 | Textos curtos das notificações que existem, texto próprio dos e-mails, quatro pushes da negociação, teste dos links, `REMIND_DEADLINE` e avisos de prazo | spec | — |

**Exceção às regras 39 e 41:** a implementação vai em uma PR só, com cerca de 900 linhas em `src/main`. As três etapas mexem nos mesmos arquivos (`NotificationType`, `NotificationEventListener` e os textos), já estão separadas por commit e foram revisadas juntas. Dividir agora obrigaria a revisar de novo sem mudar o código.

O deploy não tem ordem obrigatória com o app.
