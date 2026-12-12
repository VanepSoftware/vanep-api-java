## Purpose

There is one way to learn what happened at the provider: read the document's current state and move the contract from it. Webhooks and the stale-contract sweep both call it, so nothing depends on event order or delivery (S13, S14, S15, S16).

## ADDED Requirements

### Requirement: Reconciliation records each signature once

Reconciling a provider document MUST read its current state through the gateway and record the client's and the driver's signing time the first time each appears. Recording the client's signature MUST notify the driver that it is their turn. Reconciling twice MUST change nothing.

#### Scenario: The client signs

- **WHEN** the provider reports the client signed and the contract is reconciled
- **THEN** `signature.clientSignedAt` is filled, `signature.status` is `AWAITING_DRIVER` and the driver is notified once

### Requirement: Both signatures make the contract SIGNED

When the provider reports the document finished, reconciliation MUST wait one minute after the last signature, so the final files are complete, and then store the signed PDF and the PAdES PDF privately, record the finishing time and move the contract to `SIGNED` through the same rules as before (document `READY`, dependents' slots free, link recomputed to `ACTIVE`). Both parties MUST be notified.

#### Scenario: Both parties signed

- **WHEN** the provider reports the document finished and one minute passes after the last signature
- **THEN** the contract is `SIGNED`, `signature.status` is `SIGNED`, the client–driver link is `ACTIVE`
- **AND** the signed PDF and the PAdES PDF are stored privately

#### Scenario: A final file cannot be downloaded

- **WHEN** both parties signed and every attempt of the job to download a final file fails
- **THEN** the contract stays `AWAITING_SIGNATURES` with both signature times filled and an error is logged
- **AND** the next sweep tries again

### Requirement: The parties can open the signed contract

`GET /api/contracts/{token}/document/signed` MUST return the signed PDF to the parties of the contract and to callers with `show_contract`, except when the contract is `CANCELLED` (which MUST answer 409 `contract.signature.not_signed`, even if signed files were kept as an internal record on `SLOT_TAKEN`). `signature.signedPdfSha256` MUST be filled once the signed PDF is stored and null before that. The original PDF MUST stay available at its current route. The PAdES PDF MUST NOT be served by any route.

#### Scenario: A party opens the signed contract

- **WHEN** both parties signed and the client or the driver asks for the signed PDF
- **THEN** the response is 200 with the PDF that carries both signatures

#### Scenario: Not signed yet

- **WHEN** a party asks for the signed PDF before both signatures
- **THEN** the response is 409 with code `contract.signature.not_signed`

#### Scenario: Someone else

- **WHEN** a user who is not a party and has no `show_contract` asks for the signed PDF
- **THEN** the response is 403

### Requirement: A slot taken by another contract cancels at the end

If moving to `SIGNED` fails because a dependent already has the same (weekday, leg) in another signed contract, reconciliation MUST cancel the contract with `cancelReason` `SLOT_TAKEN`, keep the signed files as an internal record (not served by `/document/signed`), and notify both parties.

#### Scenario: Two contracts for the same child

- **WHEN** a child has two contracts awaiting signatures for the same slot, the first finishes signing and then the second finishes
- **THEN** the first is `SIGNED` and the second is `CANCELLED` with `cancelReason` `SLOT_TAKEN`

### Requirement: Late news on a closed contract changes nothing

Reconciling a provider document whose contract is no longer `AWAITING_SIGNATURES`, or a provider document Vanep does not know, MUST change nothing beyond marking the events processed.

#### Scenario: Signature after refusal

- **WHEN** the client refused a contract and the provider later reports the driver signed
- **THEN** the contract stays `CANCELLED` and nobody is notified

### Requirement: Reading the provider never holds the contract locked

Reconciliation MUST read the provider and download the final files without holding the contract document locked. The lock MUST last only the writes, each in a short transaction of its own that checks the contract again, so a refusal or an admin action never waits for the provider. The signatures MUST be recorded before the final files are downloaded, so a failed download never undoes them.

#### Scenario: A slow provider

- **WHEN** a reconciliation waits for a slow provider and the client refuses the same contract
- **THEN** the refusal does not wait for that reading

#### Scenario: Two reconciliations at once

- **WHEN** two reconciliations of a finished document run at the same time
- **THEN** the files are stored once and the contract becomes `SIGNED` once

### Requirement: The signature sweep runs apart from the expiry sweep

The signature sweep MUST have its own schedule (`VANEP_SIGNATURE_SWEEP_INTERVAL`, default one minute), under the same switch as the expiry sweep, so a slow provider never delays the expiry of proposals and service requests.

#### Scenario: A slow provider during the sweep

- **WHEN** the signature sweep waits for a slow provider
- **THEN** proposals and service requests keep expiring on time

### Requirement: Stale contracts are reconciled by the sweep

The signature sweep MUST enqueue the reconciliation of each sent contract still `AWAITING_SIGNATURES` whose latest news (sending, a signature or the last reconciliation) is older than `VANEP_SIGNATURE_RECONCILE_AFTER`, and record when it did, so each contract is read at most once per interval.

#### Scenario: A lost webhook

- **WHEN** the client signs, no webhook arrives and the interval passes
- **THEN** the next sweep reconciles the contract and `signature.clientSignedAt` is filled

### Requirement: The sweep reads a limited number of contracts

Each sweep MUST read at most `VANEP_SIGNATURE_SWEEP_LIMIT` contracts from the provider (default 5), counting overdue and stale contracts together, oldest news first. The remaining ones MUST wait for the next sweeps. A contract the provider cannot read MUST NOT keep the others from being read. The limits of proposals and service requests MUST NOT change.

#### Scenario: More contracts than the limit

- **WHEN** 12 contracts are due and the limit is 5
- **THEN** the sweep reads the 5 with the oldest news
- **AND** the next two sweeps read the other 7

#### Scenario: Contracts the provider cannot read

- **WHEN** 5 overdue contracts cannot be read and another contract is due
- **THEN** the next sweep reads the other contract first
