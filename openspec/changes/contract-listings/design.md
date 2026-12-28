## Context

Esta change consolida as entregas de backend da **VAN-125** (filtros, `situation`, campos diagnósticos e última atividade em `GET /api/contracts` para o Painel Admin já pronto em `vanep-frontend`) e da **VAN-62 / VAN-63** (`GET /api/contracts/me` e `GET /api/contracts/me/counts` para o app `vanep-mobile`), partindo da `main` atualizada (já com a `VAN-32` / `contract-signature` mergeada, `V91`).

Estado atual relevante no repositório:
- `ContractController.list` recebe apenas `ContractDocumentStatus documentStatus` e `Pageable`, chamando duas `@Query` fixas (`findPage` e `findPageByDocumentStatus`) em `ContractRepository`.
- `ContractService.findAll` chama `toResponse(..., false)`, ocultando `showAdminDetails` mesmo quando o admin possui `show_contract`.
- `ContractDocumentModel` não tem `updated_at`; todas as transições de impressão e assinatura atualizam `contract_document` via `@Modifying @Query` ou SQL nativo em savepoint (`ContractDocumentFailureListener`, `ContractSignatureSendFailureListener`), deixando `contract.updated_at` congelado.
- `ContractItemModel` tem `@ManyToOne` `contract` (`EAGER` no lado de `ClientDriverModel` em `ContractModel`, e `ScheduleModel` `EAGER` em `ContractItemModel`) e armazena `snapshot` em `jsonb` (`dependent.name`, `school.name`, `pickup`).
- Os testes rodam em **H2 (`MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE`)** sem extensão `unaccent`; o padrão do projeto para busca sem acento compatível com PostgreSQL e H2 é `LOWER(TRANSLATE(..., 'áàãâäéèêëíìîïóòõôöúùûüçñ', 'aaaaaeeeeiiiiooooouuuucn'))` (como na `V23`).

## Goals / Non-Goals

**Goals:**
- Garantir que `situation` e `needsAction` no filtro SQL de `GET /api/contracts` e na serialização de `ContractResponseDTO` usem a mesma regra única, eliminando divergência entre lista e filtro.
- Manter `updatedAt` em `ContractResponseDTO`, filtro `updatedFrom` e ordenação `sort=updatedAt` refletindo a última atividade real de contrato + documento sem alterar `contract.updated_at` nas escritas do documento nem disparar atividade falsa quando `markReconciled` roda sem novidades.
- Entregar `GET /api/contracts/me` e `GET /api/contracts/me/counts` 100% em SQL (paginação, filtro `q`, ordenação por grupo e contagem `GROUP BY`), sem N+1 e sem carregar schedules/slots na listagem resumida.

**Non-Goals:**
- Busca ou ordenação por nome de aluno (`contract_item.snapshot`) em `GET /api/contracts/me` (**Caminho 1**, decidido com o usuário para não duplicar coluna em `contract_item` nem paginar em memória). **Substituído pela VAN-158:** a busca `q` passou a achar pelo nome do aluno com `exists`, ainda 100% em SQL (ver `proposals-contracts-redesign`, D3).
- Colunas `closed_at` e `records_purged_at` (ficam para a VAN-90; até lá `CLOSED` usa a última atividade como `closedAt`).

## Decisions

### D1 — Última atividade via `contract_document.updated_at` (`V92`)

Adicionar `updated_at timestamptz not null default now()` em `contract_document` na migration `V92__contract_document_updated_at_and_listing_index.sql`, com backfill calculado pelo maior timestamp real de atividade de cada documento existente:

```sql
update contract_document
set updated_at = greatest(
    created_at,
    coalesce(rendered_at, created_at),
    coalesce(failed_at, created_at),
    coalesce(signature_send_failed_at, created_at),
    coalesce(signature_sent_at, created_at),
    coalesce(signature_client_signed_at, created_at),
    coalesce(signature_driver_signed_at, created_at),
    coalesce(signature_finished_at, created_at),
    coalesce(signature_delivery_failed_at, created_at),
    coalesce(signature_document_missing_at, created_at),
    coalesce(cancelled_at, created_at)
);
```

