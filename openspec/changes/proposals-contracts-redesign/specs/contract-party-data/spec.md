## ADDED Requirements

### Requirement: Data revealed by the signatures
The contract response SHALL carry `vehicle` for the client and `clientPhone` for the driver only when both parties signed and the contract was not cancelled. The driver SHALL always receive the vehicle. The client SHALL never receive `clientPhone`. An administrator SHALL receive both in every status. `vehicle` SHALL carry `manufactureYear`.

#### Scenario: Before both signatures
- **WHEN** the contract is `AWAITING_SIGNATURES`
- **THEN** the client gets `vehicle` and `vehicleToken` null and the driver gets `clientPhone` null

#### Scenario: Signed
- **WHEN** the contract is `SIGNED`, `ACTIVE`, `SUSPENDED`, `ENDED`, `TERMINATED` or `SUPERSEDED`
- **THEN** the client gets the vehicle with its year and the driver gets the phone

#### Scenario: Cancelled
- **WHEN** the contract is `CANCELLED`
- **THEN** the client gets no vehicle and the driver gets no phone

### Requirement: Proposal without the vehicle for the client
The proposal response SHALL carry `vehicle` only for the driver.

#### Scenario: Client reads a proposal
- **WHEN** the client reads a proposal or the chain of a request
- **THEN** `vehicle` is null

### Requirement: Signed PDF after cancellation
The signed PDF SHALL stay available to the parties after the contract is cancelled. A contract that never had both signatures SHALL keep answering 409 `contract.signature.not_signed`.

#### Scenario: Cancelled after signed
- **WHEN** a party downloads the signed PDF of a cancelled contract that has one
- **THEN** the API returns the file

### Requirement: Conversation identifies the client
The conversation response SHALL carry `clientToken` next to `driverToken`, so a party finds the conversation of a contract by token and never by name.

#### Scenario: Conversation of a contract
- **WHEN** a party lists their conversations
- **THEN** each one carries the `clientToken` and the `driverToken` that the contract of that pair carries
