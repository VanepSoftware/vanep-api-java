## Purpose

A contract shows what was contracted from itself: each item keeps plain ids and a snapshot of the dependent, the school and the city, so removing or restoring the registry never hides an item of a contract (R14 of the `service-request-proposal`).

## ADDED Requirements

### Requirement: The contract item keeps plain ids and a snapshot

Each contract item MUST keep the dependent, the school and the pickup city as plain ids, and a snapshot written once with the dependent's name and birth date, the school's name, and the city's name and state. The snapshot MUST be written by every path that creates an item (generation from a proposal, admin creation, seeder) and MUST NOT change afterwards. Existing items MUST receive their snapshot from the registry when this change is applied.

#### Scenario: The admin creates a contract

- **WHEN** an admin creates a contract for a dependent
- **THEN** the item stores the dependent's name and birth date, the school name and the city name and state as they were at creation

#### Scenario: Items created before this change

- **WHEN** the migration of this change runs on a database with contract items
- **THEN** every existing item has a snapshot with the current name of its dependent, school and city, including registry rows already removed

### Requirement: The contract is read from the snapshot

Every contract response MUST show each item's dependent name, school name and city name from the snapshot, and the dependent, school and city tokens from the plain ids, including registry rows that were removed. Removing a dependent, a school or a city MUST NOT remove the item from the contract response.

#### Scenario: A contract that ended keeps its item after the dependent is removed

- **WHEN** a contract is `ENDED` and the client removes the dependent
- **THEN** the contract response still lists the item with the dependent's token and name

#### Scenario: Renaming the dependent does not rename the contract

- **WHEN** the client renames a dependent after the contract was created
- **THEN** the contract item still shows the original name

### Requirement: The route keeps reading active contracts

The route passengers, the occupancy and the slot conflict rules MUST keep working by the item's plain dependent id, with the same results as before this change for active contracts.

#### Scenario: Route passengers after the change

- **WHEN** the driver's route for a day is read after this change
- **THEN** it lists the same passengers, with the same names, schools and pickup times, as before it
