## Why

Quando o responsável pede um ajuste, o motorista pode mandar uma nova versão ou **manter a proposta como está**. Hoje "Manter atual" não grava nada: o pedido continua pendente para os dois lados e o responsável não fica sabendo da resposta (VAN-127, item 2).

## What Changes

- `POST /api/drivers/me/proposals/{token}/keep`: o motorista responde os pedidos de ajuste pendentes da versão atual sem mudar os termos.
- Cada ajuste ganha `answeredAt` na resposta da proposta; o resumo da solicitação deixa de marcar "ajuste pendente" quando todos foram respondidos.
- Os termos não mudam. Se faltam menos de 24h para a validade, ela passa a ser agora + 24h; nunca é encurtada.
- Proposta vencida não aceita aceite, pedido de ajuste nem "Manter atual": 409 `proposal.expired`.
- O resumo da solicitação ganha `keptAt`, preenchido enquanto a proposta mantida está aguardando o responsável.
- O responsável recebe a notificação `PROPOSAL_KEPT`.
- Sem limite de pedidos de ajuste: um pedido novo depois de "Manter atual" volta a ficar pendente.
- Sem ajuste pendente, a rota responde 409 `proposal.adjustment.none_pending`.

**Fora de escopo:** e-mail para o responsável; o app (change própria no `vanep-mobile`).

## Impact

- **Código:** `DriverProposalController`, `ProposalService.keepCurrent`, `ProposalAdjustmentRepository.answerPending`, `ProposalRepository.findCurrentByServiceRequestIdIn`, `ProposalEvent.KeptCurrent`, `NotificationEventListener`, `NotificationType.PROPOSAL_KEPT`.
- **Schema:** `V92` adiciona `proposal_adjustment.answered_at`, nulo nos registros antigos.
- **Contrato da API:** rota nova; campos novos `adjustments[].answeredAt` e `keptAt` no resumo; tipo de notificação novo.