- **Exclusão intencional:** `signature_last_reconciled_at` fica de fora tanto do backfill quanto da atualização em runtime. `ContractDocumentRepository.markReconciled` continua atualizando apenas `signatureLastReconciledAt`: uma varredura sem novidades não deve mover um contrato parado para o fim da fila "Precisam de ação" nem fingir atividade recente.
- **Escritas que atualizam `contract_document.updated_at`:** toda escrita usa uma trava monotônica, então `updated_at` nunca anda para trás quando um evento do provedor chega fora de ordem (por exemplo, uma assinatura registrada pelo reconciliador depois de uma falha de entrega mais recente):
  - `ContractDocumentRepository` (JPQL): `document.updatedAt = case when :ts > document.updatedAt then :ts else document.updatedAt end`, com `:ts` sendo `:renderedAt` em `markReady`, `:updatedAt` (`clock.instant()`) em `markPending`, `markSendRequested` e `markDocumentFound`, `:sentAt` em `markSent`, `:signedAt` em `markClientSigned` e `markDriverSigned`, `:finishedAt` em `markFinished`, `:cancelledAt` em `markCancelled`, `:failedAt` em `markDeliveryFailed` e `:missingAt` em `markDocumentMissing`;
  - `markDocumentMissing` só avança `updated_at` na primeira detecção (`signatureDocumentMissingAt is null`): as verificações seguintes regravam `signatureDocumentMissingAt`, que serve de backoff da varredura (`staleCutoff`), sem mover a última atividade;
  - `ContractDocumentFailureListener.MARK_FAILED_SQL` (`failed_at = ?, updated_at = GREATEST(updated_at, ?)`);
  - `ContractSignatureSendFailureListener.MARK_SEND_FAILED_SQL` (`signature_send_failed_at = ?, updated_at = GREATEST(updated_at, ?)`).
- **Modelo e cálculo da última atividade:** `ContractDocumentModel` mapeia `updatedAt` com `@CreationTimestamp` (preenchido só na criação; depois disso muda apenas pelas escritas acima, nunca por dirty checking da entidade). No DTO (`ContractMapper`), `updatedAt = document == null ? contract.getUpdatedAt() : laterOf(contract.getUpdatedAt(), document.getUpdatedAt())`. Em JPQL/Criteria, a expressão equivalente é `CASE WHEN document.id IS NOT NULL AND document.updatedAt > contract.updatedAt THEN document.updatedAt ELSE contract.updatedAt END` (portável entre PostgreSQL e H2 sem função `GREATEST` com `NULL`).

**Alternativa rejeitada:** atualizar `contract.updated_at` em cada `@Modifying` de `ContractDocumentRepository` (misturaria "alteração nos termos do contrato" com "andamento da assinatura" e tocaria duas tabelas em listeners com savepoint isolado).

### D2 — Regra única de `ContractSituation` entre DTO e filtro SQL

Criar `br.com.vanep.contract.enums.ContractSituation` com os 15 valores exatos do front (`vanep-frontend/src/lib/admin/contracts/situation.ts`):
`GENERATING_DOCUMENT`, `DOCUMENT_FAILED`, `AWAITING_SEND`, `SEND_FAILED`, `AWAITING_CLIENT`, `AWAITING_DRIVER`, `FINISHING`, `AWAITING_SIGNATURES`, `SIGNED`, `ACTIVE`, `SUSPENDED`, `ENDED`, `TERMINATED`, `CANCELLED`, `SUPERSEDED`.

- **Regra em Java (`ContractSituation.deriveFrom(ContractStatus, @Nullable ContractDocumentModel)`):**
  - Se `status != AWAITING_SIGNATURES`: retorna o `ContractSituation` homônimo ao `ContractStatus`.
  - Se `document == null`: `AWAITING_SIGNATURES`.
  - Se `document.status == PENDING`: `GENERATING_DOCUMENT`.
  - Se `document.status == FAILED`: `DOCUMENT_FAILED`.
  - Se `document.status == READY`: delega a `SignatureStatus.deriveFrom(document, status)` (`NOT_SENT -> AWAITING_SEND`, `SEND_FAILED -> SEND_FAILED`, `AWAITING_CLIENT -> AWAITING_CLIENT`, `AWAITING_DRIVER -> AWAITING_DRIVER`, `FINISHING | SIGNED -> FINISHING`, `CANCELLED -> AWAITING_SIGNATURES`).
