## Purpose

A dependent can never hold the same weekday and leg in two signed contracts. Generated contracts reach `SIGNED` by a transition instead of being created signed, so the transition has to run the same slot conflict check that creation and restoration already run.

## ADDED Requirements

### Requirement: Moving a contract to SIGNED checks the dependents' slots

When a contract moves to `SIGNED`, the system MUST reject the transition with HTTP 409 (`contract.item.slot_conflict`) if any of its dependents has the same (weekday, leg) in another contract that is `SIGNED`, `ACTIVE` or `SUSPENDED`, and leave the contract unchanged. Concurrent transitions for the same dependent MUST be serialized so that only one of them can succeed.

#### Scenario: The admin signs one of two competing contracts

- **WHEN** a dependent has two generated contracts `AWAITING_SIGNATURES` with different drivers for Monday outbound, and an admin moves the first to `SIGNED`
- **THEN** the first contract is `SIGNED`

#### Scenario: The second one is refused

- **WHEN** after that the admin moves the second contract to `SIGNED`
- **THEN** the system returns HTTP 409 with the message resolved from `contract.item.slot_conflict`
- **AND** the second contract is still `AWAITING_SIGNATURES`

#### Scenario: Two simultaneous signatures

- **WHEN** both contracts are moved to `SIGNED` at the same time
- **THEN** exactly one succeeds and the other returns HTTP 409
