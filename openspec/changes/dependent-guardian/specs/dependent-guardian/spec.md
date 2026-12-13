## ADDED Requirements

### Requirement: Secondary guardian reads a shared dependent

A client with an `ACTIVE` row in `dependent_guardian` for a dependent SHALL read that dependent (`GET /api/dependent/{token}`) and its school days (`GET /api/dependent/{token}/school-days`). The response SHALL carry `guardianAccess` with the owner's name and the permission flags; the owner's response SHALL have `guardianAccess` null.

#### Scenario: Active guardian

- **WHEN** the owner approved the secondary guardian
- **THEN** the guardian reads the dependent with `guardianAccess.ownerName` and the three flags

#### Scenario: Not approved yet

- **WHEN** the guardian row is `INVITED` or `AWAITING_APPROVAL`
- **THEN** the API answers 403 with `dependent.forbidden`

#### Scenario: Removed guardian

- **WHEN** the guardian row was soft deleted
- **THEN** the API answers 403 with `dependent.forbidden`

#### Scenario: Owner deleted the dependent

- **WHEN** the owner deleted the dependent
- **THEN** the guardian gets 404 and cannot restore it (403)

### Requirement: Writes stay with the owner in phase 1

Update, school days replacement, delete and restore SHALL keep answering 403 to a secondary guardian, whatever its flags.

#### Scenario: Guardian with every flag

- **WHEN** an active guardian sends PATCH, PUT school days or DELETE
- **THEN** the API answers 403 and the dependent is unchanged

### Requirement: Shared dependents list

`GET /api/dependent/shared` SHALL list the dependents shared with the caller through an `ACTIVE` guardian row, ordered by name, each with `guardianAccess`. `GET /api/dependent` SHALL keep listing only the caller's own dependents. The number of SQL statements SHALL not grow with the number of shared dependents.

#### Scenario: Mixed statuses

- **WHEN** the caller has two active shares and one awaiting approval
- **THEN** the list has the two active dependents, ordered by name, each with its owner's name

#### Scenario: Nothing shared

- **WHEN** nothing is shared with the caller
- **THEN** the list is empty

### Requirement: The guardian's day includes shared dependents

`GET /api/clients/me/day` SHALL include the vans of the active contracts of dependents shared with the caller, next to the caller's own.

#### Scenario: Shared child rides today

- **WHEN** a shared dependent has an active contract riding today
- **THEN** the caller's day lists that van with the dependent as a rider