- **Paridade 1:1 com Criteria/Specification:** cada constante de `ContractSituation` define/mapeia seu próprio `Predicate` sobre `(root contract, join document)` na `ContractSpecifications` (mesma árvore de decisão em uma única classe/enum coesa). Um teste parametrizado exaustivo cobre todas as combinações válidas de `(ContractStatus, ContractDocumentModel)` comparando `ContractSituation.deriveFrom` contra o resultado da query no repositório para provar paridade total entre resposta e filtro.

### D3 — Visibilidade `show_contract` e novos campos em `ContractDocumentMapper`

- `ContractDocumentResponseDTO` passa a incluir `@Nullable Instant failedAt, @Nullable ContractDocumentFailureCode failureCode` (populados apenas quando `showAdminDetails == true`).
- `ContractSignatureResponseDTO` passa a incluir `boolean sendRequested`, `@Nullable Instant finishedAt` (para todos), e `@Nullable Instant deliveryFailedAt`, `@Nullable Instant documentMissingAt`, `@Nullable Instant cancelledAt` (apenas quando `showAdminDetails == true`).
- `ContractController.list` recebe `Authentication` e passa `SecurityHelper.hasAuthority(authentication, "show_contract")` para `ContractService.findAll(..., boolean showAdminDetails)`. O mesmo flag vai em `ContractController.update` e `ContractController.restore` (ou `hasAuthority("show_contract")`) para consistência entre rotas admin.
- `situation` e o filtro `needsAction` leem sempre o `ContractDocumentModel` e a tabela `contract_document`, nunca os campos mascarados do DTO.

### D4 — Filtros dinâmicos de `GET /api/contracts` (Criteria + `JpaSpecificationExecutor`)

`ContractRepository` passa a estender `JpaSpecificationExecutor<ContractModel>` e usar um método/specification dedicado (com query + count query explícitas ou `EntityGraph`/fetch em `Specification` sem quebrar a `countQuery`):

- Em `Specification.toPredicate(root, query, cb)`:
  - Quando `query.getResultType() != Long.class && query.getResultType() != long.class`, aplicar `root.fetch("clientDriver")...` (client, client.user, driver, driver.user) para manter 1 query para a página (zero N+1), e para a `countQuery` usar apenas `join` sem `fetch`.
  - `document` é um `Root<ContractDocumentModel>` correlacionado via `LEFT JOIN` (ou `CriteriaQuery` customizada no fragmento `ContractRepositoryCustom` caso o join sem associação JPA direta entre `ContractModel` e `ContractDocumentModel` fique mais limpo em Criteria pura).
  - **Nota de design importante:** como `ContractModel` não tem `@OneToOne` mapeado para `ContractDocumentModel` (a FK `contract_id` fica em `contract_document`), Criteria `Root.join(...)` padrão exigiria associação na entidade ou `subquery`/query customizada no `EntityManager`. Usar um **`ContractAdminQueryRepository` customizado com `EntityManager` + `CriteriaBuilder`** (ou `Root<ContractModel>` + `Root<ContractDocumentModel>` / `LEFT JOIN ContractDocumentModel` em JPQL/Criteria) permite `LEFT JOIN` explícito em uma única query para dados e uma única `COUNT` query para o total, além de suportar `ORDER BY CASE WHEN ...` pela última atividade sem limitações de `Pageable.getSort()` no `Specification`.
- **Normalização sem acento compatível com PostgreSQL e H2:**
  - Extrair helper compartilhado `AccentNormalization` (ou reutilizar `LocationNameNormalizer`) para normalizar o termo `q` em Java (`NFD` + remove diacríticos + lowercase) antes de enviar ao SQL, e no SQL aplicar `cb.lower(cb.function("translate", String.class, expr, cb.literal(ACCENTED), cb.literal(PLAIN)))` com escape de `%` e `_` no `LIKE`.
  - `q` combina com `OR`:
    - `normalized(client.user.name) LIKE %qNormalized%`
    - `normalized(driver.user.name) LIKE %qNormalized%`
    - `cb.lower(contract.token) LIKE qLowerPrefix%`
