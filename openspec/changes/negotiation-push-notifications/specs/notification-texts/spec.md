## ADDED Requirements

### Requirement: Every notification has a short title and one line
The system SHALL store every notification with a short title that says what happened and a body of one line with who, until when or why, as listed in D5 of the design. The push and the in-app list SHALL use the same text. The texts MUST be pt-BR, MUST NOT end with a period and MUST come from `messages*.properties`.

#### Scenario: Proposal received
- **WHEN** Carlos Souza sends a proposal to Maria
- **THEN** the notification has title `Nova proposta` and body `Carlos Souza`

#### Scenario: Chat message
- **WHEN** Carlos Souza sends Maria a chat message
- **THEN** the notification has title `Nova mensagem` and body `Carlos Souza`, and none of the message text

#### Scenario: Driver's turn to sign
- **WHEN** Maria Oliveira signs and the driver's deadline is 2026-12-27 at 14:00 in São Paulo
- **THEN** the driver's notification has title `Contrato para assinar` and body `Maria Oliveira · até 27/12`

#### Scenario: Deadline near midnight
- **WHEN** a deadline is 2026-12-28T01:00Z
- **THEN** the body shows `27/12`, the date in São Paulo

#### Scenario: Every type has its text
- **WHEN** the texts are checked for each `NotificationType`
- **THEN** a title and a body exist in `messages.properties` and in `messages_pt_BR.properties`

### Requirement: The client's full name is only shown to the driver after there is a contract
Notifications to the driver about a service request or a proposal without a contract SHALL show only the client's first name. `CHAT_MESSAGE` is an exception and SHALL show the full name, which the conversation already gives the driver.

#### Scenario: New request
- **WHEN** Maria Oliveira sends a request
- **THEN** the driver's notification body is `Maria`

#### Scenario: Request closed by another contract
- **WHEN** the request of Maria Oliveira is closed because she contracted another driver
- **THEN** the body is `Maria fechou com outro motorista`

#### Scenario: Chat before the contract
- **WHEN** Maria Oliveira sends the driver a message before there is a contract
- **THEN** the body is `Maria Oliveira`

#### Scenario: Proposal accepted
- **WHEN** Maria Oliveira accepts the proposal and the contract is generated
- **THEN** the body is `Maria Oliveira`

### Requirement: The contract ready notification tells the earliest deadline
The `CONTRACT_DOCUMENT_READY` body SHALL tell a date that is never later than the client's real deadline to sign. When the contract is not going to digital signature, it MUST NOT tell a deadline. The sending request made by the same event MUST be recorded before the body is written. When the notification is sent does not change.

#### Scenario: Going to signature
- **WHEN** a late document gets ready on 2026-12-25 at 14:00 in São Paulo and its sending for signature was requested
- **THEN** the body is `Revise e assine até 27/12`

#### Scenario: Digital signature off
- **WHEN** a late document gets ready and no sending was requested
- **THEN** the body is `Revise o contrato`

### Requirement: The cancelled contract notification has a short reason
The `CONTRACT_CANCELLED` body SHALL have the other party's name and the short reason of D5. For the refusal reason `OTHER` it SHALL have only the name, and the refusal note MUST NOT appear.

#### Scenario: Deadline passed
- **WHEN** the contract between Maria Oliveira and Carlos Souza is cancelled with `SIGNATURE_EXPIRED`
- **THEN** Maria's body is `Carlos Souza · prazo vencido` and Carlos's is `Maria Oliveira · prazo vencido`

#### Scenario: Refused for another reason
- **WHEN** Maria Oliveira refuses with `OTHER` and a note
- **THEN** Carlos's body is `Maria Oliveira`

### Requirement: Contract e-mails keep their full text
The e-mails of a signed and of a cancelled contract SHALL keep the subject and the message they have today, from message keys of their own.

#### Scenario: Signed contract
- **WHEN** the contract is signed by both parties
- **THEN** the push body is `Pelas duas partes`
- **AND** the e-mail still says who the contract is with and when the transport starts
