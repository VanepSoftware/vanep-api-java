> **Listagens e filtros de contratos (VAN-125 + VAN-62/VAN-63).** Esta change é dividida em 3 PRs pelas regras 36 a 43, **em sequência** sobre a branch `VAN-125/spec-contract-listings` (criada a partir da `main`), que só traz esta change do OpenSpec: cada branch nasce da anterior e cada PR aponta a anterior como `--base`. Ver o grafo no fim do `design.md`. A chave no Genwork é **VAN-125** (citando VAN-62/VAN-63 nas descrições).
>
> ```
> main ─ spec ─ PR 1 ─ PR 2 ─ PR 3
> ```

> [!NOTE]
> **Decisão fechada para `GET /api/contracts/me` (Caminho 1):** busca `q` por nome do responsável e do motorista, e ordenação de `ACTIVE` pelo nome da outra parte (A–Z), 100% em SQL — sem ler ou ordenar por `contract_item.snapshot` antes da paginação. **Substituído pela VAN-158:** a busca `q` passou a achar pelo nome do aluno com `exists`, ainda 100% em SQL (ver `proposals-contracts-redesign`, D3).

## Preparação

- [x] Ler `constitution.md` inteiro antes de qualquer código (regra 1)
- [x] Revisar `proposal.md`, `design.md` e os dois specs (`contract-admin-listing`, `contract-me-listing`)
- [x] **Confirmar o número de Flyway** na `main` e nas branches remotas (`make check-migrations`): esta change usa `V92`, com a `main` em `V91`. Reconfirmar antes do merge do PR 1
- [x] Branch `VAN-125/spec-contract-listings` a partir da `main`, só com `openspec/changes/contract-listings/`

## 1. PR 1 — Última atividade (`V92`), regra única de `situation` e campos diagnósticos

> Goal: `contract_document` passa a registrar `updated_at` em todas as mudanças reais (exceto reconciliação sem novidade), `ContractResponseDTO` expõe `situation`, `updatedAt` como última atividade, e todos os campos de documento/assinatura com a visibilidade `show_contract` uniforme entre lista e detalhe.
> Depends on: `VAN-125/spec-contract-listings` | Parallel with: —
> Order: test → migration → model → repository → enum/mapper → controller