- **Ordenação (`sort`):** inspecionar `pageable.getSort()` para `updatedAt` (`ASC` ou `DESC`, padrão `DESC` quando não especificado) e traduzir para `ORDER BY lastActivityExpr ASC|DESC, contract.id DESC`. Qualquer outro campo desconhecido pode cair no fallback padrão ou manter suporte seguro do Spring Data.

### D5 — `GET /api/contracts/me` e `GET /api/contracts/me/counts` (Caminho 1 — 100% SQL)

- **Autorização:** `@PreAuthorize("isAuthenticated()")` no controller. O service resolve `UserModel caller = users.requireByToken(callerUid)`.
  - Se `caller.getType() == CLIENT`: filtra por `link.client.user.id = :userId`.
  - Se `caller.getType() == DRIVER`: filtra por `link.driver.user.id = :userId`.
  - Se `caller.getType()` for `ASSISTANT` ou `ADMIN`: lança `ApiProblemException.forbidden("contract.me.not_party_role")`.
- **Grupos (`ContractMeGroup`):**
  - `PENDING` -> `ContractStatus.AWAITING_SIGNATURES`
  - `ACTIVE` -> `ContractStatus.SIGNED, ACTIVE, SUSPENDED`
  - `CLOSED` -> `ContractStatus.ENDED, TERMINATED, CANCELLED`
  - `SUPERSEDED` e linhas com `deleted_at IS NOT NULL` ficam fora de todos os grupos e do `/counts`.
- **Busca `q` (opcional):** `LOWER(TRANSLATE(clientUser.name, ...)) LIKE %qNorm% OR LOWER(TRANSLATE(driverUser.name, ...)) LIKE %qNorm%`. Não acessa `contract_item`. **Substituído pela VAN-158:** a busca `q` passou a achar pelo nome do aluno com `exists`, ainda 100% em SQL (ver `proposals-contracts-redesign`, D3).
- **Ordenação 100% SQL por grupo:**
  - **`PENDING`:**
    - Para `CLIENT`, vez do caller = `document.id IS NOT NULL AND document.status = 'READY' AND document.signatureSentAt IS NOT NULL AND document.signatureClientSignedAt IS NULL AND document.signatureDriverSignedAt IS NULL` (`CASE WHEN ... THEN 0 ELSE 1 END ASC`).
    - Para `DRIVER`, vez do caller = `document.id IS NOT NULL AND document.status = 'READY' AND document.signatureSentAt IS NOT NULL AND document.signatureClientSignedAt IS NOT NULL AND document.signatureDriverSignedAt IS NULL` (`CASE WHEN ... THEN 0 ELSE 1 END ASC`).
    - Segundo critério (equivalente exato a `deadlineAt` crescente, pois `deadline` é constante por ambiente): `CASE WHEN document.id IS NOT NULL AND document.status = 'READY' AND document.signatureSentAt IS NOT NULL AND document.signatureDriverSignedAt IS NULL THEN COALESCE(document.signatureClientSignedAt, document.signatureSentAt) ELSE NULL END ASC NULLS LAST`, seguido de `contract.id DESC`.
  - **`ACTIVE`:**
    - `LOWER(TRANSLATE(counterpartyUser.name, ...)) ASC`, seguido de `contract.startsOn DESC, contract.id DESC`.
  - **`CLOSED`:**
    - `lastActivityExpr DESC, contract.id DESC` (onde `lastActivityExpr = max(contract.updatedAt, document.updatedAt)` até a VAN-90 introduzir `closed_at`).
- **Carregamento enxuto sem N+1:**
  - Query da página traz `ContractModel` com `join fetch` de `clientDriver`, `client.user`, `driver.user`.
  - Em lote (1 query): busca projeção `(contract.id, item.snapshot)` em `ContractItemRepository` (`findDependentNamesByContractIdIn`, **sem** `join fetch` de `schedule` nem `slots`, ordenada por `item.id ASC`), extraindo `snapshot.dependent().name()`.
  - Em lote (1 query): busca `ContractDocumentModel` via `documents.findByContractIdIn(ids)` (sem precisar carregar `template` se houver método específico, ou reutilizando `findByContractIdIn` — custo constante 1 query por página).
  - Total por página: **4 queries constantes** (page + count + dependentNames + documents), independente de `N`.
