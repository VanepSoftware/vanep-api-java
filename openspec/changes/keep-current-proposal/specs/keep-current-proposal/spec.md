## ADDED Requirements

### Requirement: Driver keeps the current terms

`POST /api/drivers/me/proposals/{token}/keep` SHALL stamp `answeredAt` on every unanswered adjustment of the driver's current (`SENT`) proposal, keep its terms and validity, and notify the client with `PROPOSAL_KEPT`.

#### Scenario: Pending adjustment

- **WHEN** the client asked for an adjustment and the driver keeps the terms
- **THEN** the proposal stays `SENT` with the same `validUntil`
- **AND** both parties see the adjustment with `answeredAt`
- **AND** the request summary no longer flags a pending adjustment
- **AND** the client is notified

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
