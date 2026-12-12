## Purpose

The parties learn about each step of the signing without opening the app: the driver when it is their turn, both when the contract is signed or falls (S23). The provider already e-mails each signer on their turn, so Vanep does not repeat that e-mail.

## ADDED Requirements

### Requirement: The driver is told when it is their turn

When the client's signature is first recorded, the system MUST send the driver a push of type `CONTRACT_AWAITING_DRIVER_SIGNATURE`, titled "Contrato aguardando sua assinatura", with the client's name, the students' first names and the driver's deadline in São Paulo time ("{Responsável} assinou o contrato de transporte de {alunos}. Revise e assine até {data e hora} para confirmar a vaga."), carrying the `contractToken`. No e-mail MUST be sent by Vanep for this step.

#### Scenario: Turn of the driver

- **WHEN** the client signs and the contract is reconciled
- **THEN** the driver receives one `CONTRACT_AWAITING_DRIVER_SIGNATURE` push with the deadline 48 h after the client's signature

### Requirement: Both parties are told when the contract is signed

When the contract becomes `SIGNED` by signature, both parties MUST receive a push and an e-mail of type `CONTRACT_SIGNED`, titled "Contrato assinado", naming the other party and the start date.

#### Scenario: Signed

- **WHEN** the contract becomes `SIGNED`
- **THEN** the client and the driver each receive one `CONTRACT_SIGNED` push and one e-mail

### Requirement: The parties are told when the contract falls, and why

When a generated contract is cancelled, a push and an e-mail of type `CONTRACT_CANCELLED`, titled "Contrato cancelado", MUST name the other party and the reason: the listed reason of a refusal, the signing deadline, the slot already taken, or the Vanep team. Both parties MUST receive them, except on a refusal: whoever refused did it in the app, so only the other party is told. A refusal with `OTHER` MUST be told without a reason, and its note MUST never appear.

#### Scenario: Refused by the driver

- **WHEN** the driver refuses with `NO_SEATS`
- **THEN** only the client receives `CONTRACT_CANCELLED`: "O contrato com {driver} foi cancelado. Motivo: não há mais vaga na van."

#### Scenario: Refused with a note

- **WHEN** the client refuses with `OTHER` and a note
- **THEN** only the driver receives `CONTRACT_CANCELLED`: "O contrato com {client} foi cancelado.", without a reason and without the note

#### Scenario: The turn expired

- **WHEN** the sweep cancels a contract whose turn expired
- **THEN** both parties receive `CONTRACT_CANCELLED` with the reason "o prazo para assinar terminou"
