## ADDED Requirements

### Requirement: Seats held on a chosen day

`GET /api/drivers/me/occupancy` SHALL accept an optional ISO `date`. With it, the passengers per shift MUST count every contract in force on that day whose status is `AWAITING_SIGNATURES`, `SIGNED`, `ACTIVE` or `SUSPENDED`, plus the driver's unlinked passengers, counting once an unlinked passenger already linked to one of those contracts' dependents. `students` and `studentsWithFamily` MUST count the same statuses.

#### Scenario: Contract starting later

- **WHEN** the driver asks for the day before a signed contract starts
- **THEN** its students are not counted
- **AND** asking for its start date counts them

#### Scenario: Proposal accepted, contract awaiting signatures

- **WHEN** the driver asks for a day inside the term of a contract awaiting signatures
- **THEN** its students are counted in their shifts

#### Scenario: Suspended contract

- **WHEN** a suspended contract is in force on the day
- **THEN** its students are counted in their shifts

#### Scenario: Cancelled contract

- **WHEN** a contract was cancelled
- **THEN** its students are never counted

#### Scenario: Invalid date

- **WHEN** `date` is not an ISO date
- **THEN** the API answers 400 with `request.parameter_invalid`

### Requirement: Occupancy of today unchanged

Without `date`, the occupancy SHALL keep counting only `ACTIVE` contracts in force today.

#### Scenario: No date

- **WHEN** the driver asks without `date`
- **THEN** a contract awaiting signatures is not counted
