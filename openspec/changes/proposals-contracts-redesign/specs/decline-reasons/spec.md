## ADDED Requirements

### Requirement: Client declines a proposal with a reason
`POST /api/clients/me/proposals/{token}/decline` SHALL require `reason` (`PRICE_TOO_HIGH`, `SCHEDULE_MISMATCH`, `CHOSE_ANOTHER_DRIVER`, `NO_LONGER_NEEDED`, `OTHER`) and accept `note` (up to 500 characters). Both parties SHALL receive `declineReason` and `declineNote` in the proposal.

#### Scenario: Reason with a message
- **WHEN** the client declines with `PRICE_TOO_HIGH` and a note
- **THEN** the proposal becomes `DECLINED` and carries both values, for the client and for the driver
- **AND** the e-mail to the driver shows the reason in Portuguese and the message

#### Scenario: Reason without a message
- **WHEN** the note is missing or blank
- **THEN** `declineNote` is null

#### Scenario: Missing or unknown reason
- **WHEN** the reason is missing or is not one of the options
- **THEN** the API answers 400 and nothing changes

### Requirement: Driver declines a request with a reason
`POST /api/drivers/me/service-requests/{token}/decline` SHALL require `reason` (`NO_SEATS`, `OUT_OF_ROUTE`, `SCHEDULE_MISMATCH`, `CANNOT_MEET_PRICE`, `OTHER`) and accept `note` (up to 500 characters), for an open request and for one already answered with a proposal. Both parties SHALL receive `declineReason` and `declineNote` in the request.

#### Scenario: Ending a negotiation
- **WHEN** the driver declines a request that has a `SENT` proposal
- **THEN** the request becomes `DECLINED` with the reason and the proposal becomes `WITHDRAWN`

#### Scenario: Declined before this change
- **WHEN** a request was declined with free text
- **THEN** the text is in `declineNote` and `declineReason` is null
