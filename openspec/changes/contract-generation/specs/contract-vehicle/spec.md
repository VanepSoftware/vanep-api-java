## Purpose

The contract knows which van provides the service, so the driver's students can be grouped by van and the contract text names the vehicle that was offered and accepted.

## ADDED Requirements

### Requirement: The generated contract keeps the proposal's vehicle

A contract generated from a proposal MUST reference the proposal's vehicle. A contract created by an admin MUST have no vehicle. The contract response MUST include `vehicleToken` (`null` when there is none, and for the client until both signatures, see `proposals-contracts-redesign`), resolved even when the vehicle was later removed.

#### Scenario: The generated contract names the van

- **WHEN** a client accepts a proposal that offered the driver's van with plate `ABC1D23`
- **THEN** the contract's `vehicleToken` is that van's token
- **AND** the terms snapshot and the PDF show plate `ABC1D23`

#### Scenario: The van is removed after the contract

- **WHEN** the driver removes the van after the contract was generated
- **THEN** the contract response still returns its `vehicleToken`

#### Scenario: Admin contract

- **WHEN** a party reads a contract created by an admin
- **THEN** its `vehicleToken` is `null`

### Requirement: Students and occupancy by van follow the contract's van

`GET /api/drivers/me/students` and `GET /api/drivers/me/occupancy` filtered by `vehicleToken` MUST count a contract student only in the contract's van. A contract without a van (created by an admin), or whose van was deactivated or removed, MUST count as a student without a van, present in every van. Without the filter, every student MUST be listed. A contract student MUST respond the contract's `vehicleToken` (`null` when the contract has no van).

#### Scenario: Filtering by the contract's van

- **WHEN** a driver has an active contract with van A, an active contract with van B and an active admin contract without a van, and filters by van A
- **THEN** the result has the van A contract's students and the admin contract's students, and not the van B contract's students
- **AND** the van A students respond van A's `vehicleToken`

#### Scenario: The contract's van left service

- **WHEN** the van of an active contract is deactivated and the driver filters by another van
- **THEN** the contract's students are in the result, as students without a van

#### Scenario: Occupancy by van

- **WHEN** the same driver reads the occupancy filtered by van B
- **THEN** each shift counts the van B contract's students and the admin contract's students
