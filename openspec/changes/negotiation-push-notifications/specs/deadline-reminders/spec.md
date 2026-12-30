## ADDED Requirements

### Requirement: Starting a deadline schedules its reminder
When a deadline of a service request, a proposal or a signature turn starts, the system SHALL enqueue one `REMIND_DEADLINE` job in the same transaction, due at the deadline minus `vanep.deadline-reminder.lead-time` (24 hours by default). When that instant is not in the future, the system MUST NOT enqueue the job. The application MUST NOT start with a lead time that is zero or negative.

#### Scenario: Request sent
- **WHEN** Maria sends a request on Monday at 10:00, expiring on Thursday at 10:00
- **THEN** a `REMIND_DEADLINE` job of the request is due on Wednesday at 10:00

#### Scenario: Request reopened
- **WHEN** Carlos withdraws his proposal and the request reopens for 72 hours
- **THEN** a job is enqueued for 24 hours before the new deadline

#### Scenario: Proposal expired
- **WHEN** a proposal passes its deadline without an answer
- **THEN** the proposal is `EXPIRED`, the request reopens for 72 hours and a job is enqueued for 24 hours before the new deadline

#### Scenario: One-day proposal
- **WHEN** Carlos sends a proposal valid for 1 day
- **THEN** no `REMIND_DEADLINE` job is enqueued for it

#### Scenario: Signature turns
- **WHEN** the contract is sent for signature, and later the client signs
- **THEN** one job is enqueued for the client's deadline and, on the client's signature, another for the driver's deadline

#### Scenario: Rollback
- **WHEN** the transaction that starts the deadline rolls back
- **THEN** no job exists

### Requirement: The reminder goes to whoever has to act
When the job runs and the item still waits for an answer, the system SHALL notify only the party whose turn it is, once, by push and in-app notification, without e-mail, with the deeplink of the item.

#### Scenario: Request without an answer
- **WHEN** the job runs and the request is `OPEN`
- **THEN** the driver gets `SERVICE_REQUEST_EXPIRING`

#### Scenario: Proposal waiting for the family
- **WHEN** the job runs, the proposal is `SENT` and has no pending adjustment
- **THEN** the client gets `PROPOSAL_EXPIRING` and the driver gets nothing

#### Scenario: Proposal waiting for the driver
- **WHEN** the job runs and the `SENT` proposal has an adjustment without an answer
- **THEN** the driver gets `PROPOSAL_ADJUSTMENT_EXPIRING` and the client gets nothing

#### Scenario: Contract waiting for the client
- **WHEN** the job runs and the signature is `AWAITING_CLIENT`
- **THEN** the client gets `CONTRACT_SIGNATURE_EXPIRING` and the driver gets nothing

#### Scenario: Contract waiting for the driver
- **WHEN** the job runs and the signature is `AWAITING_DRIVER`
- **THEN** the driver gets `CONTRACT_SIGNATURE_EXPIRING` and the client gets nothing

### Requirement: An outdated reminder is dropped
The system MUST NOT notify when the item no longer waits for an answer, when its current deadline differs from the job's by more than one second, or when the deadline has passed. In these cases, and when the item does not resolve, the job SHALL complete without error.

#### Scenario: Request already answered
- **WHEN** Carlos sent a proposal before the job of the request runs
- **THEN** nobody is notified and the job completes

#### Scenario: Job of an earlier deadline
- **WHEN** the job of the first deadline runs after the request was reopened with a new one
- **THEN** it notifies nobody, and only the job of the new deadline notifies the driver

#### Scenario: Client signed in time
- **WHEN** the client's job runs after the client signed
- **THEN** nobody is notified by it

#### Scenario: Worker stopped past the deadline
- **WHEN** the worker comes back after the deadline
- **THEN** nobody is notified

#### Scenario: Deadline read back from the database
- **WHEN** the stored deadline differs from the job's only by the precision the database keeps
- **THEN** the reminder is sent

### Requirement: Keeping the proposal does not schedule another reminder
When a driver keeps the current proposal, the system MUST NOT enqueue a new `REMIND_DEADLINE` job.

#### Scenario: Kept with days left
- **WHEN** Carlos keeps a proposal that is valid for 5 more days
- **THEN** the job enqueued on sending still notifies the client 24 hours before the end

#### Scenario: Kept near the end
- **WHEN** Carlos keeps a proposal with 3 hours left and it is extended to 24 hours
- **THEN** the client gets `PROPOSAL_KEPT` and no other reminder
