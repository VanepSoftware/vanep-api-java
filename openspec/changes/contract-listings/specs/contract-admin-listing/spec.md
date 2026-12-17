## Purpose

Admins listing contracts in `GET /api/contracts` need composable filters, a single authoritative `situation` classification, full administrative diagnostic timestamps, and an `updatedAt` timestamp that reflects both contract changes and document/signature lifecycle activity.

## ADDED Requirements

### Requirement: Contract response exposes computed situation and last activity timestamp

Every contract returned by `GET /api/contracts` and `GET /api/contracts/{token}` (and status-changing or restore responses) MUST expose:

- `situation`: derived by a single rule shared with the `situation` query filter, directly from the persisted contract status and document/signature state:
  - When contract `status` is `SIGNED`, `ACTIVE`, `SUSPENDED`, `ENDED`, `TERMINATED`, `CANCELLED`, or `SUPERSEDED`, `situation` MUST equal that contract `status`.
  - When contract `status` is `AWAITING_SIGNATURES` and there is no document (admin-created legacy contract), `situation` MUST be `AWAITING_SIGNATURES`.
  - When contract `status` is `AWAITING_SIGNATURES` and document `status` is `PENDING`, `situation` MUST be `GENERATING_DOCUMENT`.
  - When contract `status` is `AWAITING_SIGNATURES` and document `status` is `FAILED`, `situation` MUST be `DOCUMENT_FAILED`.
  - When contract `status` is `AWAITING_SIGNATURES` and document `status` is `READY`, `situation` MUST derive from the signature state:
    - `NOT_SENT` -> `AWAITING_SEND`
    - `SEND_FAILED` -> `SEND_FAILED`
    - `AWAITING_CLIENT` -> `AWAITING_CLIENT`
    - `AWAITING_DRIVER` -> `AWAITING_DRIVER`
    - `FINISHING` or `SIGNED` -> `FINISHING`
    - `CANCELLED` -> `AWAITING_SIGNATURES`
- `updatedAt`: MUST equal `max(contract.updated_at, contract_document.updated_at)` when a document exists, or `contract.updated_at` when no document exists. Any document rendering, send request, signature, failure, delivery failure, missing document, or cancellation transition MUST advance `contract_document.updated_at`; periodic reconciliation sweeps that only record `signature_last_reconciled_at` without state changes MUST NOT advance `contract_document.updated_at`.

#### Scenario: Generating and failed document situations

- **WHEN** a contract is `AWAITING_SIGNATURES` and its document has status `PENDING`
- **THEN** `situation` is `GENERATING_DOCUMENT`
- **WHEN** the document fails rendering and its status becomes `FAILED`
- **THEN** `situation` is `DOCUMENT_FAILED`
- **AND** `updatedAt` advances to the failure timestamp

#### Scenario: Signature progression updates situation and updatedAt without changing contract status

- **WHEN** a contract is `AWAITING_SIGNATURES`, its document becomes `READY`, and is sent for signature and signed by the client
- **THEN** `situation` transitions through `AWAITING_SEND`, `AWAITING_CLIENT`, and `AWAITING_DRIVER`
- **AND** `updatedAt` advances to the latest signature event timestamp even while `contract.status` remains `AWAITING_SIGNATURES`

#### Scenario: Reconciliation without news does not advance updatedAt

- **WHEN** the signature reconciler runs on an awaiting contract without recording a new signature, cancellation, delivery failure, or missing-document event
- **THEN** `updatedAt` remains unchanged

#### Scenario: Closed and signed contracts return their own status as situation

- **WHEN** a contract has status `SIGNED`, `ACTIVE`, `SUSPENDED`, `ENDED`, `TERMINATED`, `CANCELLED`, or `SUPERSEDED`
- **THEN** `situation` equals that exact `status`

#### Scenario: Admin-created contract without document

- **WHEN** a contract is `AWAITING_SIGNATURES` and has no associated document
- **THEN** `situation` is `AWAITING_SIGNATURES` and `document` and `signature` are `null`

### Requirement: Document and signature diagnostic fields follow show_contract visibility

Contract responses MUST expose the remaining stored fields of `contract_document` using the existing `show_contract` visibility boundary across both detail (`GET /api/contracts/{token}`) and list (`GET /api/contracts`) endpoints:

- Always present when `signature` is non-null: `signature.sendRequested` (`true` when sending has been requested or a provider document exists, `false` otherwise) and `signature.finishedAt`.
- Present only when the caller has the `show_contract` authority (otherwise `null`): `signature.deliveryFailedAt`, `signature.documentMissingAt`, `signature.cancelledAt`, `document.failedAt`, and `document.failureCode`.
- `situation` and `needsAction` MUST always be evaluated from the underlying database/model state, never from fields masked out of the DTO.

