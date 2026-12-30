## ADDED Requirements

### Requirement: The driver is notified of a new service request
When a client sends a service request, the system SHALL notify the driver with type `SERVICE_REQUEST_RECEIVED`, in the transaction that saves the request, with the deeplink of the request. The existing e-mail MUST still be sent.

#### Scenario: Request sent
- **WHEN** Maria sends a request to Carlos
- **THEN** Carlos has a `SERVICE_REQUEST_RECEIVED` notification whose `deeplink` ends in `/deeplink/solicitacoes/{requestToken}`
- **AND** a `SEND_PUSH` job references it
- **AND** Maria gets no notification

#### Scenario: Request refused by the API
- **WHEN** the sending fails validation and rolls back
- **THEN** neither a notification nor a job exists

### Requirement: The client is notified of a declined service request
When a driver declines a service request, the system SHALL notify the client with type `SERVICE_REQUEST_DECLINED` and the deeplink of the request. The notification MUST NOT contain the decline note.

#### Scenario: Request declined with a note
- **WHEN** Carlos declines the request with reason `OTHER` and a note
- **THEN** Maria has a `SERVICE_REQUEST_DECLINED` notification with the deeplink of the request
- **AND** neither its title nor its body contains the note

### Requirement: The driver is notified of a requested adjustment
When a client asks for an adjustment, the system SHALL notify the driver with type `PROPOSAL_ADJUSTMENT_REQUESTED`, naming the field to change, with the deeplink of the proposal. The notification MUST NOT contain the client's note.

#### Scenario: Price adjustment
- **WHEN** Maria asks Carlos to change the price
- **THEN** Carlos has a `PROPOSAL_ADJUSTMENT_REQUESTED` notification with body `Maria · Valor`
- **AND** its `deeplink` ends in `/deeplink/propostas/{proposalToken}`

#### Scenario: Second adjustment on the same proposal
- **WHEN** Maria asks for a second adjustment, of the period, before Carlos answers
- **THEN** Carlos gets a second notification with body `Maria · Período`

### Requirement: The client is notified of a withdrawn proposal
When a driver withdraws a proposal, the system SHALL notify the client with type `PROPOSAL_WITHDRAWN` and the deeplink of the proposal, without e-mail. A proposal that expires or is superseded by a new version MUST NOT send this notification.

#### Scenario: Proposal withdrawn
- **WHEN** Carlos withdraws the proposal
- **THEN** Maria has a `PROPOSAL_WITHDRAWN` notification with the deeplink of the proposal
- **AND** no e-mail is enqueued

#### Scenario: New version sent
- **WHEN** Carlos sends version 2 of the proposal
- **THEN** Maria gets `PROPOSAL_RECEIVED` and no `PROPOSAL_WITHDRAWN`

### Requirement: A missing party never breaks the negotiation
When the item or the recipient of one of these events does not resolve, the system MUST skip the notification, log a warning and let the negotiation transaction commit.

#### Scenario: Recipient not found
- **WHEN** the event refers to a user token that does not resolve
- **THEN** no notification is stored and the request, adjustment, decline or withdrawal is still saved

### Requirement: The recipient can open the item of every notification
Every notification about a service request, proposal or contract SHALL carry in `data.deeplink` the link of that item, and its recipient SHALL be able to read the item by the token in the link, whatever its status. Anyone who is not a party MUST NOT be able to read it.

#### Scenario: Withdrawn proposal opened by the client
- **WHEN** Maria reads the proposal of a `PROPOSAL_WITHDRAWN` notification by its token
- **THEN** the API answers 200 with status `WITHDRAWN` and the `serviceRequestToken`

#### Scenario: Declined request opened by the client
- **WHEN** Maria reads the request of a `SERVICE_REQUEST_DECLINED` notification by its token
- **THEN** the API answers 200 with status `DECLINED`

#### Scenario: Request withdrawn before the driver taps
- **WHEN** Carlos taps a `SERVICE_REQUEST_RECEIVED` notification after Maria withdrew the request
- **THEN** the API answers 200 with status `WITHDRAWN`

#### Scenario: Someone else's token
- **WHEN** another driver reads the request by its token
- **THEN** the API answers 404 `service_request.not_found`

#### Scenario: Someone else's contract
- **WHEN** a user who is not a party reads the contract by its token
- **THEN** the API answers 403 `auth.forbidden`
