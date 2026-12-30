## Purpose

Once the contract PDF is ready, the contract is sent for signature without anyone acting, and each party gets a link that only works on their turn. Outside the app, the link reaches the signer only by the provider's e-mail (S5, S10, S18).

## ADDED Requirements

### Requirement: A ready document is sent for signature

When a generated contract's document becomes `READY` while the contract is `AWAITING_SIGNATURES` and signing is on, the system MUST enqueue the sending in the same transaction. The job MUST create the provider document from the stored PDF, with the names from the terms snapshot and each party's current account e-mail, and record once the provider, its document id, the sandbox flag, each signature id and link, and the sending time.

#### Scenario: The document is sent after printing

- **WHEN** a client accepts a proposal and the worker prints the PDF
- **THEN** the contract's `signature.status` becomes `AWAITING_CLIENT` with `sentAt` filled
- **AND** the fake gateway received one document with the client first and the driver second

### Requirement: A sending happens once, and only while awaiting signatures

Sending a document that was already sent, or whose contract is no longer `AWAITING_SIGNATURES`, MUST change nothing. Transient sending failures MUST follow the queue's automatic retry and replay schedule (15 min, 1 h, 6 h); permanent failures and manual retries MUST go through the admin route.

#### Scenario: Sending twice changes nothing

- **WHEN** the sending job of an already sent document runs again
- **THEN** no new provider document is created and the recorded links stay the same

#### Scenario: A cancelled contract is not sent

- **WHEN** the admin cancels a contract before its PDF is ready and the PDF then becomes ready
- **THEN** nothing is sent to the provider

#### Scenario: A failed sending marks the document and can be retried by the admin

- **WHEN** the queue gives up sending a contract (permanently or after exhausting attempts)
- **THEN** `signature.status` becomes `SEND_FAILED`, and `signature_send_failed_at` and `signature_send_failure_code` are recorded atomically with `failed_jobs`
- **AND** `GET /api/contracts/{token}/signature-link` answers 409 with code `contract.signature.send_failed` (while signing is enabled)
- **WHEN** an admin calls `POST /api/contracts/{token}/signature/retry`
- **THEN** the response is 202, the failure markers are cleared (`signature.status` returns to `NOT_SENT`), and the sending is enqueued again
- **WHEN** the contract was already sent
- **THEN** the response is 409 with code `contract.signature.already_sent`

### Requirement: Older contracts are sent only when the admin asks

Turning the `CONTRACT_SIGNATURE` flag on MUST NOT send contracts accepted with it off. For those, `POST /api/contracts/{token}/signature/retry` MUST resolve the flag again for the driver: with it on, signing is stored as on in the contract and the sending is enqueued; with it off, nothing changes. A contract with signing already on MUST NOT depend on the flag.

#### Scenario: A contract from before the flag was on

- **WHEN** a contract was accepted with the flag off and the flag is then turned on
- **THEN** nothing is sent to the provider
- **WHEN** an admin calls `POST /api/contracts/{token}/signature/retry` for it
- **THEN** the response is 202, the contract keeps signing on and the sending is enqueued

#### Scenario: The flag is still off for the driver

- **WHEN** an admin calls `POST /api/contracts/{token}/signature/retry` for a contract accepted with the flag off, and the flag is off for its driver
- **THEN** the response is 409 with code `contract.signature.disabled` and nothing is sent

### Requirement: A contract never has two provider documents

Before creating a provider document, the job MUST look for one already created for the same contract, matched by the full contract token. It MUST reuse a document only when it is the single match and its sandbox flag and its signers' e-mails and order are the expected ones, and then enqueue its reconciliation. With more than one match, or a match that differs, it MUST fail permanently without creating or choosing a document.

#### Scenario: The provider's answer was lost

- **WHEN** the provider created the document but its answer never arrived, and the job runs again
- **THEN** the existing document is recorded and no second document is created

#### Scenario: The match is not certain

- **WHEN** the lookup finds two documents for the contract, or one with another signer
- **THEN** nothing is created or recorded and the job fails permanently

### Requirement: A failed lookup never creates a document

When the lookup for an existing document fails or is incomplete, the job MUST fail transiently without creating one. When the provider refuses the credentials, it MUST fail permanently, also without creating one.

#### Scenario: The lookup fails

- **WHEN** the provider does not answer the lookup
- **THEN** no document is created and the job is retried

### Requirement: Each party gets the signing link only on their turn

`GET /api/contracts/{token}/signature-link` MUST answer only a party of the contract, never an admin: support does not forward signing links (S5). It MUST return the link and the deadline of the party whose turn it is: the client until the client signs, then the driver until the driver signs. Once both signed, it MUST answer 409 `contract.signature.already_signed`. The contract response MUST never include signing links.

#### Scenario: The client gets the link first

- **WHEN** the client asks for the link of a sent contract nobody signed
- **THEN** the response is 200 with the client's `url` and a `deadlineAt` 48 h after sending

#### Scenario: The driver waits for the client

- **WHEN** the driver asks for the link before the client signs
- **THEN** the response is 409 with code `contract.signature.not_your_turn`
- **WHEN** the client has signed and the driver asks
- **THEN** the response is 200 with the driver's `url` and a `deadlineAt` 48 h after the client's signature

#### Scenario: Not yet sent or not awaiting

- **WHEN** a party asks for the link of a contract whose document was not sent yet
- **THEN** the response is 409 with code `contract.signature.not_sent`
- **WHEN** the contract is `SIGNED` or `CANCELLED`
- **THEN** the response is 409 with code `contract.signature.not_awaiting`

#### Scenario: Someone else

- **WHEN** a user who is not a party asks for the link, even an admin with `show_contract`
- **THEN** the response is 403

#### Scenario: Both parties signed

- **WHEN** the driver has just signed and either party asks for the link
- **THEN** the response is 409 with code `contract.signature.already_signed`

### Requirement: The contract shows where the signing stands

The contract response MUST include a `signature` block for generated contracts with: `status` (`NOT_SENT`, `SEND_FAILED`, `AWAITING_CLIENT`, `AWAITING_DRIVER`, `FINISHING`, `SIGNED`, `CANCELLED`), `sentAt`, `clientSignedAt`, `driverSignedAt`, the `deadlineAt` of the turn, `signedPdfSha256`, `sendFailureCode`, `cancelReason`, `refusalReason` and, for `show_contract` only, `refusalNote`. While `status` is `SEND_FAILED`, `sendFailureCode` MUST expose the full failure code to `show_contract`, expose `INVALID_CLIENT_EMAIL` (signer 0), `INVALID_DRIVER_EMAIL` (signer 1), or `INVALID_SIGNER_EMAIL` (both or unspecified) to contract parties when the provider rejected a signer's e-mail, and stay null for contract parties on internal or operational failure codes; outside `SEND_FAILED`, `sendFailureCode` MUST be null. Legacy contracts without a document MUST have `signature` null. It MUST be read in batch, with no query per contract.

#### Scenario: The client sees the driver's turn

- **WHEN** the client has signed and reads the contract
- **THEN** `signature.status` is `AWAITING_DRIVER`, `clientSignedAt` is filled and `deadlineAt` is the driver's

#### Scenario: Both signed, the contract is finishing

- **WHEN** both parties signed and the final files are not stored yet
- **THEN** the contract is still `AWAITING_SIGNATURES`, `signature.status` is `FINISHING` and `deadlineAt` is null
- **AND** it becomes `SIGNED`, or `CANCELLED` if the slot was taken, without anyone acting