#### Scenario: Admin with list_contracts and show_contract sees diagnostic fields in list

- **WHEN** a caller with both `list_contracts` and `show_contract` requests `GET /api/contracts`
- **THEN** each item includes `signature.sendRequested`, `signature.finishedAt`, `signature.deliveryFailedAt`, `signature.documentMissingAt`, `signature.cancelledAt`, `document.failedAt`, and `document.failureCode`

#### Scenario: Caller without show_contract has admin-only diagnostic fields masked

- **WHEN** a contract party calls `GET /api/contracts/{token}` or an admin with `list_contracts` (without `show_contract`) calls `GET /api/contracts`
- **THEN** `signature.sendRequested` and `signature.finishedAt` are populated
- **AND** `signature.deliveryFailedAt`, `signature.documentMissingAt`, `signature.cancelledAt`, `document.failedAt`, `document.failureCode`, and `signature.refusalNote` are `null`

### Requirement: Admin contract listing supports composable filters and activity sorting

`GET /api/contracts` (protected by `hasAuthority('list_contracts')`) MUST accept the following optional query parameters, combined with logical `AND`, and apply the exact same predicates to both page results and `totalElements`:

- `situation` (repeatable, e.g. `?situation=AWAITING_CLIENT&situation=SIGNED`): matches contracts whose derived `situation` equals any provided value (`OR` across values).
- `needsAction` (boolean; when `true`, matches contracts whose derived `situation` is `DOCUMENT_FAILED` or `SEND_FAILED`, OR whose derived `situation` is `AWAITING_CLIENT` or `AWAITING_DRIVER` with either `signature_delivery_failed_at` or `signature_document_missing_at` non-null; when `false` or omitted, does not restrict).
- When both `situation` and `needsAction=true` are present, their predicates MUST be combined with logical `OR` inside the status filter group, and then combined with the remaining filters using `AND`.
- `q` (string, blank ignored): case-insensitive and accent-insensitive substring match against the client user's name or driver user's name, OR case-insensitive prefix match against `contract.token`.
- `driver` (string, blank ignored): exact match against the driver's opaque `token`.
- `updatedFrom` (ISO-8601 `Instant`): matches contracts with last activity timestamp `>= updatedFrom`.
- `documentStatus` (`PENDING` | `READY` | `FAILED`): retained for backwards compatibility, filtering by the document's `status`.
- `sort`: supports `updatedAt,asc` and `updatedAt,desc` sorting by the same last activity timestamp (`max(contract.updated_at, contract_document.updated_at)`), with a deterministic tie-breaker.

#### Scenario: Filter by repeatable situation values

- **WHEN** an admin queries `GET /api/contracts?situation=AWAITING_CLIENT&situation=SIGNED`
- **THEN** only contracts whose computed `situation` is `AWAITING_CLIENT` or `SIGNED` are returned, and `totalElements` equals that matching count

#### Scenario: Filter by needsAction alone and count query

- **WHEN** an admin queries `GET /api/contracts?needsAction=true&size=1&sort=updatedAt,asc`
- **THEN** the results contain contracts with `DOCUMENT_FAILED`, `SEND_FAILED`, or `AWAITING_CLIENT`/`AWAITING_DRIVER` having `deliveryFailedAt` or `documentMissingAt` set, ordered oldest activity first
- **AND** `totalElements` returns the exact total of actionable contracts even when `size=1`

#### Scenario: Combine needsAction with situation using OR within status group

- **WHEN** an admin queries `GET /api/contracts?needsAction=true&situation=ACTIVE`
- **THEN** contracts matching `needsAction=true` OR having `situation=ACTIVE` are returned

#### Scenario: Search q ignores case and accents and matches token prefix

- **WHEN** an admin searches `GET /api/contracts?q=joao`
- **THEN** contracts whose client or driver is named `"João Silva"` are matched
- **WHEN** an admin searches `GET /api/contracts?q=<first-8-chars-of-token>`
- **THEN** the contract whose `token` starts with that prefix is matched

#### Scenario: Combine driver, updatedFrom, and status filters with AND

- **WHEN** an admin queries `GET /api/contracts?driver=<driverToken>&updatedFrom=<instant>&situation=AWAITING_DRIVER`
- **THEN** only contracts belonging to `<driverToken>`, with last activity `>= <instant>`, and with `situation=AWAITING_DRIVER` are returned
- **AND** the query executes without N+1 selects when loading items, tokens, and documents for the page
