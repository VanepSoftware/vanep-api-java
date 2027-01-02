## Why

O responsável não é avaliado no Vanep. Quem precisa de referência para decidir é ele, que confia o filho ao motorista. O app nunca teve tela para o motorista avaliar, e `GET /api/client-ratings` deixava qualquer motorista ler a avaliação de todos os responsáveis.

## What Changes

- **BREAKING**: as rotas `/api/client-ratings` deixam de existir.
- **BREAKING**: `rating` sai de `GET /api/clients`, `GET /api/clients/{token}` e `GET /api/clients/me`.
- A migration V104 remove a tabela `client_rating` e a coluna `client.rating`. Os dados são apagados de vez.
- A change `client-rating`, que nunca foi entregue como estava escrita, é removida.

`driver_rating`, a avaliação do motorista pelo responsável, não muda. `LinkRatingEligibilityPolicy` continua, porque é dela que `DriverRatingEligibilityPolicy` depende.

Esta change vale no lugar do que `rating-through-link` e `service-request-proposal` dizem sobre a avaliação do cliente.

## Impact

- **App e painel**: já tratam a nota do cliente como opcional, então a API pode ir primeiro.
- **Dados**: antes do deploy, conferir em staging e produção se há avaliação real.
