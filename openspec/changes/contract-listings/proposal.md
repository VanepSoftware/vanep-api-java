## Why

O Painel Admin (`vanep-frontend`) já está pronto para filtrar, ordenar e operar contratos por situação operacional (`situation`), atalho de pendências (`needsAction`), busca (`q`), motorista (`driver`), janela de atualização (`updatedFrom`) e campos extras de documento/assinatura (VAN-125), mas `GET /api/contracts` ainda aceita apenas `documentStatus`, expõe `updatedAt` só do contrato (ignorando eventos de PDF e assinatura) e omite campos já gravados em `contract_document`. Em paralelo, o app mobile (VAN-62 / VAN-63) precisa listar e contar os contratos do usuário autenticado (responsável ou motorista) agrupados em Pendentes, Ativos e Encerrados sem fazer uma chamada por vínculo `client_driver`.

Esta change entrega as duas listagens a partir da `main` atualizada (já com a `VAN-32` / `contract-signature` mergeada), mantendo uma única regra de `situation` e última atividade compartilhada entre filtro e resposta no backend.

## What Changes

- **Última atividade em documento (`V92`):** adiciona `updated_at` em `contract_document` (com backfill pelos timestamps reais de impressão, envio, assinatura e cancelamento, excluindo reconciliações sem mudança) e passa a expor `max(contract.updated_at, contract_document.updated_at)` como `updatedAt` na resposta e na ordenação/filtro do admin.
- **Regra única de `situation` e campos extras em `ContractResponseDTO` (VAN-125):**
  - adiciona `situation` calculado a partir de `ContractStatus` e `ContractDocumentModel` por uma regra única usada tanto na montagem do DTO quanto nos filtros SQL;
  - expõe no `ContractDocumentMapper`: `signature.sendRequested` e `signature.finishedAt` para todos; `signature.deliveryFailedAt`, `signature.documentMissingAt`, `signature.cancelledAt`, `document.failedAt` e `document.failureCode` apenas quando `showAdminDetails` (`show_contract`) for verdadeiro;
  - `GET /api/contracts` passa a verificar `show_contract` da mesma forma que `GET /api/contracts/{token}` para manter a visibilidade uniforme entre lista e detalhe.
- **Filtros dinâmicos em `GET /api/contracts` (VAN-125):** substitui as duas `@Query` fixas por consulta dinâmica (Criteria / `JpaSpecificationExecutor`) combinando com `AND`: `situation` (repetível, `OR` entre valores), `needsAction=true` (`DOCUMENT_FAILED`, `SEND_FAILED`, ou `AWAITING_CLIENT`/`AWAITING_DRIVER` com falha de entrega ou documento ausente — unido com `OR` quando combinado com `situation`), `q` (nome do responsável, nome do motorista ou prefixo do token do contrato, sem acento nem maiúscula), `driver` (token do motorista), `updatedFrom` (`lastActivityAt >= updatedFrom`), `documentStatus` (mantido por compatibilidade) e `sort=updatedAt,asc|desc` sobre a última atividade. A contagem paginada (`totalElements`) aplica exatamente os mesmos predicados.
- **Lista e contadores "Meus Contratos" (`GET /api/contracts/me` e `GET /api/contracts/me/counts`, VAN-62 / VAN-63):**
  - acessível para `CLIENT` e `DRIVER` (`403` para `ASSISTANT` e `ADMIN`), trazendo contratos do vínculo onde quem chama é parte e excluindo `SUPERSEDED` e soft-deleted;
  - agrupamento por `group=PENDING|ACTIVE|CLOSED` (`PENDING` = `AWAITING_SIGNATURES`; `ACTIVE` = `SIGNED`, `ACTIVE`, `SUSPENDED`; `CLOSED` = `ENDED`, `TERMINATED`, `CANCELLED`);
  - busca opcional `q` por nome do responsável ou do motorista sem acento nem maiúscula, e ordenação específica por grupo 100% em SQL (`PENDING`: vez de quem chama primeiro e depois `deadlineAt` mais próximo; `ACTIVE`: nome da outra parte de A a Z; `CLOSED`: última atividade mais recente primeiro);
  - resposta enxuta `Page<ContractListItemDTO>` com carregamento em lote de itens e documentos (zero N+1) e `GET /api/contracts/me/counts` retornando `{ pending, active, closed }`.

**Fora de escopo:**

- Busca ou ordenação por nome de aluno (`contract_item.snapshot`) em `GET /api/contracts/me`: decisão fechada pelo **Caminho 1 (100% SQL)** para evitar duplicação de coluna em `contract_item` ou consulta em memória. **Substituído pela VAN-158:** a busca `q` passou a achar pelo nome do aluno com `exists`, ainda 100% em SQL (ver `proposals-contracts-redesign`, D3).
- Colunas `closed_at` e `records_purged_at` (VAN-90): até a VAN-90 entrar, `CLOSED` ordena e preenche `closedAt` pela última atividade (`max(contract.updated_at, document.updated_at)`), e contratos `CANCELLED` continuam incluídos normalmente.
- Mudanças no `vanep-frontend` (já implementadas) e telas do `vanep-mobile` (change própria no `vanep-mobile`).

## Capabilities

### New Capabilities

- `contract-admin-listing`: filtros combináveis, `situation` calculado por regra única, visibilidade de detalhes administrativos e ordenação/filtro por última atividade em `GET /api/contracts`.
- `contract-me-listing`: listagem paginada por grupo e contadores dos contratos do usuário autenticado (`GET /api/contracts/me` e `GET /api/contracts/me/counts`) para responsáveis e motoristas.

### Modified Capabilities

<!-- Nenhum requisito de capability existente é removido; `contract-signature` e `contract-generation` permanecem intactas e serão estendidas no arquivamento pelos campos adicionais em `ContractDocumentResponseDTO`/`ContractSignatureResponseDTO`. -->

## Impact

- **Schema:** `V92__contract_document_updated_at_and_listing_index.sql` em `src/main/resources/db/migration/` (coluna `updated_at` em `contract_document` + backfill; índice parcial `contract_client_driver_status_idx` em `contract (client_driver_id, status) where deleted_at is null`).
- **Pacotes alterados:**
  - `br.com.vanep.contract`: `ContractController` (novos filtros admin e rotas `/me` e `/me/counts`), `ContractService`, `ContractRepository` (`JpaSpecificationExecutor` + queries de listagem/contagem), `ContractItemRepository` (busca enxuta de nomes de dependentes em lote), `ContractMapper`, `ContractResponseDTO`, novo enum `ContractSituation`, nova policy/specification de filtros e novos DTOs `ContractListItemDTO`, `ContractMeGroup`, `ContractMeCountsResponseDTO`, `ContractMeSignatureDTO`.
  - `br.com.vanep.contractdocument`: `ContractDocumentModel` (`updatedAt`), `ContractDocumentRepository` (atualização explícita de `updatedAt` em todas as escritas exceto `markReconciled`), `ContractDocumentFailureListener`, `ContractSignatureSendFailureListener`, `ContractDocumentMapper`, `ContractDocumentResponseDTO`, `ContractSignatureResponseDTO`.
- **Mensagens (regras 46 e 57):** nova chave `contract.me.not_party_role` em `messages.properties` e `messages_pt_BR.properties`.
- **Branch base:** `main` (já com a `VAN-32` mergeada, `V91` no banco). As branches e PRs desta change usam a chave **VAN-125** do Genwork.
