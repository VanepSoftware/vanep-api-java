## Purpose

Renewal proposals live in `proposal` without a `service_request_id` and must work through expiry, withdrawal, decline, acceptance (contract generation), and contract detail exposure (`ContractResponseDTO.renewal`) so screen 11.4 can show "O que muda" and "Renovação aceita".

## ADDED Requirements

### Requirement: Database schema enforces single-origin proposals and renewal adjustment metadata

Migration `V100__proposal_renewal.sql` MUST allow `proposal.service_request_id` to be null while enforcing `CHECK ((service_request_id is null) <> (source_contract_id is null))`, MUST add `renewal_adjustment_type` and `renewal_adjustment_rate` with `CHECK` ensuring both are populated (`0 <= rate <= 30`) iff `source_contract_id is not null`, and MUST add a unique partial index `proposal_source_contract_accepted_key` on `(source_contract_id) where status = 'ACCEPTED' and source_contract_id is not null`.

#### Scenario: Proposal without either origin or with both origins is rejected by the database

- **WHEN** an insert into `proposal` sets both `service_request_id` and `source_contract_id` to null or both to non-null
- **THEN** the database rejects the statement with a constraint violation

### Requirement: Proposal lifecycle operations handle renewal proposals without a service request

`ExpirySweepService` / `ProposalService.expireOne`, `ProposalService.withdraw`, `ProposalService.decline`, and `ProposalService.accept` MUST succeed when `proposal.serviceRequest` is null:

- `expireOne`, `withdraw`, and `decline` MUST transition the proposal without attempting to update a `ServiceRequestModel`.
- `requestAdjustment` on a renewal proposal (`sourceContractId != null`) MUST return HTTP `422` with `proposal.renewal.adjustments_not_supported`.
- `accept` on a renewal proposal MUST validate consent, current status, expiry, client address, driver credentials, and slot non-collision, and MUST generate the new `ContractModel` via `ContractGenerationService` using the proposal's items.

#### Scenario: Expired renewal proposal transitions to EXPIRED without touching service_request

- **WHEN** a renewal `SENT` proposal passes `validUntil` and the expiry sweep runs
- **THEN** its status becomes `EXPIRED` without failing on null `serviceRequest`

#### Scenario: Accepting a renewal proposal generates the renewed contract

- **WHEN** the client accepts a valid renewal `SENT` proposal with `childDataConsent = true`
- **THEN** the proposal transitions to `ACCEPTED` and `resultingContractId` points to the newly generated `AWAITING_SIGNATURES` contract

### Requirement: ContractResponseDTO exposes renewal comparison metadata for accepted renewal contracts

When a contract was generated from an accepted renewal proposal (`sourceContractId != null`), `ContractResponseDTO` MUST include `renewal: { previousInstallmentAmount, adjustmentType, adjustmentRate, acceptedAt }`, fetched in batch (`ProposalRepository.findByResultingContractIdIn`) with zero N+1 queries. For non-renewal contracts, `renewal` MUST be `null`.

#### Scenario: Renewed contract detail includes previous monthly amount and adjustment rate

- **WHEN** `GET /api/contracts/{token}` is called for a contract generated from a `4.50%` `IPCA` renewal of a `R$ 350.00/mês` contract
- **THEN** `renewal` is returned with `previousInstallmentAmount = 350.00`, `adjustmentType = IPCA`, `adjustmentRate = 4.50`, and `acceptedAt` non-null
