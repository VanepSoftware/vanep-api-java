## ADDED Requirements

### Requirement: An unlinked passenger always has a van

`POST /api/drivers/me/unlinked-passengers` SHALL require `vehicleToken`, naming one of the caller's active vans. `PATCH /api/drivers/me/unlinked-passengers/{token}` MUST refuse `vehicleToken: null` and keep the current van.

#### Scenario: Create without a van

- **WHEN** a driver registers a passenger without `vehicleToken`
- **THEN** the API answers 400 with `unlinked_passenger.vehicle_token.required` on the field `vehicleToken`
- **AND** nothing is saved

#### Scenario: Clearing the van

- **WHEN** a driver sends `vehicleToken: null` in a patch
- **THEN** the API answers 400 with `unlinked_passenger.field.null`
- **AND** the passenger keeps the van

#### Scenario: Moving to another van

- **WHEN** a driver sends the token of another of their active vans
- **THEN** the passenger moves to that van

### Requirement: A van in use cannot be deleted

`DELETE /api/vehicles/{token}` SHALL answer 409 with `vehicle.in_use` while the van has an unlinked passenger or a contract whose status is `AWAITING_SIGNATURES`, `SIGNED`, `ACTIVE` or `SUSPENDED`. Deleting a van MUST NOT clear the van of any student.

#### Scenario: Van with a student

- **WHEN** the driver deletes a van that still has an unlinked passenger
- **THEN** the API answers 409 with `vehicle.in_use`
- **AND** the van and the passenger stay as they were

#### Scenario: Van with a contract in progress

- **WHEN** the van has a contract awaiting signatures, signed, active or suspended
- **THEN** the API answers 409 with `vehicle.in_use`

#### Scenario: Van nobody rides

- **WHEN** the van's students were removed and its contracts ended or were cancelled
- **THEN** the van is deleted (204)

### Requirement: Students without a van are fixed once

Migration `V92` SHALL clear the van of every unlinked passenger, and of every contract awaiting signatures, signed, active or suspended, that points at a deleted van. Then, for each driver with exactly one active van, every such student or contract without a van MUST get that van. Ended and cancelled contracts are left as they are.

#### Scenario: Driver with one van

- **WHEN** the migration runs for a driver with a single active van
- **THEN** none of the driver's unlinked passengers or contracts in progress is left without a van

#### Scenario: Driver with several vans

- **WHEN** the driver has two or more active vans
- **THEN** the students without a van stay without one until the driver chooses

### Requirement: The driver chooses the van of a student

`PUT /api/drivers/me/students/{token}/vehicle` SHALL set the van of one of the caller's students, named by the token the students list returns, to one of the caller's active vans, and answer 204. For a contract student the van MUST apply to the whole contract, only while the contract is in progress and has no van.

#### Scenario: Unlinked passenger

- **WHEN** the driver chooses a van for an unlinked passenger
- **THEN** the list shows the student in that van

#### Scenario: Contract without a van

- **WHEN** the driver chooses a van for a student of an active contract without one
- **THEN** the contract gets that van
- **AND** choosing again answers 409 with `driver_student.vehicle.already_set`

#### Scenario: Not the driver's student

- **WHEN** the token is another driver's student or a contract no longer in progress
- **THEN** the API answers 404 with `driver_student.not_found`

#### Scenario: Not the driver's van

- **WHEN** the van is another driver's, inactive or unknown
- **THEN** the API answers 422 with `unlinked_passenger.vehicle.not_owned`
