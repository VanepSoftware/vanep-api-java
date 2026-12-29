# Design: Renovação em lote de contratos (`contract-renewal`)

## Context

O modelo `ProposalModel` já nasceu com a coluna `source_contract_id` (reservada para aditivos e renovações) e o índice `proposal_client_driver_sent_key` (`unique (client_driver_id) where status = 'SENT'`), mas `service_request_id` era `NOT NULL` e todo o fluxo em `ProposalService` assumia uma `ServiceRequestModel` associada. Além disso, `ContractGenerationService` já cria o novo `ContractModel` e gera o `ContractDocumentModel` a partir de `ContractGenerationRequestDTO`, usando `ContractTemplateType.CONTRACT`.

Esta change conecta esses pontos sem criar uma tabela paralela de renovação nem duplicar expiração, retirada, recusa ou geração de contrato.

## Goals / Non-Goals

**Goals:**

- Reaproveitar `proposal` para propostas de renovação, mantendo invariante estrita entre `service_request_id` e `source_contract_id`.
- Calcular preços e elegibilidade exclusivamente no back (fonte única da verdade).
- Buscar o IPCA acumulado 12m real na API gratuita do Banco Central com cache de 24h e isolamento total de testes (regra 50).
- Entregar em até 3 PRs empilhadas sobre `staging`, respeitando o teto de ~600 linhas produtivas e ≤ 10 arquivos novos por PR.

**Non-Goals:**

- Calcular ou exibir taxa/repasse líquido da plataforma.
- Criar template jurídico separado `ContractTemplateType.RENEWAL`.
- Criar novas rotas de aceite exclusivas do responsável (ele aceita/recusa pela rota de proposta já existente quando a task da família chegar).

## Decisions

### D1 — Persistência em `proposal` (`V100__proposal_renewal.sql`)

- `proposal.service_request_id` passa a aceitar `NULL`.
- `constraint proposal_origin_check check ((service_request_id is null) <> (source_contract_id is null))`: garante que toda linha tem exatamente uma origem (solicitação ou contrato anterior).
- Novas colunas em `proposal`:
  - `renewal_adjustment_type varchar(16)` (`RenewalAdjustmentType`: `IPCA`, `KEEP`, `CUSTOM`);
  - `renewal_adjustment_rate numeric(5,2)`.
- `constraint proposal_renewal_adjustment_check`: quando `source_contract_id is null`, ambos os campos devem ser `null`; quando `source_contract_id is not null`, ambos devem ser `not null` e `renewal_adjustment_rate between 0 and 30`.
- `create unique index proposal_source_contract_accepted_key on proposal (source_contract_id) where status = 'ACCEPTED' and source_contract_id is not null`.
- `ProposalModel` mapeia `serviceRequest` com `@ManyToOne(fetch = FetchType.LAZY, optional = true)` e `@JoinColumn(name = "service_request_id", updatable = false)`, além de `@Enumerated(EnumType.STRING) RenewalAdjustmentType renewalAdjustmentType` e `BigDecimal renewalAdjustmentRate`.

### D2 — Elegibilidade e ordenação de candidatos

Um contrato `c` é elegível para renovação pelo motorista autenticado `driver` quando **todas** as condições valem:

1. `c` pertence a um `client_driver` cujo `driver.id == driver.id` e `deleted_at is null`;
2. `c.status in (SIGNED, ACTIVE, SUSPENDED, ENDED)`;
3. `c.endsOn` está entre `today.minusDays(windowPastDays)` e `today.plusDays(windowAheadDays)` (padrão: `60` e `90`, configuráveis via `vanep.contract-renewal.window-past-days` e `vanep.contract-renewal.window-ahead-days`);
4. `c.clientDriver.status != BLOCKED`;
5. não existe contrato não apagado do mesmo `client_driver` com `status in (AWAITING_SIGNATURES, SIGNED, ACTIVE, SUSPENDED)` e `starts_on > c.ends_on`;
6. não existe `proposal` com `status = 'SENT'` para o mesmo `client_driver`;
7. não existe `proposal` com `status = 'ACCEPTED'` e `source_contract_id = c.id`;
8. `c.vehicleId` não é nulo e aponta para um `VehicleModel` ativo (não soft-deleted) do mesmo motorista.

**Ordenação e ano:**

- Lista ordenada A–Z sem acento por `client.user.name` (collation/normalização consistente no Java com `Normalizer.Form.NFD` ou SQL + tie-breaker `c.id asc`).
- `year`: ano de `nextStartsOn` do primeiro candidato; se a lista estiver vazia, `today.plusDays(windowAheadDays).getYear()`.

### D3 — Cálculo de termos e reajuste

- `nextStartsOn`: `c.startsOn.plusYears(1)` se for posterior a `today`, caso contrário `today.plusDays(1)`.
- `nextEndsOn`: `c.endsOn.plusYears(1)`. O contrato só pode ser renovado se `nextEndsOn.isAfter(nextStartsOn)` e a duração respeitar `ContractTermsPolicy` (máx. 12 meses); caso contrário retorna `422 contract_renewal.period_invalid`.
- `currentMonthlyAmount`: `c.totalAmount.divide(BigDecimal.valueOf(c.installments), 0, RoundingMode.HALF_UP)`.
- Regra da taxa `rate` no `POST /api/drivers/me/contract-renewals`:
  - `KEEP`: `customRate` deve ser nulo (`422 contract_renewal.custom_rate.not_allowed` se enviado); `rate = 0.00`.
  - `IPCA`: `customRate` deve ser nulo; consulta `BcbIpcaClient.findLatestAnnualRate()`. Se nulo, responde `422 contract_renewal.ipca_unavailable`.
  - `CUSTOM`: `customRate` obrigatório, escala ≤ 1 e `0.1 <= customRate <= 30.0` (`422 contract_renewal.custom_rate.invalid` caso contrário).
