## Purpose

A signed contract goes into force on its start date and ends after its end date without anyone acting, so the route, the link and the dependent's slots always follow the contract's term.

## ADDED Requirements

### Requirement: A signed contract goes into force on its start date

The expiry sweep MUST move to `ACTIVE` every `SIGNED` contract whose `startsOn` is on or before today in the America/Sao_Paulo time zone, through the same transition rules as any other activation. Going into force MUST put its dependents in the driver's route passengers and retire the driver's unlinked passengers merged into those dependents. A contract that fails to activate MUST stay `SIGNED`, be logged, and not stop the sweep from activating the others; it is tried again in the next round.

#### Scenario: Start date arrives

- **WHEN** a contract `SIGNED` in December starts on 2027-02-01 and the sweep runs on 2027-02-01
- **THEN** the contract is `ACTIVE` and its dependents are in the route passengers of that day

#### Scenario: Signed after the start date

- **WHEN** a contract starting on 2027-02-01 reaches `SIGNED` on 2027-02-03
- **THEN** the next sweep moves it to `ACTIVE`

#### Scenario: Not yet

- **WHEN** the sweep runs the day before `startsOn`
- **THEN** the contract stays `SIGNED`

#### Scenario: One contract fails

- **WHEN** one due contract cannot be activated
- **THEN** the other due contracts in the same round are activated

### Requirement: A contract ends after its end date

The expiry sweep MUST move to `ENDED` every `ACTIVE` or `SUSPENDED` contract whose `endsOn` is before today in the America/Sao_Paulo time zone. Ending MUST recompute the link status and free the dependent's slots. Ending MUST run before activation in the same round, so a contract that follows another one on the same pair can go into force on the day after the previous one ends.

#### Scenario: Day after the end

- **WHEN** a contract ends on 2027-12-15 and the sweep runs on 2027-12-16
- **THEN** the contract is `ENDED` and the link is no longer `ACTIVE` unless another contract keeps it

#### Scenario: Last day still in force

- **WHEN** the sweep runs on 2027-12-15
- **THEN** the contract is still `ACTIVE`

#### Scenario: Suspended contract reaches its end

- **WHEN** a `SUSPENDED` contract's end date passes
- **THEN** the contract is `ENDED`

### Requirement: The admin activates only from the start date

`PATCH /api/contracts/{token}` to `ACTIVE` MUST answer 422 with code `contract.activation.before_start` when the contract's `startsOn` is after today in the America/Sao_Paulo time zone, and leave the contract unchanged. From the start date on, the admin MAY still activate by hand, with the same effects as the sweep.

#### Scenario: Too early

- **WHEN** the admin moves to `ACTIVE` a `SIGNED` contract that starts tomorrow
- **THEN** the API answers 422 `contract.activation.before_start` and the contract stays `SIGNED`

#### Scenario: On the start date

- **WHEN** the admin moves to `ACTIVE` a `SIGNED` contract that starts today
- **THEN** the contract is `ACTIVE`
