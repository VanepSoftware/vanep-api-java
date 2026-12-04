## Purpose

A client only accepts school transport with a driver and a van legally authorized for it (CTB arts. 136 and 138), and the contract states those credentials. The driver may send a proposal while a document only awaits Vanep's review, so the review queue does not cost them the family; the accept waits until the review approves it. The driver also needs the personal address that qualifies them in the contract. Which documents make up the credentials, and where they are stored, belongs to the `driver-credentials-review` change (VAN-86), through `SchoolTransportCredentialService`; this capability only uses them. The optional municipal authorization never fails the check.

## ADDED Requirements

### Requirement: Sending a proposal requires credentials the driver has done their part for

When the driver sends a proposal, the system MUST check the driver's and the offered vehicle's school transport credentials on the current date. A requirement is in review when it is not met but a submission with its file awaits Vanep's review and approving it would meet the requirement. If any requirement is missing, rejected or expired with no such submission, the system MUST reject the proposal with HTTP 422 (`code` `proposal.credentials.invalid`), naming in `failedCredentials` only those requirements, and persist nothing. If every unmet requirement is in review, the system MUST send the proposal.

#### Scenario: The offered van's inspection was rejected

- **WHEN** the driver sends a proposal offering a van whose inspection was rejected
- **THEN** the system returns HTTP 422 with the message resolved from `proposal.credentials.invalid`
- **AND** the response has `code` `proposal.credentials.invalid` and `failedCredentials` `["VEHICLE_INSPECTION"]`
- **AND** no proposal is created and the request stays `OPEN`

#### Scenario: A pending submission without its file

- **WHEN** the offered van's inspection is pending but its file was never sent
- **THEN** the system returns HTTP 422 with `failedCredentials` `["VEHICLE_INSPECTION"]`

#### Scenario: The offered van's inspection awaits review

- **WHEN** the driver sends a proposal offering a van whose only unmet requirement is an inspection sent with its file and not yet reviewed
- **THEN** the proposal is created
- **AND** the response has `awaitingCredentials` `true` and `pendingCredentials` `[{"requirement": "VEHICLE_INSPECTION", "inReview": true}]`

#### Scenario: Only the requirements the driver must act on are named

- **WHEN** the inspection awaits review and the criminal record was rejected
- **THEN** the system returns HTTP 422 with `failedCredentials` `["CRIMINAL_RECORD"]`

#### Scenario: Another van with valid documents

- **WHEN** the same driver sends the proposal offering another of their vans, whose credentials are approved and valid
- **THEN** the proposal is created with `awaitingCredentials` `false`

### Requirement: The parties see whether the accept waits for the driver's credentials

Every view of a proposal, and the summary of the current proposal in each party's list of service requests, MUST carry `awaitingCredentials`, `true` while the proposal is `SENT` and a credential of its driver or vehicle is unmet on the current date. The driver's views and list MUST also carry `pendingCredentials`, one entry per unmet requirement in the enum's order with `inReview` telling whether it only waits for Vanep's review. The client's views and list MUST NOT say which requirement is unmet: `pendingCredentials` is `null` for the client. A list MUST read the credentials of all its open proposals together, once per driver and vehicle, whatever the number of rows. A proposal that is not `SENT` awaits nothing. Both values are evaluated on each read, so an approval or a rejection in the review shows up without any change to the proposal.

#### Scenario: The client sees only that the accept is held back

- **WHEN** the client reads a `SENT` proposal whose van's inspection awaits review
- **THEN** the response has `awaitingCredentials` `true` and `pendingCredentials` `null`

#### Scenario: The driver's list names what holds each open proposal

- **WHEN** the driver lists their service requests and the open proposal of one offers a van whose inspection awaits review
- **THEN** that row's `currentProposal` has `awaitingCredentials` `true` and `pendingCredentials` `[{"requirement": "VEHICLE_INSPECTION", "inReview": true}]`
- **AND** the client's list shows the same row with `awaitingCredentials` `true` and `pendingCredentials` `null`

#### Scenario: A list reads the credentials once per driver and vehicle

- **WHEN** a page of the driver's list has three open proposals offering the same van and one accepted proposal
- **THEN** the credentials are read once, for that driver and van, and the accepted proposal awaits nothing

#### Scenario: A rejection in the review moves the requirement to the driver

- **WHEN** the admin rejects the inspection under review and the driver reads the proposal
- **THEN** the proposal is still `SENT`
- **AND** `pendingCredentials` is `[{"requirement": "VEHICLE_INSPECTION", "inReview": false}]`

#### Scenario: An approval releases the accept

- **WHEN** the admin approves the inspection and the client reads the proposal
- **THEN** the response has `awaitingCredentials` `false`

### Requirement: Accepting waits for the credentials

When the client accepts, the system MUST check the same credentials again for the proposal's driver and vehicle on the current date. A change in the request or the proposal since sending comes first, with the HTTP 409 `proposal.accept.stale`. If nothing changed and any credential is unmet, in review or not, the system MUST reject with HTTP 409 (`code` `proposal.accept.driver_pending`), keep the proposal `SENT` and persist nothing, so the client can accept the same proposal once the credentials are met and while it is valid.

#### Scenario: The inspection expired while the proposal was open

- **WHEN** the offered van's inspection expired after the proposal was sent and the client accepts
- **THEN** the system returns HTTP 409 with `code` `proposal.accept.driver_pending`
- **AND** the proposal is still `SENT`

#### Scenario: The accept goes through after the review approves

- **WHEN** the client's accept was refused while the inspection awaited review, the admin approves it and the client accepts again
- **THEN** the proposal is accepted

#### Scenario: A change in the proposal outranks the credentials

- **WHEN** the inspection awaits review and the van's plate changed since sending
- **THEN** the system returns HTTP 409 with `code` `proposal.accept.stale`

### Requirement: Sending and accepting require the driver's personal address

The contract qualifies the driver by their personal address, which the onboarding leaves optional. When the driver sends a proposal without one, the system MUST reject it with HTTP 422 (`code` `proposal.driver_address_required`) and persist nothing. When the client accepts and the driver no longer has one, the system MUST reject with the HTTP 409 (`code` `proposal.accept.stale`) it gives for any other change since sending.

#### Scenario: A driver without personal address sends a proposal

- **WHEN** a driver with valid credentials and no personal address sends a proposal
- **THEN** the system returns HTTP 422 with `code` `proposal.driver_address_required`
- **AND** no proposal is created and the request stays `OPEN`

#### Scenario: The driver cleared the address while the proposal was open

- **WHEN** the driver clears their personal address after sending and the client accepts
- **THEN** the system returns HTTP 409 with `code` `proposal.accept.stale` and the message resolved from it
- **AND** the proposal is still `SENT`

### Requirement: The contract states the credentials

The terms snapshot and the PDF MUST state, as read at acceptance, each credential's number (when the document has one) and its validity date.

#### Scenario: The PDF names the authorization

- **WHEN** a contract is generated for a driver whose municipal authorization is number `12345`, valid until `2026-12-31`
- **THEN** the PDF contains `12345` and `31/12/2026`
