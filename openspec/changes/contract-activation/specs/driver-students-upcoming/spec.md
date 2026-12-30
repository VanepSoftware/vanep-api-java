## Purpose

Between the signature and the start date, the driver sees the new student in the student list with the day the transport starts, while the route of the day keeps only contracts in force.

## ADDED Requirements

### Requirement: The student list shows contracts that start later

`GET /api/drivers/me/students` MUST list, besides the students of `ACTIVE` contracts in force today, the students of the driver's `SIGNED` contracts whose `endsOn` is today or later. Every contract row MUST carry `startsOn`, the contract's start date; unlinked rows MUST carry `startsOn` `null`. An unlinked passenger merged into a dependent that appears as a contract row MUST NOT appear again as an unlinked row. The vehicle filter MUST apply to these rows as it applies to the others. The route passengers MUST keep counting only `ACTIVE` contracts in force on the service date.

#### Scenario: Signed in December, starts in February

- **WHEN** the driver has a `SIGNED` contract for Pedro starting on 2027-02-01 and asks for the list on 2026-12-20
- **THEN** Pedro is listed with `startsOn` 2027-02-01
- **AND** Pedro is not in the route passengers of 2026-12-21

#### Scenario: Merged unlinked passenger

- **WHEN** Pedro was the driver's unlinked passenger, was merged into the dependent, and now has a `SIGNED` contract
- **THEN** Pedro is listed once, as the contract row

#### Scenario: Contract in force

- **WHEN** Pedro's contract is `ACTIVE` and started on 2027-02-01
- **THEN** Pedro is listed with `startsOn` 2027-02-01

#### Scenario: Cancelled contract

- **WHEN** the contract was cancelled
- **THEN** its students are not listed from it
