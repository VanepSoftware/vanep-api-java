## REMOVED Requirements

### Requirement: Drivers rate clients

**Reason**: clients are not rated in Vanep.

**Migration**: none. `/api/client-ratings` answers 404, and the table `client_rating` and the column `client.rating` are dropped.

## ADDED Requirements

### Requirement: Clients have no rating

The API MUST NOT store or return a rating of a client.

#### Scenario: Client answers

- **WHEN** an admin lists or opens a client, or the client reads their own summary
- **THEN** the answer has no `rating`

#### Scenario: Driver ratings stay

- **WHEN** a client rates a driver
- **THEN** the rating is stored and the average of the driver is updated, as before
