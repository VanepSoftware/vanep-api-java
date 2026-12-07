## Purpose

Each party has 48 hours on their turn. Vanep's sweep is the source of truth: the client's clock starts when the contract is sent, the driver's when the client signs (S20). Admin signing gives way to the provider's signature (S22).

## ADDED Requirements

### Requirement: An unanswered turn cancels the contract

The signature sweep MUST cancel, with `cancelReason` `SIGNATURE_EXPIRED`, each contract `AWAITING_SIGNATURES` whose client has not signed `VANEP_SIGNATURE_DEADLINE` after sending, or whose driver has not signed `VANEP_SIGNATURE_DEADLINE` after the client's signature. Cancelling MUST enqueue the provider document cancellation and notify both parties. A contract not sent yet MUST have no running deadline.

#### Scenario: The client lets the deadline pass

- **WHEN** 48 h pass after sending and the client has not signed
- **THEN** the next sweep cancels the contract with `cancelReason` `SIGNATURE_EXPIRED`

#### Scenario: The driver's clock starts at the client's signature

- **WHEN** the client signs 40 h after sending
- **THEN** the driver's `deadlineAt` is 48 h after the client's signature, and the contract is not cancelled at 48 h after sending

### Requirement: The deadline never beats a signature

Before cancelling a contract by deadline, the sweep MUST enqueue a reconciliation job so a signature that arrived without a webhook is never cancelled. If the provider cannot be read, the contract MUST stay as it is while the queue retries with backoff and replays, and a subsequent sweep after `VANEP_SIGNATURE_RECONCILE_AFTER` tries again if still awaiting.

#### Scenario: A signature the webhook missed

- **WHEN** the driver signed before the deadline, the webhook was lost and the deadline passes
- **THEN** the sweep reconciles first and the contract becomes `SIGNED`, not `CANCELLED`

#### Scenario: The provider is down when the deadline passes

- **WHEN** the deadline passes and the provider does not answer
- **THEN** the contract stays `AWAITING_SIGNATURES`
- **AND** the reconciliation job retries with backoff (and replays from `failed_jobs`) until the provider answers

#### Scenario: The provider document is gone when the deadline passes

- **WHEN** the deadline passes and the provider answers that the document does not exist
- **THEN** the contract stays `AWAITING_SIGNATURES` and the provider is asked again only after `VANEP_SIGNATURE_RECONCILE_AFTER`
- **AND** if the document is there by then, the deadline cancels the contract

### Requirement: The provider document is cancelled when the contract falls

When a sent contract is cancelled for any reason, the system MUST block the pending provider document through a job, so that its signing links stop accepting signatures. Deleting the document is not enough. A provider document that no longer exists or is already finished MUST count as done. When the sending was requested but Vanep never learned the provider document, the job MUST look for documents created for that contract and block every one it finds.

#### Scenario: The sending answer was lost

- **WHEN** the provider created the document, its answer was lost and the contract is cancelled before the next attempt
- **THEN** the job finds the document by the contract token and blocks it

#### Scenario: Cancelled by deadline

- **WHEN** a sent contract is cancelled by deadline
- **THEN** a provider cancellation job is enqueued for its document

### Requirement: The admin does not sign generated contracts

With signing on, or for a contract whose sending was already requested, `PATCH /api/contracts/{token}` to `SIGNED` MUST answer 409 with code `contract.signature.required` for a contract that has a document. Legacy contracts without a document MUST keep today's transitions.

#### Scenario: Admin tries to sign

- **WHEN** an admin moves a generated contract to `SIGNED`
- **THEN** the response is 409 with code `contract.signature.required` and the contract stays `AWAITING_SIGNATURES`

### Requirement: The admin cancels a generated contract

Moving to `CANCELLED` MUST still be allowed. For a contract with a document it MUST record `cancelReason` `ADMIN_CANCELLED`, cancel the provider document if sent, and notify both parties.

#### Scenario: Admin cancels

- **WHEN** an admin moves a sent generated contract to `CANCELLED`
- **THEN** the contract is `CANCELLED` with `cancelReason` `ADMIN_CANCELLED` and a provider cancellation job is enqueued

### Requirement: The admin's cancellation checks the signatures first

Before cancelling a sent contract, the system MUST reconcile it. If both parties already signed, it MUST NOT be cancelled and the answer MUST be 409 `contract.signature.already_signed`. If the provider cannot be read, the answer MUST be 503 `contract.signature.provider_unavailable` and nothing changes. If the provider answers that the document does not exist, the cancellation MUST go through. When the sending answer was lost, the same checks MUST use the documents found for that contract.

#### Scenario: Admin cancels a contract both parties just signed

- **WHEN** both parties signed at the provider, no webhook arrived yet and an admin moves the contract to `CANCELLED`
- **THEN** the response is 409 with code `contract.signature.already_signed` and the contract becomes `SIGNED`

#### Scenario: Admin cancels a contract whose provider document is gone

- **WHEN** the provider answers that the document does not exist and an admin moves the contract to `CANCELLED`
- **THEN** the contract is `CANCELLED` with `cancelReason` `ADMIN_CANCELLED`

### Requirement: A contract out for signature is cancelled before it is deleted

`DELETE /api/contracts/{token}` MUST answer 409 with code `contract.signature.cancel_first`, and change nothing, for a contract `AWAITING_SIGNATURES` whose sending was requested, with signing on or off. Every other contract MUST be deleted as before.

#### Scenario: Admin deletes a sent contract

- **WHEN** an admin deletes a contract that was sent and awaits signatures
- **THEN** the response is 409 with code `contract.signature.cancel_first` and the contract is still there

#### Scenario: Admin cancels and then deletes

- **WHEN** an admin cancels a sent contract and then deletes it
- **THEN** the response is 204 and the provider document is blocked
