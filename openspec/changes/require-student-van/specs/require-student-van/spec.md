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