- [x] 1.1 Criar branch `VAN-125/1-activity-situation-and-fields` a partir da `VAN-125/spec-contract-listings`
- [x] 1.2 Testes do `ContractDocumentRepository` e listeners de falha: cada escrita de negócio (`markReady`, `markPending`, `markSendRequested`, `markSent`, `markClientSigned`, `markDriverSigned`, `markFinished`, `markCancelled`, `markDeliveryFailed`, `markDocumentMissing`, `markDocumentFound`, `ContractDocumentFailureListener`, `ContractSignatureSendFailureListener`) atualiza `updated_at`, e `markReconciled` **não** altera `updated_at`. Verificar com `./mvnw test -Dtest=ContractDocumentRepositoryTest,ContractDocumentFailureListenerTest,ContractSignatureSendFailureListenerTest`
- [x] 1.3 Testes unitários de `ContractSituation.deriveFrom` (todos os 15 valores, incluindo contrato legado sem documento, `PENDING`/`FAILED`, cada `SignatureStatus` e `SIGNED` com contrato `AWAITING_SIGNATURES` → `FINISHING`) e de `ContractDocumentMapper` + `ContractMapper` (`updatedAt` = `max(contract.updatedAt, document.updatedAt)`, `sendRequested`, `finishedAt`, e `deliveryFailedAt`/`documentMissingAt`/`cancelledAt`/`failedAt`/`failureCode` restritos a `showAdminDetails=true`). Verificar com `./mvnw test -Dtest=ContractSituationTest,ContractDocumentMapperTest,ContractMapperTest`
- [x] 1.4 Testes HTTP de `GET /api/contracts` e `GET /api/contracts/{token}` validando visibilidade de `show_contract` na lista e no detalhe, `situation` e `updatedAt` vindo do documento quando mais recente. Verificar com `./mvnw test -Dtest=ContractControllerTest`
- [x] 1.5 Migration `V92__contract_document_updated_at_and_listing_index.sql`: adicionar `updated_at` em `contract_document`, backfill via `GREATEST` dos timestamps reais (excluindo `signature_last_reconciled_at`), `comment on column`, e índice parcial `contract_client_driver_status_idx` em `contract (client_driver_id, status) where deleted_at is null`. Validar com `make check-migrations`
- [x] 1.6 Atualizar `ContractDocumentModel` (`updatedAt`), `ContractDocumentRepository` (`updatedAt` nas escritas condicionais exceto `markReconciled`), `ContractDocumentFailureListener` e `ContractSignatureSendFailureListener`. Verificar testes do item 1.2 verdes
- [x] 1.7 Criar enum `ContractSituation` com `deriveFrom(ContractStatus, ContractDocumentModel)`, atualizar `ContractDocumentResponseDTO`, `ContractSignatureResponseDTO`, `ContractResponseDTO`, `ContractDocumentMapper`, `ContractMapper`, `ContractService.findAll(..., boolean showAdminDetails)` e `ContractController.list` (passando `SecurityHelper.hasAuthority(authentication, "show_contract")`). Verificar testes 1.3 e 1.4 verdes
- [x] 1.8 `make lint`, `./mvnw verify -B` e `make audit-n-plus-one-suite` sem regressões
- [x] 1.9 QA da regra 55 (`scripts/qa/contract-listings/qa-pr1.sh`, registrado em `openspec/changes/contract-listings/qa.md`): `V92` aplicada sobre PostgreSQL descartável com documentos existentes, backfill sem `signature_last_reconciled_at`, e checagem de `GET /api/contracts` e `GET /api/contracts/{token}` com e sem `show_contract`

## 2. PR 2 — Filtros dinâmicos e ordenação em `GET /api/contracts` (VAN-125)

> Goal: `GET /api/contracts` substitui as queries fixas por consulta dinâmica com `situation` repetível, `needsAction=true`, `q` sem acento/prefixo de token, `driver`, `updatedFrom`, `documentStatus` e `sort=updatedAt`, com `totalElements` exato e zero N+1.
> Depends on: PR 1 | Parallel with: —
> Order: test → policy/query → service → controller

- [x] 2.1 Criar branch `VAN-125/2-admin-contract-filters` a partir da `VAN-125/1-activity-situation-and-fields`
- [x] 2.2 Testes de repositório e paridade: todas as combinações de `ContractSituation` e `needsAction=true` retornam os mesmos contratos na consulta SQL que `ContractSituation.deriveFrom` em Java; `q` encontra parte do nome de cliente/motorista sem acento/maiúscula e prefixo do token; `driver`, `updatedFrom`, `documentStatus` e `sort=updatedAt,asc|desc` funcionam combinados com `AND` (e `OR` entre `situation` e `needsAction=true`); `totalElements` bate em paginação (`size=1`). Verificar com `./mvnw test -Dtest=ContractAdminQueryRepositoryTest`
- [x] 2.3 Testes `SqlStatementCounter` provando que `GET /api/contracts` filtrado com `N` linhas executa o mesmo número de queries que com 1 linha. Verificar com `make audit-n-plus-one`
- [x] 2.4 Testes HTTP em `ContractControllerTest` para `GET /api/contracts` com `situation` repetível, `needsAction=true`, `needsAction=true&situation=...`, `q`, `driver`, `updatedFrom`, `sort=updatedAt,asc` e `sort=updatedAt,desc`. Verificar com `./mvnw test -Dtest=ContractControllerTest`
- [x] 2.5 Implementar helper compartilhado de normalização sem acento (alinhado a `LocationNameNormalizer`), `ContractAdminFilter` e `ContractAdminQueryRepository` (Criteria com `LEFT JOIN` para `ContractDocumentModel`, `fetch` na query de dados e `COUNT` limpo para totais), atualizando `ContractService.findAll` e `ContractController.list` (removendo as `@Query` fixas antigas substituídas). Verificar testes 2.2, 2.3 e 2.4 verdes
- [x] 2.6 `make lint`, `./mvnw verify -B` e `make audit-n-plus-one-suite` verdes
- [x] 2.7 QA da regra 55 (`scripts/qa/contract-listings/qa-pr2.sh`, atualizado em `openspec/changes/contract-listings/qa.md`): validar todos os filtros do admin contra PostgreSQL real (`situation`, `needsAction=true&size=1`, `q` com acento e prefixo de token, `driver`, `updatedFrom`, `sort=updatedAt,asc|desc`) com token OAuth real

