## ADDED Requirements

### Requirement: Driver keeps the current terms

`POST /api/drivers/me/proposals/{token}/keep` SHALL stamp `answeredAt` on every unanswered adjustment of the driver's current (`SENT`) proposal, keep its terms, extend `validUntil` to 24 hours from now when less than that is left, and notify the client with `PROPOSAL_KEPT`.

#### Scenario: Pending adjustment

- **WHEN** the client asked for an adjustment and the driver keeps the terms
- **THEN** the proposal stays `SENT` with the same terms
- **AND** both parties see the adjustment with `answeredAt`
- **AND** the request summary no longer flags a pending adjustment
- **AND** the client is notified
- **AND** the request summary carries `keptAt`

#### Scenario: Less than a day left

- **WHEN** the driver keeps a proposal that expires in less than 24 hours
- **THEN** `validUntil` becomes 24 hours from now

#### Scenario: More than a day left

- **WHEN** the driver keeps a proposal that expires in more than 24 hours
- **THEN** `validUntil` does not change

#### Scenario: Expired

- **WHEN** the validity has passed and someone accepts, asks for an adjustment or keeps the terms
- **THEN** the API answers 409 with `proposal.expired`

#### Scenario: Nothing pending

- **WHEN** no adjustment waits for an answer
- **THEN** the API answers 409 with `proposal.adjustment.none_pending`

#### Scenario: Not the current version

- **WHEN** the proposal is no longer `SENT`
- **THEN** the API answers 409 with `proposal.not_current`

#### Scenario: New request after keeping

- **WHEN** the client asks for another adjustment after the driver kept the terms
- **THEN** the new adjustment is pending again

#### Scenario: Wrong caller

- **WHEN** a client calls the route
- **THEN** the API answers 403
