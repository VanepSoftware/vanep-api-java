## Purpose

Accepting a proposal is the moment the agreement exists, so it is also the moment the contract exists: the client's acceptance generates the contract, its items, its schedule, its vehicle and the proof of its document (the terms snapshot and the template version) in the same transaction, and nobody "creates" a contract by hand in the business flow (D3 of the spike). The PDF is printed from that proof right after the commit.

## ADDED Requirements

### Requirement: Accepting a proposal generates the contract

When the client accepts the current proposal (`POST /api/clients/me/proposals/{token}/accept`), the system MUST, in the same transaction that moves the proposal to `ACCEPTED` and the service request to `CONVERTED`, create a contract for the proposal's link with:

- status `AWAITING_SIGNATURES`
- `startsOn`, `endsOn`, `totalAmount`, `installments` and `dueDay` copied from the proposal
- the proposal's vehicle (see `contract-vehicle`)
- one item per proposal item, with the dependent, the dependent's school and the dependent's current pickup address (zip code, street, number, complement, neighborhood, city, place id), and a new schedule whose slots copy the proposal item's slots (weekday, leg, shift, pickup time)
- one contract document (see `contract-document`), written `PENDING` with the terms snapshot and the template version, and the printing of its PDF enqueued in the same transaction

The proposal MUST record the contract it generated (`resulting_contract_id`). The link status MUST be recomputed from the contracts and stays `PENDING` while the contract awaits signatures, also when the link already had an ended contract (a renewal). After the commit, the driver MUST receive a single notification, `PROPOSAL_ACCEPTED`, saying the proposal was accepted and the contract was generated, carrying the proposal token and the contract token. The client MUST NOT be notified, and no `CONTRACT_CREATED` notification MUST be sent for a generated contract. If any step of the acceptance fails, nothing MUST be persisted: the proposal stays `SENT`, the request stays `ANSWERED`, and no contract, item, schedule, document or printing job remains. A failure while printing the PDF afterwards MUST NOT undo the acceptance (see `contract-document`).

#### Scenario: The client accepts and the contract is born awaiting signatures

- **WHEN** the client accepts the current `SENT` proposal for two siblings with `childDataConsent = true`
- **THEN** the response is HTTP 200 with the proposal `ACCEPTED` and a non-null `contractToken`
- **AND** the contract with that token is `AWAITING_SIGNATURES`, has the proposal's period, total, installments and due day, and two items with the slots of the proposal
- **AND** the link is still `PENDING`
- **AND** after the commit, the driver receives one `PROPOSAL_ACCEPTED` notification with the proposal token and the contract token, saying the contract was generated
- **AND** the client receives no notification and no `CONTRACT_CREATED` notification is sent

#### Scenario: The contract schedule is a copy

- **WHEN** a contract is generated from a proposal
- **THEN** each contract item points to a schedule of its own, distinct from the proposal item's schedule, with the same slots

#### Scenario: A failure leaves nothing behind