- `newMonthlyAmount`: `currentMonthlyAmount.multiply(BigDecimal.ONE.add(rate.movePointLeft(2))).setScale(0, RoundingMode.HALF_UP)`.
- `newTotalAmount`: `newMonthlyAmount.multiply(BigDecimal.valueOf(c.installments)).setScale(2, RoundingMode.UNNECESSARY)`.
- Demais campos da `proposal` gerada:
  - `installments = c.installments`, `dueDay = c.dueDay`, `enrollmentFee = 0.00`, `validUntil = now.plus(Duration.ofDays(7))`, `version = 1`;
  - `vehicleId = c.vehicleId`, `snapshot` com os dados atuais do `VehicleModel`;
  - `adjustmentPolicy` e `cancellationPolicy` lidas da proposta de origem (`ProposalRepository.findByResultingContractIdIn`) ou do `ContractDocumentModel.termsSnapshot`, com fallback `IPCA_AT_RENEWAL` / `NOTICE_30_DAYS`;
  - cada `ContractItemModel` gera um `ProposalItemModel` com novo `ScheduleModel` clonando os `ScheduleSlotModel` do item original.
- Lote atômico: se qualquer token em `contractTokens` não existir/pertencer a outro motorista (`404 contract.not_found`) ou deixar de ser elegível sob lock (`409 contract_renewal.not_eligible`), toda a transação sofre rollback.

### D4 — Cliente BCB IPCA (`BcbIpcaClient`) e regra 50

- Segue o padrão exato de `ViaCepConfig` + `ViaCepClient`:
  - URL: `{vanep.bcb.base-url}/dados/serie/bcdata.sgs.13522/dados/ultimos/1?formato=json`
  - Resposta BCB: array JSON `[{"data":"01/11/2026","valor":"4.50"}]`. `valor` é parseado para `BigDecimal` com escala 2.
  - Cache Redis/Simple `bcb-ipca` via `FailSafeCache` com TTL de `1440` min (`24h`), chave fixa `"latest"`.
  - Em erro HTTP, timeout, corpo vazio ou número inválido, loga aviso e devolve `null` (não grava no cache, não derruba o `GET /api/drivers/me/contract-renewals`).
- `application-test.properties` fixa `vanep.bcb.base-url=http://localhost:1/bcb` (Regra 50), com fixture gravada em `src/test/resources/fixtures/bcb-ipca-13522.json`.

### D5 — `ProposalService` sem `ServiceRequest` e `ContractResponseDTO.renewal`

- `ProposalService`:
  - `expireOne` / `closeAndReopenRequest`, `withdraw`, `decline`, `findForDriver`, `findForClient`: quando `proposal.getServiceRequest() == null`, não reabre/converte `service_request` e monta os dados a partir de `sourceContractId`.
  - `requestAdjustment`: quando `proposal.getSourceContractId() != null`, lança `ApiProblemException.unprocessable("proposal.renewal.adjustments_not_supported")`.
  - `accept`: quando `proposal.getSourceContractId() != null`, valida `childDataConsent`, `ensureCurrent`, `ensureNotExpired`, `ensureClientAddress`, credenciais do motorista/veículo e gera o contrato via `ContractGenerationService.generate(...)` usando os itens da própria proposta, sem ler `ServiceRequestRepository`.
- `NegotiationEmailService`: trata `proposal.serviceRequestToken() == null` de forma segura (sem NPE).
- `ContractResponseDTO`: recebe `@Nullable ContractRenewalResponseDTO renewal`, preenchido por `ContractService` e `ContractMapper` via consulta em lote `ProposalRepository.findByResultingContractIdIn(...)` quando `sourceContractId != null`, expondo:
  - `previousInstallmentAmount` (`sourceContract.totalAmount / sourceContract.installments`, `HALF_UP` em escala 2);
  - `adjustmentType` (`IPCA | KEEP | CUSTOM`);
  - `adjustmentRate` (`BigDecimal`);
  - `acceptedAt` (`Instant`).

### D6 — Entrega em 3 PRs empilhadas sobre `staging`

```
origin/staging ──► PR 1: Spec (openspec/changes/contract-renewal/)
                      │
                      ▼
                   PR 2: Migration V100 + Enum + ProposalModel/Repository + testes
                      │
                      ▼
                   PR 3: BcbIpcaClient + Service + Controller + ProposalService/ContractResponseDTO + QA
```

| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| **PR 1** (`feat/VAN-65-spec-contract-renewal`) | `openspec/changes/contract-renewal/` (7 arquivos) | — | App PR 1 |
| **PR 2** (`feat/VAN-65-renewal-migration`) | `V100__proposal_renewal.sql`, `RenewalAdjustmentType`, atualização de `ProposalModel`, `ProposalRepository` e testes de schema/repositório (~2 novos arquivos, ~150 linhas) | PR 1 merged | App PR 1, App PR 2 |
| **PR 3** (`feat/VAN-65-renewal-logic`) | `BcbIpcaConfig`, `BcbIpcaClient`, DTOs (request/response/renewal), `ContractRenewalPolicy`, `ContractRenewalService`, `DriverContractRenewalController`, ajustes em `ProposalService`/`NegotiationEmailService`/`ContractService`/`ContractMapper`, testes unitários + MockMvc + `SqlStatementCounter` e QA (`scripts/qa/contract-renewal/` + `qa.md`) (≤ 10 arquivos novos, ≤ 600 linhas produtivas) | PR 2 merged | App PR 2 |

> Se a medição da PR 3 antes da codificação indicar mais de 10 arquivos novos ou > 600 linhas produtivas, o `BcbIpcaClient` pode ser extraído como uma entrega independente antes da lógica de renovação.
