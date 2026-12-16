## Purpose

A dependent's reserved weekday and leg belong to a contract only during that contract's term. Two contracts for the same slot are a conflict only when their terms overlap, so a family can sign next year's contract with another driver while this year's contract is still running.

## ADDED Requirements

### Requirement: A slot is taken only by a contract whose term overlaps

The system MUST treat a dependent's (weekday, leg) as taken only by another contract that is `SIGNED`, `ACTIVE` or `SUSPENDED` and whose term (`startsOn` to `endsOn`, inclusive) overlaps the term of the contract being checked. This rule MUST apply to every check that already guards the dependent's slots: accepting a proposal (409 `proposal.accept.slot_taken`), moving a contract to `SIGNED` (409 `contract.item.slot_conflict`, and `SLOT_TAKEN` when the provider's signatures finish) and restoring a contract (409 `contract.item.slot_conflict`). Contracts `AWAITING_SIGNATURES`, `CANCELLED`, `ENDED`, `TERMINATED` or `SUPERSEDED` MUST never take a slot.

#### Scenario: Next year with another driver

- **WHEN** a dependent has an `ACTIVE` contract from 2027-02-01 to 2027-12-15 for Monday outbound, and the client accepts a proposal from another driver from 2028-02-01 to 2028-12-15 for Monday outbound
- **THEN** the contract is generated

#### Scenario: Overlapping terms still conflict

- **WHEN** the second proposal runs from 2027-11-01 to 2028-06-30 for Monday outbound
- **THEN** the acceptance is refused with 409 `proposal.accept.slot_taken` and nothing changes

#### Scenario: Terms that touch on one day conflict

- **WHEN** one contract ends on 2027-12-15 and the other starts on 2027-12-15, both for Monday outbound
- **THEN** the second one cannot reach `SIGNED`

#### Scenario: Another leg is never a conflict

- **WHEN** a dependent has an `ACTIVE` contract for Monday outbound and another driver's contract asks for Monday return in the same term
- **THEN** the second contract can be accepted and signed
