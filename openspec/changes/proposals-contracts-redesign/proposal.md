## Why

As telas de propostas, assinatura e contratos foram redesenhadas no canvas (VAN-158). Para o app mostrar o que elas pedem, a API precisa expor alguns dados a mais e receber duas respostas em formato fechado: o motivo da recusa e o conteúdo do pedido de ajuste, que hoje são texto livre.

## What Changes

**Fase 1: recusa, dados e busca**

- **BREAKING** Recusar proposta (família) e recusar pedido ou encerrar negociação (motorista) passam a receber `reason` (opção fechada, obrigatória) e `note` (mensagem opcional). As respostas trazem `declineReason` e `declineNote`.
- `POST /api/drivers/me/service-requests/{token}/open` grava a primeira vez que o motorista abriu o pedido; a resposta do motorista ganha `openedAt`.
- `GET /api/contracts/me?q=` também acha pelo nome do aluno.
- Contrato: `vehicle.manufactureYear` e `clientPhone` (só para o motorista). A van e o telefone só aparecem depois das duas assinaturas.
- **BREAKING** A família não recebe mais a van na proposta (`vehicle` nulo): ela aparece no contrato assinado.
- O PDF assinado continua abrindo depois que o contrato é cancelado.

**Fase 2: pedido de ajuste**

- **BREAKING** `POST /api/clients/me/proposals/{token}/adjustments` recebe `suggestion`, um objeto por tipo de ajuste, no lugar do texto `suggestedValue`, que deixa de existir.
- **BREAKING** O resumo da negociação troca `hasPendingAdjustment` por `pendingAdjustments`, a lista dos pedidos ainda sem resposta.
- A conversa traz `clientToken` ao lado de `driverToken`, para o app achar a conversa de um contrato sem comparar nomes.

Só existe staging: não há compatibilidade com versões antigas do app.

**Fora de escopo:** pagamentos, comissão, renovação, valor por aluno, cancelamento de contrato assinado, pedido de alteração do contrato. "Aceitar o ajuste" é o app enviando uma nova versão pela rota que já existe.

## Impact

- **Schema:** `V98` (motivo, `opened_at`) e `V99` (`suggestion`, sai `suggested_value`). A V97 está reservada pelo PR da VAN-155.
- **Código:** pacotes `servicerequest`, `proposal`, `contract` e `contractdocument`; e-mails de recusa e de ajuste; seeders.
- **App:** change de mesmo nome no `vanep-mobile`.