## 3. PR 3 — Lista "Meus Contratos" e contadores (`GET /api/contracts/me`, VAN-62/VAN-63)

> Goal: `CLIENT` e `DRIVER` listam seus contratos paginados por grupo (`PENDING`, `ACTIVE`, `CLOSED`), com busca `q`, ordenação dedicada em SQL, DTO enxuto sem N+1 e contadores em `/api/contracts/me/counts`; `ASSISTANT` e `ADMIN` recebem `403`.
> Depends on: PR 2 | Parallel with: —
> Order: test → messages → repository/DTO → service → controller

- [x] 3.1 Criar branch `VAN-125/3-me-contracts-listing` a partir da `VAN-125/2-admin-contract-filters`
- [x] 3.2 Testes unitários e de repositório para `/me` e `/me/counts`: isolamento por parte (`CLIENT` vs `DRIVER`), exclusão de `SUPERSEDED` e soft-deleted, filtro `q` sem acento por cliente/motorista, ordenação de `PENDING` (vez do caller primeiro + `deadlineAt` mais próximo), `ACTIVE` (outra parte A–Z sem acento) e `CLOSED` (última atividade desc), projeção enxuta de `dependentNames` em lote sem carregar `schedule`/`slots` (`SqlStatementCounter`), e contagem `GROUP BY` batendo com as listas. Verificar com `./mvnw test -Dtest=ContractMeQueryRepositoryTest,ContractMeServiceTest` e `make audit-n-plus-one`
- [x] 3.3 Testes HTTP (`ContractControllerTest`) cobrindo `GET /api/contracts/me` e `GET /api/contracts/me/counts`: `200` para `CLIENT` e `DRIVER`, `403` `contract.me.not_party_role` para `ASSISTANT` e `ADMIN`, `401` sem token, `400` quando `group` ausente/inválido, e precedência de `/api/contracts/me` e `/api/contracts/me/counts` antes de `/api/contracts/{token}`. Verificar com `./mvnw test -Dtest=ContractControllerTest`
- [x] 3.4 Adicionar chave `contract.me.not_party_role` em `src/main/resources/messages.properties` e `src/main/resources/messages_pt_BR.properties` (regras 46 e 57)
- [x] 3.5 Criar `ContractMeGroup`, `ContractListItemDTO`, `ContractMeSignatureDTO`, `ContractMeCountsResponseDTO`, query de projeção de nomes de dependentes em `ContractItemRepository` (`findDependentNamesByContractIdIn`), `ContractMeQueryRepository` (queries SQL paginadas por grupo + `GROUP BY` counts), `ContractMeService` e rotas `GET /api/contracts/me` e `GET /api/contracts/me/counts` em `ContractController`. Verificar testes 3.2 e 3.3 verdes
- [x] 3.6 `make lint`, `./mvnw verify -B` e `make audit-n-plus-one-suite` verdes
- [x] 3.7 QA da regra 55 (`scripts/qa/contract-listings/qa-pr3.sh`, finalizado em `openspec/changes/contract-listings/qa.md`): executar fluxos com tokens OAuth reais de `CLIENT`, `DRIVER`, `ASSISTANT` (403) e `ADMIN` (403) contra PostgreSQL real validando grupos, busca sem acento, ordenação, contadores e casos de erro (400/401/403)
