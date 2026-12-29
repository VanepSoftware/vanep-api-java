## Purpose

Authenticated drivers need endpoints to inspect their eligible contracts for annual renewal (`GET /api/drivers/me/contract-renewals`) and send batch renewal proposals with a 7-day response window (`POST /api/drivers/me/contract-renewals`), with all eligibility and pricing computed server-side.

## ADDED Requirements

### Requirement: Only drivers can list and send batch contract renewals

`GET /api/drivers/me/contract-renewals` and `POST /api/drivers/me/contract-renewals` MUST require authentication (`isAuthenticated()`). Callers whose account is not a `DRIVER` MUST receive HTTP `403` with error code `contract_renewal.not_driver`.

#### Scenario: Non-driver caller is rejected with 403

- **WHEN** an authenticated `CLIENT`, `ASSISTANT`, or `ADMIN` calls `GET /api/drivers/me/contract-renewals` or `POST /api/drivers/me/contract-renewals`
- **THEN** the response is HTTP `403` with ProblemDetail `code` equal to `contract_renewal.not_driver`

### Requirement: Eligible contracts are listed in A-Z counterparty order without N+1 queries

`GET /api/drivers/me/contract-renewals` MUST return `{ year, ipcaRate, candidates }` containing only non-deleted contracts of the authenticated driver where:

- `status` is `SIGNED`, `ACTIVE`, `SUSPENDED`, or `ENDED`;
- `endsOn` is between `today - windowPastDays` (`60`) and `today + windowAheadDays` (`90`);
- the `client_driver` link is not `BLOCKED`;
- no non-deleted contract of the same link in `{AWAITING_SIGNATURES, SIGNED, ACTIVE, SUSPENDED}` has `startsOn > contract.endsOn`;
- no `proposal` with status `SENT` exists on the link, and no `proposal` with status `ACCEPTED` exists with `source_contract_id = contract.id`;
- `vehicleId` points to an active (non-deleted) vehicle owned by the driver.

Candidates MUST be ordered alphabetically (`A` to `Z`, case- and accent-insensitive) by `clientName`, and the query MUST execute in a constant number of SQL statements regardless of candidate count (`SqlStatementCounter`).

#### Scenario: Ineligible contracts are excluded from the candidate list

- **WHEN** a driver has one eligible `ACTIVE` contract ending in 30 days, one `CANCELLED` contract, one contract with an open `SENT` proposal on the link, and one `BLOCKED` link
- **THEN** `GET /api/drivers/me/contract-renewals` returns only the eligible `ACTIVE` contract in `candidates`

#### Scenario: Listing executes with constant SQL statement count

- **WHEN** `GET /api/drivers/me/contract-renewals` is called for 1 candidate vs. N candidates with distinct clients, vehicles, and dependents
- **THEN** the number of SQL statements executed is identical

### Requirement: Batch renewal validates adjustment parameters, computes HALF_UP monthly integers, and creates proposals atomically

`POST /api/drivers/me/contract-renewals` MUST accept `{ adjustmentType, customRate, contractTokens }` (`contractTokens` non-empty, distinct tokens):

- `KEEP`: `customRate` MUST be null (`422 contract_renewal.custom_rate.not_allowed`); applied rate is `0.00`.
- `IPCA`: `customRate` MUST be null; uses `BcbIpcaClient.findLatestAnnualRate()`, returning `422 contract_renewal.ipca_unavailable` if unavailable.
- `CUSTOM`: `customRate` MUST be present with scale ≤ 1 and between `0.1` and `30.0` inclusive (`422 contract_renewal.custom_rate.invalid`).

For each contract, `currentMonthly = round_half_up(totalAmount / installments, 0)`, `newMonthly = round_half_up(currentMonthly * (1 + rate / 100), 0)`, and `newTotal = newMonthly * installments`. Each created proposal MUST have `status = SENT`, `validUntil = now + 7 days`, `enrollmentFee = 0.00`, `sourceContractId = contract.id`, `serviceRequest = null`, `renewalAdjustmentType`, `renewalAdjustmentRate`, and cloned dependent schedules.

If any requested `contractToken` does not belong to the driver (`404 contract.not_found`) or is no longer eligible (`409 contract_renewal.not_eligible`), the entire batch MUST roll back.

#### Scenario: IPCA batch renewal creates proposals with 7-day validity

- **WHEN** the driver sends `POST /api/drivers/me/contract-renewals` with `adjustmentType = IPCA` (rate `4.50`) for a contract of `R$ 620/mês` (`totalAmount = 7440.00`, `installments = 12`)
- **THEN** the response is HTTP `201`
- **AND** a `SENT` proposal is created with `sourceContractId` set, `serviceRequestId = null`, `installmentAmount = 648.00`, `totalAmount = 7776.00`, `validUntil = now + 7 days`, and `renewalAdjustmentRate = 4.50`

#### Scenario: One ineligible contract rolls back the entire batch

- **WHEN** `contractTokens` contains one eligible contract and one contract that already has a `SENT` proposal
- **THEN** the response is HTTP `409` with `contract_renewal.not_eligible`
- **AND** zero proposals are persisted
