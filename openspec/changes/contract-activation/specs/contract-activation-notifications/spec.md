## Purpose

The driver learns that a request ended because the family contracted another driver, without learning who, and both parties are reminded on the morning the transport starts.

## ADDED Requirements

### Requirement: The driver is told when the retirement withdraws a request

When the retirement withdraws a service request (`withdrawalReason` `CONTRACTED_ELSEWHERE`), the system MUST notify the request's driver with type `SERVICE_REQUEST_WITHDRAWN`, by push and in-app notification, without e-mail, with a deeplink to the request. The text MUST say that the family contracted another driver and MUST NOT name that driver. A request withdrawn by the client, declined or closed by a block MUST NOT send this notice: the driver sees it as closed in the request list, and declining and blocking keep their own notices.

#### Scenario: Retired request

- **WHEN** Carlos's request is withdrawn with `CONTRACTED_ELSEWHERE`
- **THEN** Carlos gets one `SERVICE_REQUEST_WITHDRAWN` notification saying the family contracted another driver, with a deeplink to the request

#### Scenario: The client withdraws by hand

- **WHEN** the client withdraws a request
- **THEN** the driver gets no notification, and the request shows `status` `WITHDRAWN` with `withdrawalReason` `null`

#### Scenario: The client declines the proposal

- **WHEN** the client declines the current proposal
- **THEN** the driver gets only the existing `PROPOSAL_DECLINED` notification

### Requirement: A contract cancelled for a competitor tells only its driver

When a contract is cancelled with `cancelReason` `CONTRACTED_ELSEWHERE`, the system MUST notify only that contract's driver with the existing `CONTRACT_CANCELLED` type, by push and e-mail, with a reason text saying the family contracted another driver. The client MUST NOT be notified.

#### Scenario: Competing contract cancelled

- **WHEN** the contract with Carlos is cancelled with `CONTRACTED_ELSEWHERE`
- **THEN** Carlos gets `CONTRACT_CANCELLED` with that reason
- **AND** the client gets nothing about it

### Requirement: Both parties are reminded on the start date

When the sweep moves a contract to `ACTIVE` on its own `startsOn`, the system MUST notify the client and the driver with type `CONTRACT_STARTED`, by push and in-app notification, without e-mail, with a deeplink to the contract. The notification MUST be stored when the contract goes into force and its push MUST NOT be sent before the configured start notice time of that day (`vanep.contract-term.start-notice-time`, 06:00 by default, America/Sao_Paulo). A contract activated after its `startsOn`, or activated by an admin, MUST NOT send this notice.

#### Scenario: Activated at midnight

- **WHEN** the sweep activates a contract on its start date at 00:01
- **THEN** both parties have a `CONTRACT_STARTED` notification in the app at once
- **AND** its push is sent at 06:00

#### Scenario: Activated late

- **WHEN** a contract starting on 2027-02-01 is activated on 2027-02-03
- **THEN** no `CONTRACT_STARTED` notification is sent
