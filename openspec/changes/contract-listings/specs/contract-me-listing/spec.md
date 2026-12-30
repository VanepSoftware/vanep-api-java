## Purpose

Authenticated clients and drivers need a paginated, grouped view of their own contracts (`GET /api/contracts/me`) and group counts (`GET /api/contracts/me/counts`) so the mobile app can display Pending, Active, and Closed tabs without querying one `client_driver` link at a time.

## ADDED Requirements

### Requirement: Only clients and drivers can list their own contracts

`GET /api/contracts/me` and `GET /api/contracts/me/counts` MUST require authentication (`isAuthenticated()`). When the caller's account type is `CLIENT`, only contracts on `client_driver` links owned by that client MUST be considered. When the caller's account type is `DRIVER`, only contracts on `client_driver` links owned by that driver MUST be considered. Callers whose account type is `ASSISTANT` or `ADMIN` MUST receive HTTP `403` with error code `contract.me.not_party_role`.

#### Scenario: Client and driver only see their own contracts

- **WHEN** an authenticated `CLIENT` calls `GET /api/contracts/me?group=ACTIVE`
- **THEN** only contracts belonging to `client_driver` links of that client are returned
- **WHEN** an authenticated `DRIVER` calls `GET /api/contracts/me?group=ACTIVE`
- **THEN** only contracts belonging to `client_driver` links of that driver are returned

#### Scenario: Assistant and admin are rejected with 403

- **WHEN** an authenticated `ASSISTANT` or `ADMIN` calls `GET /api/contracts/me?group=PENDING` or `GET /api/contracts/me/counts`
- **THEN** the response is HTTP `403` with ProblemDetail `code` equal to `contract.me.not_party_role`

### Requirement: Contracts are partitioned into PENDING, ACTIVE, and CLOSED groups excluding SUPERSEDED and soft-deleted rows

`GET /api/contracts/me` MUST require the `group` query parameter (`PENDING`, `ACTIVE`, or `CLOSED`) and reject missing or unknown values with HTTP `400`.

- `PENDING` MUST include only contracts with status `AWAITING_SIGNATURES`.
- `ACTIVE` MUST include only contracts with status `SIGNED`, `ACTIVE`, or `SUSPENDED`.
- `CLOSED` MUST include only contracts with status `ENDED`, `TERMINATED`, or `CANCELLED`.
- `SUPERSEDED` contracts and soft-deleted contracts (`deleted_at IS NOT NULL`) MUST never appear in any group or count.

#### Scenario: Missing or invalid group returns 400

- **WHEN** an authenticated `CLIENT` calls `GET /api/contracts/me` without `group` or with `group=INVALID`
- **THEN** the response is HTTP `400`

#### Scenario: SUPERSEDED and soft-deleted contracts are excluded from lists and counts

- **WHEN** a client has one `AWAITING_SIGNATURES`, one `ACTIVE`, one `CANCELLED`, one `SUPERSEDED`, and one soft-deleted contract
- **THEN** `GET /api/contracts/me/counts` returns `{ "pending": 1, "active": 1, "closed": 1 }`
- **AND** none of the three `group` lists contain the `SUPERSEDED` or soft-deleted contract

### Requirement: My contracts supports accent-insensitive party search and group-specific SQL ordering

`GET /api/contracts/me` MUST accept an optional `q` query parameter (blank ignored) that performs a case-insensitive and accent-insensitive substring search against both the client user's name and the driver user's name (executed in SQL without loading extra columns from `contract_item`). The student name was added by `proposals-contracts-redesign` (`contract-student-search`).

Each group MUST apply its fixed ordering (ignoring arbitrary client `sort` overrides):

- `PENDING`: contracts awaiting the caller's own signature first (`AWAITING_CLIENT` for `CLIENT`, `AWAITING_DRIVER` for `DRIVER`), followed by all other `PENDING` contracts; within each tier, ordered by earliest `deadlineAt` first (contracts without an active turn deadline last), with a deterministic tie-breaker.
- `ACTIVE`: ordered alphabetically (`A` to `Z`, case- and accent-insensitive) by the counterparty's name (`driver.user.name` when the caller is `CLIENT`, `client.user.name` when the caller is `DRIVER`), with a deterministic tie-breaker (`startsOn` descending, `id` descending).
- `CLOSED`: ordered from most recent to oldest by last activity (`max(contract.updated_at, contract_document.updated_at)` descending, `id` descending; ready to switch to `closed_at` when VAN-90 introduces it).

#### Scenario: Pending group puts caller's turn first sorted by closest deadline

- **WHEN** a `CLIENT` has one contract `NOT_SENT`, two contracts `AWAITING_CLIENT` (with different `sentAt` timestamps), and one contract `AWAITING_DRIVER`
- **THEN** `GET /api/contracts/me?group=PENDING` returns the two `AWAITING_CLIENT` contracts first, ordered by earlier `deadlineAt`, followed by the remaining contracts

#### Scenario: Active group orders by counterparty name A-Z without accents

- **WHEN** a `DRIVER` calls `GET /api/contracts/me?group=ACTIVE` with clients named `"Zélia"`, `"Ágata"`, and `"Bruno"`
- **THEN** the contracts are ordered `"Ágata"`, `"Bruno"`, `"Zélia"`

#### Scenario: Search q matches client or driver name without accents

- **WHEN** a `DRIVER` calls `GET /api/contracts/me?group=ACTIVE&q=joao`
- **THEN** contracts whose client is named `"João Pedro"` are returned and `totalElements` reflects the filtered count

#### Scenario: Closed group orders most recently updated first

- **WHEN** a `CLIENT` has two `CLOSED` contracts whose latest activity timestamps differ (including a cancellation recorded on `contract_document`)
- **THEN** `GET /api/contracts/me?group=CLOSED` returns the contract with the later activity timestamp first

### Requirement: My contracts returns a lean page DTO without N+1 queries and counts match the lists

`GET /api/contracts/me` MUST return `Page<ContractListItemDTO>` with fields:
- `token`, `status`, `clientName`, `driverName`
- `dependentNames`: `List<String>` containing each contract item's snapshot dependent name in item creation order (`item.id` ascending)
- `startsOn`, `endsOn`
- `signature`: `null` when the contract has no document, or `{ status, deadlineAt, cancelReason }`
- `closedAt`: `null` for `PENDING` and `ACTIVE` contracts; populated with the contract's last activity timestamp for `CLOSED` contracts (placeholder until `closed_at` in VAN-90).

Loading a page MUST batch-fetch contract items and documents without triggering per-contract queries or loading schedule slots, and `GET /api/contracts/me/counts` MUST return `{ pending, active, closed }` matching the unfiltered group counts.

#### Scenario: Lean item projection and batch loading

- **WHEN** a caller fetches a page with `N` contracts on `GET /api/contracts/me`
- **THEN** the response items contain `token`, `status`, `clientName`, `driverName`, `dependentNames`, `startsOn`, `endsOn`, `signature` (`status`, `deadlineAt`, `cancelReason`), and `closedAt`
- **AND** the query count with `N` contracts equals the query count with 1 contract

#### Scenario: Route precedence resolves /me and /me/counts before /{token}

- **WHEN** an authenticated `CLIENT` requests `GET /api/contracts/me?group=PENDING` or `GET /api/contracts/me/counts`
- **THEN** Spring routes the request to the `/me` endpoints rather than treating `"me"` as a `{token}` path variable
