## ADDED Requirements

### Requirement: An open app is told that a negotiation changed
After a service request, proposal or contract changes, the system MUST send a signal with no data to the user destination `/user/queue/negotiation-changes`. A request or proposal change made by one side MUST reach the user of the other side, withdrawals included; a deadline that passes and a block between users send no signal; a ready document, a signature, a cancellation or the start of a contract MUST reach both parties. The signal MUST be sent only after the transaction that made the change commits. Subscribing to the queue MUST be allowed only through the `/user` prefix, so each user receives only their own signals.

#### Scenario: The family asks for an adjustment
- **WHEN** the driver is subscribed to `/user/queue/negotiation-changes` and the family asks for an adjustment
- **THEN** the driver receives an empty signal and the family receives none

#### Scenario: The family withdraws the request
- **WHEN** the driver is subscribed and the family withdraws an open request
- **THEN** the driver receives an empty signal, and no push or e-mail is sent

#### Scenario: The contract is signed
- **WHEN** both parties are subscribed and the last signature is confirmed
- **THEN** both receive the signal
