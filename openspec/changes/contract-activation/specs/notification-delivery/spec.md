## MODIFIED Requirements

### Requirement: Notification events store the notification and enqueue the push in the business transaction
The system SHALL, for each notification-producing domain event, store one in-app notification per recipient and enqueue one `SEND_PUSH` job per stored notification, in the transaction that published the event. It SHALL NOT call FCM in the request thread. The job SHALL run at once, unless the notification states a later push time, in which case the job SHALL be scheduled for that time while the notification is stored at once. The events are: chat message sent, proposal sent, proposal accepted, proposal declined, contract created (client and driver), and driver reviewed (approved or rejected).

#### Scenario: Event, notification and job commit together
- **WHEN** a proposal is sent and its transaction commits
- **THEN** a `notification` row exists for the client of that proposal and a `SEND_PUSH` job references its token

#### Scenario: Rolled-back event leaves nothing
- **WHEN** the transaction that published the event rolls back
- **THEN** neither a notification nor a job exists

#### Scenario: Contract created notifies both parties
- **WHEN** a contract is created
- **THEN** two notifications and two jobs exist, one for the client's user and one for the driver's user

#### Scenario: Notification visible before the push
- **WHEN** the request returns
- **THEN** the recipient already sees the notification in the in-app list, whether or not the push was sent

#### Scenario: Chat title uses the sender name
- **WHEN** a chat message event is handled
- **THEN** the stored title is the pt-BR chat title with the sender's name

#### Scenario: Push scheduled for later
- **WHEN** a notification is stored at 00:01 with a push time of 06:00 the same day
- **THEN** the notification is in the in-app list at once and its `SEND_PUSH` job is due at 06:00
