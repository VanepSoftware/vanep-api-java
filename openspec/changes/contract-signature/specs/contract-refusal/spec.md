## Purpose

Either party can refuse the contract in the app before signing, with a reason from a closed list. The other party sees the reason; a free note under "Other" stays with Vanep (S19, S21).

## ADDED Requirements

### Requirement: A party refuses before signing, with a reason of their role

`POST /api/contracts/{token}/refuse` MUST accept only a party of a contract that is `AWAITING_SIGNATURES` and who has not signed it yet. The client MAY refuse with `FOUND_ANOTHER_TRANSPORT`, `NO_LONGER_NEEDED`, `DISAGREE_WITH_TERMS`, `WRONG_CONTRACT_DATA` or `OTHER`; the driver with `NO_SEATS`, `CANNOT_SERVE_ROUTE`, `WRONG_CONTRACT_DATA` or `OTHER`. `OTHER` MUST come with a note of up to 280 characters. The driver MAY refuse before the client signs.

#### Scenario: The client refuses

- **WHEN** the client refuses a sent contract with `FOUND_ANOTHER_TRANSPORT`
- **THEN** the response is 200, the contract is `CANCELLED` with `cancelReason` `CLIENT_REFUSED` and `refusalReason` `FOUND_ANOTHER_TRANSPORT`
- **AND** the provider document cancellation is enqueued and the driver is notified; the client, who refused, is not

#### Scenario: The driver refuses before the client signs

- **WHEN** the driver refuses with `NO_SEATS` and the client has not signed
- **THEN** the contract is `CANCELLED` with `cancelReason` `DRIVER_REFUSED`

#### Scenario: Reason of the other role

- **WHEN** the client refuses with `NO_SEATS`
- **THEN** the response is 422 with code `contract.refusal.reason_not_allowed` and nothing changes

#### Scenario: Other without a note

- **WHEN** a party refuses with `OTHER` and no note
- **THEN** the response is 422 with code `contract.refusal.note_required`

#### Scenario: Already signed

- **WHEN** the client signed and then tries to refuse
- **THEN** the response is 409 with code `contract.refusal.already_signed`

#### Scenario: Not awaiting signatures

- **WHEN** a party refuses a `SIGNED` or `CANCELLED` contract
- **THEN** the response is 409 with code `contract.signature.not_awaiting`

### Requirement: A refusal never beats a signature

Before refusing a sent contract, the system MUST reconcile it with the provider and keep what it learned even when the refusal is denied. If the provider cannot be read, the refusal MUST answer 503 with code `contract.signature.provider_unavailable` and change nothing.

#### Scenario: The signature notice is late

- **WHEN** the client signed at the provider, no webhook arrived yet and the client refuses
- **THEN** the response is 409 with code `contract.refusal.already_signed` and `signature.clientSignedAt` is filled

#### Scenario: Both already signed

- **WHEN** both parties signed at the provider, no webhook arrived yet and the driver refuses
- **THEN** the response is 409 with code `contract.refusal.already_signed` and the contract becomes `SIGNED`

#### Scenario: The sending answer was lost and both already signed

- **WHEN** Vanep does not know the provider document because the sending answer was lost, both parties signed it and one of them refuses
- **THEN** the response is 409 with code `contract.refusal.already_signed` and the contract is not cancelled

#### Scenario: The provider is down

- **WHEN** a party refuses a sent contract and the provider does not answer
- **THEN** the response is 503 with code `contract.signature.provider_unavailable` and the contract is unchanged

### Requirement: The note is only for Vanep

The contract response MUST show `refusalReason` to both parties and `refusalNote` only to callers with `show_contract`. Notifications MUST never include the note.

#### Scenario: The driver reads a refusal with a note

- **WHEN** the client refused with `OTHER` and a note, and the driver reads the contract
- **THEN** `refusalReason` is `OTHER` and `refusalNote` is null

### Requirement: A new negotiation starts with a new request

Cancelling a generated contract MUST leave its service request `CONVERTED` and its proposal `ACCEPTED`. The client MAY then send a new service request to the same driver, and the dependents are no longer locked by that contract.

#### Scenario: Asking again after a refusal

- **WHEN** a contract was refused and the client sends a new service request to the same driver for the same child
- **THEN** the request is created