- **Contagem (`/api/contracts/me/counts`):** 1 única query `SELECT contract.status, COUNT(contract) FROM ContractModel contract ... WHERE ... AND contract.status <> SUPERSEDED GROUP BY contract.status`, somando em Java para `{ pending, active, closed }`.
- **Índice (`V92`):** `create index contract_client_driver_status_idx on contract (client_driver_id, status) where deleted_at is null;` para acelerar os filtros por vínculo e status de `/me` e `/me/counts`.

### D6 — Mensagens de erro e chaves i18n

Adicionar `contract.me.not_party_role` em `src/main/resources/messages.properties` e `src/main/resources/messages_pt_BR.properties` (regras 46 e 57).

## Risks / Trade-offs

| # | Risco | Mitigação |
|---|---|---|
| **R1** | Divergência entre o filtro SQL de `situation`/`needsAction` e `ContractSituation.deriveFrom` em Java | Centralizar as regras no mesmo módulo e validar todas as combinações possíveis de estado num teste exaustivo Java vs SQL |
| **R2** | `TRANSLATE` ou `NULLS LAST` comportarem diferente entre H2 (`MODE=PostgreSQL`) e PostgreSQL real | Testar via MockMvc/Repository no H2 e validar obrigatoriamente no QA da regra 55 contra PostgreSQL real |
| **R3** | Alguma escrita em `ContractDocumentRepository` ou listener esquecer de atualizar `updated_at` | Teste unitário/repositório em cada `@Modifying` e listener conferindo avanço de `updatedAt` (e não-avanço no `markReconciled`) |
| **R4** | `ContractItemModel.schedule` (`EAGER`) disparar N+1 se `ContractItemModel` for carregado na lista `/me` | Query específica em `ContractItemRepository` retornando projeção `(contractId, snapshot)` sem tocar na entidade/associação `schedule`, provada com `SqlStatementCounter` |
| **R5** | Busca em `GET /api/contracts/me` não encontrar contrato pelo nome da criança (Caminho 1) | Trade-off explicitamente aceito pelo usuário para manter `/me` 100% SQL sem coluna redundante em `contract_item`; resolvido na VAN-158 com `exists` sobre `dependent` (ver `proposals-contracts-redesign`, D3) |

## Migration Plan

| Migration | PR | Conteúdo |
|---|---|---|
| **V92** | 1 | `contract_document.updated_at` (`timestamptz not null default now()`) + backfill a partir dos timestamps reais (excluindo `signature_last_reconciled_at`); `create index contract_client_driver_status_idx on contract (client_driver_id, status) where deleted_at is null` |

A `main` está em `V91`. Reconfirmar numeração com `make check-migrations` antes de mergear na `main`.

## Rollout — grafo de dependência e plano de PRs

```
main
 └─ VAN-125/spec-contract-listings               (só openspec/changes/contract-listings/)
      └─ VAN-125/1-activity-situation-and-fields (V92, updated_at, ContractSituation, mapper/DTO)
           └─ VAN-125/2-admin-contract-filters   (filtros e sort em GET /api/contracts)
                └─ VAN-125/3-me-contracts-listing (GET /api/contracts/me e /me/counts)
```

| PR | Conteúdo | Depends on | Parallel with |
|---|---|---|---|
| 0 | `VAN-125/spec-contract-listings`: apenas `openspec/changes/contract-listings/` | — | — |
| 1 | `V92` (`contract_document.updated_at` + backfill + índice); atualização de `updated_at` nas escritas e listeners (exceto `markReconciled`); `ContractSituation` (regra única); novos campos no `ContractDocumentMapper` e `ContractResponseDTO` (`situation`, `updatedAt`); `show_contract` passado em `GET /api/contracts` | 0 | — |
| 2 | Consulta dinâmica em `GET /api/contracts` (`situation`, `needsAction`, `q`, `driver`, `updatedFrom`, `documentStatus`, `sort=updatedAt`), paridade Java vs SQL, auditoria N+1 e QA regra 55 | 1 | — |
| 3 | `GET /api/contracts/me` e `GET /api/contracts/me/counts` (`CLIENT`/`DRIVER`, 403 para `ASSISTANT`/`ADMIN`), busca `q` e ordenação por grupo 100% SQL, `ContractListItemDTO` enxuto com lote sem `schedule`, precedência de rota, auditoria N+1 e QA regra 55 | 2 | — |
