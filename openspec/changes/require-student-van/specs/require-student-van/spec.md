## ADDED Requirements

### Requirement: An unlinked passenger always has a van

`POST /api/drivers/me/unlinked-passengers` SHALL require a non-blank `vehicleToken` naming one of the caller's active vans. `PATCH /api/drivers/me/unlinked-passengers/{token}` MUST refuse `vehicleToken: null` and keep the current van, keep the current van when `vehicleToken` is omitted, and allow moving the passenger to another active van owned by the caller.

#### Scenario: Create without a van

- **WHEN** a driver registers a passenger without `vehicleToken` or with a blank `vehicleToken`
- **THEN** the API answers 400 with `unlinked_passenger.vehicle_token.required` on the field `vehicleToken`
- **AND** nothing is saved

#### Scenario: Clearing the van

- **WHEN** a driver sends `vehicleToken: null` in a patch
- **THEN** the API answers 400 with `unlinked_passenger.field.null`
- **AND** the passenger keeps the van

#### Scenario: Omitting the van on patch

- **WHEN** a driver patches an unlinked passenger without sending `vehicleToken`
- **THEN** the passenger keeps its current van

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

### Requirement: Van deletion and student assignment serialize on the van row

`VehicleService.delete` and `OwnVehicleService.lockOwnActiveVehicle` SHALL acquire a pessimistic lock on the target van row so concurrent deletion and student assignment cannot interleave and leave a student pointing at a deleted van.

#### Scenario: Delete while a student is being assigned to the van

- **WHEN** a delete transaction waits on the van row lock held by a concurrent student creation or patch that commits
- **THEN** the delete sees the newly assigned student and answers 409 with `vehicle.in_use`

#### Scenario: Assign a student while the van is being deleted

- **WHEN** a student creation or patch waits on the van row lock held by a concurrent delete that commits
- **THEN** the assignment sees the van is no longer active and answers 422
