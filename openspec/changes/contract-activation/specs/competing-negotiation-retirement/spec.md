## Purpose

When a contract takes a dependent's slot, the other negotiations for that slot end at once: open requests with other drivers are withdrawn and competing contracts awaiting signatures are cancelled, so no driver keeps working on a family that already closed elsewhere.

## ADDED Requirements

### Requirement: A contract that reaches SIGNED retires its competitors

When a contract reaches `SIGNED`, by the provider's signatures or by an admin, and when a `SIGNED` or `ACTIVE` contract is restored, the system MUST guarantee, in the same commit, that its competitors are retired shortly after. Retiring MUST run apart from the signing transaction, so a failure while retiring never undoes the signature, and it MUST be safe to run more than once. A competitor is a negotiation with another driver that asks for at least one (dependent, weekday, leg) of the contract in an overlapping term:

- an open request (`OPEN` or `ANSWERED`) whose `desiredStartDate` is on or before the contract's `endsOn`;
- a contract `AWAITING_SIGNATURES` whose term overlaps the contract's term.

A negotiation that only shares the dependent, without any common (weekday, leg), MUST NOT be retired.

#### Scenario: The other driver's open request

- **WHEN** the client has requests for Pedro's Monday outbound with drivers João and Carlos, and the contract with João reaches `SIGNED`
- **THEN** Carlos's request becomes `WITHDRAWN` with `withdrawalReason` `CONTRACTED_ELSEWHERE`
- **AND** Carlos's current proposal on it, if any, is closed as `DECLINED`

#### Scenario: Another leg keeps negotiating

- **WHEN** the contract with João covers only Pedro's Monday outbound and Carlos's request asks only for Pedro's Monday return
- **THEN** Carlos's request stays open

#### Scenario: Two siblings, one overlaps

- **WHEN** Carlos's request has Pedro and Ana and only Pedro's slots overlap the contract with João
- **THEN** the whole request is withdrawn

#### Scenario: A request for a later term

- **WHEN** the contract with João ends on 2027-12-15 and Carlos's request asks to start on 2028-02-01
- **THEN** Carlos's request stays open

#### Scenario: Retiring runs twice

- **WHEN** the retirement for the same contract runs again
- **THEN** nothing changes and no notice is sent again

### Requirement: Competing contracts awaiting signatures are cancelled

Retiring MUST cancel every competing contract `AWAITING_SIGNATURES` with `cancelReason` `CONTRACTED_ELSEWHERE`, block its provider document when it was sent, as any other cancellation does, and never touch a competing contract that is no longer `AWAITING_SIGNATURES`.

#### Scenario: Both proposals were accepted

- **WHEN** the client accepted proposals from João and Carlos for Pedro's Monday outbound and the contract with João reaches `SIGNED`
- **THEN** the contract with Carlos becomes `CANCELLED` with `cancelReason` `CONTRACTED_ELSEWHERE`
- **AND** a provider cancellation is enqueued for its document if it was sent

#### Scenario: The competitor was never sent

- **WHEN** the competing contract's document was never sent for signature
- **THEN** the contract is cancelled and no provider cancellation is enqueued

#### Scenario: The competitor finished first

- **WHEN** the competing contract already reached `SIGNED` before the retirement runs
- **THEN** the retirement leaves it unchanged

### Requirement: The withdrawal reason is visible on the request

Both views of a service request (client and driver) MUST expose `withdrawalReason`: `CONTRACTED_ELSEWHERE` for a request withdrawn by the retirement, and `null` for every other request, including one withdrawn by the client.

#### Scenario: The driver reads a retired request

- **WHEN** Carlos reads the withdrawn request
- **THEN** it shows `status` `WITHDRAWN` and `withdrawalReason` `CONTRACTED_ELSEWHERE`, and nothing about João

#### Scenario: The client withdraws by hand

- **WHEN** the client withdraws a request
- **THEN** its `withdrawalReason` is `null`

### Requirement: The client's request list tells what happened to the contract

In the client's view, the current proposal of a request (`currentProposal`) MUST carry `contract`, the contract its acceptance generated: `token`, `status` and `cancelReason`. It is `null` until the proposal is accepted, and always `null` in the driver's view. It is read in the same query as the proposal, with no extra query per request.

The client's own list (`GET /api/clients/me/service-requests`) MUST take an optional `awaitingSignature`. A request awaits signatures when it is `CONVERTED` and its contract is `AWAITING_SIGNATURES`:

- `true` lists only those requests;
- `false` leaves them out;
- absent, the list ignores it.

The conversation filter ignores it.

#### Scenario: Two accepted proposals before any signature

- **WHEN** the client accepted proposals from João and Carlos for Pedro's Monday outbound
- **THEN** `status=CONVERTED&awaitingSignature=true` lists both requests, each with `contract.status` `AWAITING_SIGNATURES`
- **AND** `awaitingSignature=false` lists neither

#### Scenario: One contract is signed

- **WHEN** the contract with João reaches `SIGNED` and the retirement cancels the one with Carlos
- **THEN** `awaitingSignature=false` lists both: João's with `contract.status` `SIGNED` and Carlos's with `contract.status` `CANCELLED` and `contract.cancelReason` `CONTRACTED_ELSEWHERE`