- **WHEN** the generation fails after the contract rows were written (for example, a party's personal address disappeared between the check and the snapshot)
- **THEN** the system returns an error
- **AND** the proposal is still `SENT`, the request is still `ANSWERED`, no contract exists for the link, and no printing job is queued
- **AND** no notification is sent

#### Scenario: A rendering failure does not undo the acceptance

- **WHEN** the client accepts a proposal and the PDF of its contract cannot be rendered
- **THEN** the response is HTTP 200 with the proposal `ACCEPTED` and the `contractToken`
- **AND** the contract exists `AWAITING_SIGNATURES` with its document `PENDING`, and later `FAILED`
- **AND** the next acceptance of another proposal succeeds the same way

### Requirement: The exact pickup address reaches the driver only with the contract

The contract item MUST copy the dependent's full pickup address at the moment of acceptance. The request and the proposal MUST keep showing the driver only the city and the neighborhood. The contract response MUST show the full pickup address to both parties.

#### Scenario: The driver sees the street only on the contract

- **WHEN** the driver reads the accepted proposal and then the generated contract
- **THEN** the proposal shows only the city and the neighborhood of each dependent
- **AND** the contract items show the street, number, complement and zip code

### Requirement: Accepting requires the parental consent for the child's data

The accept request MUST carry a body with `childDataConsent` equal to `true`. A missing body, a missing field, `false` or a non-boolean value MUST be rejected with HTTP 400 (`proposal.accept.consent_required` for missing or `false`) and nothing MUST change. The consent moment MUST be recorded in the contract document's terms snapshot.

#### Scenario: Accepting without consent is rejected

- **WHEN** the client accepts a proposal with an empty body or with `childDataConsent = false`
- **THEN** the system returns HTTP 400 with the message resolved from `proposal.accept.consent_required`
- **AND** the proposal is still `SENT` and no contract exists

#### Scenario: The consent is recorded

- **WHEN** the client accepts with `childDataConsent = true`
- **THEN** the terms snapshot of the generated contract records the consent timestamp, equal to the proposal's `acceptedAt`

### Requirement: Accepting requires the client's personal address

The client MUST have a personal address to accept: the contract qualifies them by it. A client without one MUST be rejected with HTTP 422 (`code` `proposal.accept.client_address_required`) and nothing MUST change. The check comes after the caller, the proposal and the consent are checked, so another client still gets 404 and a missing consent still gets 400.

#### Scenario: The client removed their address after the request

- **WHEN** a client who cleared their personal address accepts the current proposal with `childDataConsent = true`
- **THEN** the system returns HTTP 422 with `code` `proposal.accept.client_address_required`
- **AND** the proposal is still `SENT` and no contract exists

### Requirement: Accepting checks the dependents' slots against signed contracts

Before generating, the system MUST reject the acceptance with HTTP 409 (`proposal.accept.slot_taken`) when any dependent of the proposal already has the same (weekday, leg) in a contract that is `SIGNED`, `ACTIVE` or `SUSPENDED`, of any driver. Contracts `AWAITING_SIGNATURES` MUST NOT block the acceptance: the slot is reserved only by signing.

#### Scenario: A dependent already signed with another driver

- **WHEN** a dependent has an `ACTIVE` contract with another driver on Monday outbound and the client accepts a proposal that also covers Monday outbound for that dependent
- **THEN** the system returns HTTP 409 with the message resolved from `proposal.accept.slot_taken`
- **AND** nothing changes

#### Scenario: Two accepted proposals awaiting signatures do not block each other

- **WHEN** a dependent is in a contract `AWAITING_SIGNATURES` with driver A and the client accepts a proposal from driver B for the same slots
- **THEN** the acceptance succeeds and a second contract is generated `AWAITING_SIGNATURES`

### Requirement: The proposal shows the contract it generated

Both views of the proposal (client and driver) MUST include `contractToken`: the token of the generated contract when the proposal is `ACCEPTED` and generated one, and `null` otherwise. The token MUST be returned even when the contract was later removed by an admin.

#### Scenario: Reading an accepted proposal

- **WHEN** either party reads a proposal accepted after this change
- **THEN** `contractToken` is the generated contract's token

#### Scenario: Proposals accepted before this change

- **WHEN** either party reads a proposal accepted before this change
- **THEN** `contractToken` is `null`

### Requirement: A generated contract awaiting signatures is the pair's contract in progress

A generated contract in `AWAITING_SIGNATURES` MUST count as a contract in progress for every rule that already uses that set: the pair cannot open a new service request, the parties cannot block each other, and its dependents cannot be removed nor change school, address or school days. Until the signature phase exists, an admin MUST be able to move it to `SIGNED` (only with its document `READY`, see `contract-document`) or `CANCELLED` through `PATCH /api/contracts/{token}`, under the existing state machine.

#### Scenario: The pair cannot request again while the contract awaits signatures

- **WHEN** the client sends a new service request to the same driver after accepting
- **THEN** the system returns HTTP 422 with the message resolved from `service_request.link.has_contract`

#### Scenario: The admin cancels a generated contract

- **WHEN** an admin patches a generated contract from `AWAITING_SIGNATURES` to `CANCELLED`
- **THEN** the contract is `CANCELLED`, the link status is recomputed and the dependents are no longer locked by it
