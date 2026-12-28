## ADDED Requirements

### Requirement: Adjustment with a structured suggestion
`POST /api/clients/me/proposals/{token}/adjustments` SHALL accept `field`, `suggestion` and `note` (up to 500 characters). The shape of `suggestion` SHALL follow `field`, as in the table of design D5. `suggestion` SHALL be required for every field except `OTHER`, which SHALL have none and SHALL require the note. `suggestedValue` SHALL NOT exist in the API or in the database.

#### Scenario: Price
- **WHEN** the client asks for `PRICE` with `installmentAmount` 300
- **THEN** the adjustment is stored and both parties read the same suggestion back

#### Scenario: Schedule of one student
- **WHEN** the client asks for `SCHEDULE` with the new week of one of the two students
- **THEN** the suggestion comes back with that student's token and slots only

#### Scenario: Other without a message
- **WHEN** the field is `OTHER` and the note is blank
- **THEN** the API answers 422 `proposal.adjustment.note.required`

#### Scenario: Suggestion that does not fit the field
- **WHEN** the suggestion is missing, has the shape of another field, or comes with `OTHER`
- **THEN** the API answers 400 or 422 with a message, never 500, and nothing is stored

### Requirement: Valid suggestion
The API SHALL refuse a suggestion the driver could not turn into a proposal: an amount that is not positive or has more than two decimals, installments outside 1 to 12, a period the contract terms policy refuses, a student outside the proposal, a repeated student, a student without slots, repeated slots, or a leg the request did not ask for.

#### Scenario: Student outside the proposal
- **WHEN** the suggestion names a student who is not in the proposal
- **THEN** the API answers 422 and nothing is stored

### Requirement: Pending adjustments in the summary
The current proposal summary SHALL carry `pendingAdjustments`, the unanswered adjustments of a `SENT` proposal, oldest first, with the same shape as in the proposal, in place of `hasPendingAdjustment`. A page of requests SHALL read them with a constant number of queries.

#### Scenario: Driver's list
- **WHEN** a client asked for `PRICE` 300 on a proposal of 340
- **THEN** the driver's list item carries the amount of the proposal and the suggestion

#### Scenario: Answered
- **WHEN** the driver kept the terms or sent a new version
- **THEN** `pendingAdjustments` is empty
