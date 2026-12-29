# Tasks: Renovação em lote de contratos (`contract-renewal` · `VAN-65`)

> Entrega dividida em **3 PRs empilhadas** sobre `origin/staging`:
> `origin/staging ─ PR 1 (spec) ─ PR 2 (migration V100) ─ PR 3 (lógica + BCB + QA)`

## Phase 0 — Spec (`feat/VAN-65-spec-contract-renewal`)

- [x] 0.1 Confirmar próxima versão livre do Flyway (`V100`, com `origin/staging` em `V99`)
- [x] 0.2 Criar branch `feat/VAN-65-spec-contract-renewal` a partir de `origin/staging` com `openspec/changes/contract-renewal/`
- [ ] 0.3 Aprovação e merge da PR 1 antes de iniciar a Phase 1

## Phase 1 — Migration `V100` e modelo de renovação (`feat/VAN-65-renewal-migration`)

> Goal: Schema da `proposal` aceitando renovação (`service_request_id` opcional, `renewal_adjustment_type`, `renewal_adjustment_rate`, constraints e índice único de aceite) + enum `RenewalAdjustmentType` + ajustes em `ProposalModel`/`ProposalRepository`.
> Depends on: PR 1 merged | Parallel with: App PR 1, App PR 2
> Order: test → migration → enum → model → repository

- [ ] 1.1 Criar branch `feat/VAN-65-renewal-migration` a partir de `feat/VAN-65-spec-contract-renewal`
- [ ] 1.2 Escrever testes de repositório (`ProposalRenewalRepositoryTest`) cobrindo persistência de `ProposalModel` com `serviceRequest = null` e `sourceContractId != null`, busca por `resultingContractId in (...)` e bloqueio de duplicidade de `ACCEPTED` por `sourceContractId`
- [ ] 1.3 Criar `V100__proposal_renewal.sql` e validar com `make check-migrations`
- [ ] 1.4 Criar enum `RenewalAdjustmentType` (`IPCA`, `KEEP`, `CUSTOM`) e atualizar `ProposalModel` e `ProposalRepository`
- [ ] 1.5 Rodar `make lint` e `./mvnw verify -B`; aguardar aprovação/revisão (PR 2)

## Phase 2 — Lógica, cliente BCB IPCA, rotas, ciclo da proposta e QA (`feat/VAN-65-renewal-logic`)

> Goal: `BcbIpcaClient` (série 13522 com cache 24h e fixture offline), `GET/POST /api/drivers/me/contract-renewals`, suporte completo em `ProposalService`/`NegotiationEmailService` e `ContractResponseDTO.renewal`, com cobertura anti-N+1 e QA da regra 55.
> Depends on: PR 2 merged | Parallel with: App PR 2
> Order: test → client/config → policy/service → dto/mapper → controller → QA

- [ ] 2.1 Criar branch `feat/VAN-65-renewal-logic` a partir de `feat/VAN-65-renewal-migration`
- [ ] 2.2 Escrever testes unitários/MockWebServer para `BcbIpcaClient` usando `src/test/resources/fixtures/bcb-ipca-13522.json` (sucesso + cache + HTTP 503/timeout/JSON inválido → `null`), garantindo `vanep.bcb.base-url=http://localhost:1/bcb` em `application-test.properties` (Regra 50)
- [ ] 2.3 Escrever testes unitários para `ContractRenewalPolicy` / `ContractRenewalService` (elegibilidade, janela, ordenação A–Z sem acento, cálculo `HALF_UP` para `IPCA`/`KEEP`/`CUSTOM`, rollback atômico) e para `ProposalService` (expirar, retirar, recusar, aceitar renovação, bloquear `requestAdjustment`)
- [ ] 2.4 Escrever testes de slice (`MockMvc`) para `DriverContractRenewalController` (`403`, `200`, `201`, `404`, `409`, `422`) e `ContractController` (`renewal` em `ContractResponseDTO`), além de probe `SqlStatementCounter` anti-N+1
- [ ] 2.5 Implementar `BcbIpcaConfig`, `BcbIpcaClient`, DTOs, `ContractRenewalPolicy`, `ContractRenewalService`, `DriverContractRenewalController`, adaptações em `ProposalService`/`NegotiationEmailService`/`ContractService`/`ContractMapper`, propriedades (`.env.example`, `application.properties`) e mensagens (`messages*.properties`)
- [ ] 2.6 Rodar `make lint`, `./mvnw verify -B` e `make audit-n-plus-one-suite`
- [ ] 2.7 Criar script de QA da regra 55 em `scripts/qa/contract-renewal/` e registrar resultado em `openspec/changes/contract-renewal/qa.md` contra Postgres descartável
- [ ] 2.8 Abrir PR 3 (com revisão e aprovação antes do merge)
