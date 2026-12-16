## Purpose

A client cannot ask another driver for a weekday and leg that a dependent already has under contract. The app locks those slots before the request is built, from the contracted slots the readiness check returns, and the send refuses whatever gets through, so a negotiation that can never close never starts.

## ADDED Requirements

### Requirement: Sending a request for a contracted slot is refused

`POST /api/clients/me/service-requests` MUST answer 422 with code `service_request.item.slot_taken` when any requested dependent already has one of the requested (weekday, leg) pairs in a contract that is `SIGNED`, `ACTIVE` or `SUSPENDED` and whose `endsOn` is on or after the request's `desiredStartDate`. A day that asks for the outbound leg MUST be checked against the outbound slot, and a day that asks for the return leg against the return slot. The body MUST carry `takenSlots`, a list with the `dependentToken`, `weekday` and `leg` of every taken pair. Nothing MUST be stored: no request, no link and no conversation. Contracts `AWAITING_SIGNATURES` MUST NOT block the request.

#### Scenario: The outbound leg is already contracted

- **WHEN** Pedro has a `SIGNED` contract for Monday outbound until 2027-12-15, and the client asks another driver for Pedro on Monday with outbound and return, starting 2027-03-01
- **THEN** the API answers 422 `service_request.item.slot_taken`
- **AND** `takenSlots` holds Pedro's token, `MONDAY` and `OUTBOUND`
- **AND** no request, link or conversation was created

#### Scenario: Only the free leg is asked

- **WHEN** the same client asks another driver for Pedro on Monday with only the return leg
- **THEN** the request is sent

#### Scenario: The contract ends before the desired start

- **WHEN** Pedro's contract ends on 2027-12-15 and the request asks to start on 2028-02-01
- **THEN** the request is sent

#### Scenario: A contract awaiting signatures does not block

- **WHEN** Pedro's only contract for Monday outbound is `AWAITING_SIGNATURES`
- **THEN** the request is sent

#### Scenario: Siblings in one request

- **WHEN** a request has Pedro and Ana, and only Ana's Tuesday return is taken
- **THEN** the API answers 422, and `takenSlots` lists only Ana's Tuesday return

### Requirement: The readiness check lists the contracted slots

`GET /api/clients/me/contract-readiness` MUST return `contractedSlots`, a list with the `dependentToken`, `weekday`, `leg` and `endsOn` of every (weekday, leg) that a requested dependent has in a contract that is `SIGNED`, `ACTIVE` or `SUSPENDED` and whose `endsOn` is today or later in the service time zone. Contracts `AWAITING_SIGNATURES` MUST NOT be listed. The slots of all requested dependents MUST be read in one query. Without `dependentTokens`, the list MUST be empty. The list MUST NOT change `ready` or `missing`.

#### Scenario: A dependent with a contracted outbound leg

- **WHEN** Pedro has a `SIGNED` contract with João Pedro Lima for Monday outbound until 2027-12-17, and the client checks readiness for Pedro and Laura
- **THEN** `contractedSlots` holds Pedro's token, `MONDAY`, `OUTBOUND` and `2027-12-17`
- **AND** nothing is listed for Laura

#### Scenario: A contract awaiting signatures is not listed

- **WHEN** Pedro's only contract is `AWAITING_SIGNATURES`
- **THEN** `contractedSlots` is empty

#### Scenario: An ended contract is not listed

- **WHEN** Pedro's only contract is `ENDED`
- **THEN** `contractedSlots` is empty

#### Scenario: No dependents requested

- **WHEN** the client checks readiness without `dependentTokens`
- **THEN** `contractedSlots` is empty
