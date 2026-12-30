## Purpose

Before signing, the client sees in plain language what they are contracting, with the clauses that limit their rights highlighted (CDC art. 54 §4º), built from the same snapshot as the PDF so the summary and the document never disagree.

## ADDED Requirements

### Requirement: The summary of a generated contract

`GET /api/contracts/{token}/summary` MUST return, from the contract document's terms snapshot and whatever the document status: the driver's name, the vehicle (plate, model; null for the client until both signatures, see `proposals-contracts-redesign`), the dependents with their schools and weekdays, the period, the total, the number of installments, the installment amounts, the due day, the enrollment fee when present, and a list of highlighted clauses. Each highlighted clause MUST have a fixed key and a pt-BR title and text tied to the template version, and the list MUST always include, in this order: the installments (due also in school holidays, with no discount for absences), the late payment fine, the cancellation, the adjustment, and the right of withdrawal; the enrollment fee clause MUST be included when the fee is present.

#### Scenario: The client reads the summary before signing

- **WHEN** the client of a generated contract calls `GET /api/contracts/{token}/summary`
- **THEN** the response is HTTP 200 with the contract's total, installments, installment amounts and due day equal to the contract's
- **AND** the highlighted clauses are `INSTALLMENTS`, `LATE_PAYMENT`, `CANCELLATION`, `ADJUSTMENT`, `WITHDRAWAL`, each with a non-blank title and text

#### Scenario: The summary is available before the PDF

- **WHEN** the client calls `GET /api/contracts/{token}/summary` while the contract's document is `PENDING` or `FAILED`
- **THEN** the response is HTTP 200 with the same content it has once the document is `READY`

#### Scenario: The cancellation text follows the proposal's menu

- **WHEN** the contract came from a proposal with `cancellationPolicy = NOTICE_30_DAYS`
- **THEN** the `CANCELLATION` clause says there is a 30-day notice and no fee

### Requirement: Only the parties and authorized admins read the summary

The summary MUST follow the same authorization as the document: the contract's client and driver and callers with `show_contract`; HTTP 403 for anyone else, 401 without authentication, 404 for an unknown token and 404 (`contract.document.not_found`) for a contract without document.

#### Scenario: The driver reads the summary

- **WHEN** the driver of a generated contract calls `GET /api/contracts/{token}/summary`
- **THEN** the response is HTTP 200

#### Scenario: Summary of an admin contract

- **WHEN** a party calls the summary of a contract created by an admin
- **THEN** the response is HTTP 404 with the message resolved from `contract.document.not_found`
