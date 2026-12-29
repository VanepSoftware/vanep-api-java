# Proposal: Renovação em lote de contratos pelo motorista (`VAN-65`)

## Why

Hoje o motorista não tem como renovar os contratos do ano letivo em lote: cada família precisaria abrir uma nova solicitação e negociar tudo do zero. A **VAN-65** entrega o fluxo completo de renovação em lote do motorista de ponta a ponta:

1. listagem dos contratos elegíveis para renovação com o IPCA oficial acumulado em 12 meses (API pública gratuita do Banco Central);
2. envio em lote das propostas de renovação já preenchidas com reajuste (`IPCA`, `Manter` ou `Outro`) e prazo de 7 dias para cada família responder;
3. ciclo de vida completo da proposta de renovação (expiração automática, retirada, recusa e aceite gerando o contrato renovado) e metadados de *"O que muda"* em `GET /api/contracts/{token}` para a tela de assinatura do motorista.

## What Changes

- **Migration `V100__proposal_renewal.sql`:**
  - torna `proposal.service_request_id` opcional, com `CHECK ((service_request_id is null) <> (source_contract_id is null))`;
  - adiciona `renewal_adjustment_type` (`IPCA`, `KEEP`, `CUSTOM`) e `renewal_adjustment_rate` (`numeric(5,2)`), com `CHECK` garantindo preenchimento válido (`0 <= rate <= 30`) apenas quando `source_contract_id is not null`;
  - cria índice único parcial `proposal_source_contract_accepted_key` em `proposal (source_contract_id) where status = 'ACCEPTED' and source_contract_id is not null` para impedir dois aceites sobre o mesmo contrato de origem.
- **Cliente BCB SGS (`BcbIpcaClient` + `BcbIpcaConfig`):**
  - consulta gratuita da série `13522` (IPCA acumulado em 12 meses) em `https://api.bcb.gov.br/dados/serie/bcdata.sgs.13522/dados/ultimos/1?formato=json`, com cache `FailSafeCache` de 24h (`1440` min) e fallback seguro para `null` em qualquer falha externa.
- **`GET /api/drivers/me/contract-renewals`:**
  - devolve `{ year, ipcaRate, candidates }` com os contratos elegíveis do motorista autenticado (`DRIVER`; outros papéis recebem `403 contract_renewal.not_driver`), ordenados A–Z pelo nome do responsável sem acento, sem N+1 (`SqlStatementCounter`).
- **`POST /api/drivers/me/contract-renewals`:**
  - recebe `{ adjustmentType, customRate, contractTokens }`, valida elegibilidade com lock e cria na mesma transação uma `proposal` `SENT` por contrato (`valid_until = now + 7 dias`, período deslocado em `+1 ano`, `enrollment_fee = 0`, novo valor mensal em reais inteiros com `RoundingMode.HALF_UP`, `total_amount = novoMensal * installments`).
- **Ciclo da proposta de renovação em `ProposalService`:**
  - expiração automática (`ExpirySweepService`), `withdraw`, `decline` e `accept` funcionam quando `service_request_id` é nulo, lendo os dados de origem de `source_contract_id` e gerando o contrato com o template `CONTRACT` publicado atual;
  - `requestAdjustment` em proposta de renovação responde `422 proposal.renewal.adjustments_not_supported`.
- **`ContractResponseDTO.renewal`:**
  - expõe `@Nullable ContractRenewalResponseDTO renewal` (`previousInstallmentAmount`, `adjustmentType`, `adjustmentRate`, `acceptedAt`) em `GET /api/contracts` e `GET /api/contracts/{token}` para alimentar *"O que muda"* e a etapa *"Renovação aceita"*, carregado em lote sem N+1.

**Fora de escopo:**

- Linha de comissão/repasse líquido (*"Você recebe"*): a API não possui taxa da plataforma.
- Template jurídico separado `ContractTemplateType.RENEWAL`: a geração continua usando o template `CONTRACT` publicado atual até haver revisão jurídica específica.

## Capabilities

### New Capabilities

- `bcb-ipca-lookup`: consulta gratuita em cache ao IPCA acumulado 12m (série 13522 do BCB), com fallback seguro e stub offline nos testes.
- `driver-contract-renewals`: listagem de contratos elegíveis e envio atômico em lote de propostas de renovação pelo motorista.
- `renewal-proposal-lifecycle`: invariantes de `proposal` para renovação (`V100`), adaptação de `ProposalService` sem `service_request_id` e exposição de `ContractResponseDTO.renewal`.

### Modified Capabilities

<!-- Nenhuma alteração em specs arquivados; mudanças em ProposalService e ContractResponseDTO ficam cobertas por renewal-proposal-lifecycle. -->

## Impact

- **Banco / Flyway:** `V100__proposal_renewal.sql` (após `V99__proposal_adjustment_suggestion.sql` em `origin/staging`).
- **Pacotes Java:** `proposal`, `contract`, `contractrenewal` (config/client/service/controller/dto/enums).
- **Configuração e i18n:** `application.properties`, `application-test.properties`, `.env.example`, `messages.properties`, `messages_pt_BR.properties`.
- **Issue:** **VAN-65**.
