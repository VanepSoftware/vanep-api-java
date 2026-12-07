## Purpose

Autentique tells Vanep about signatures through webhooks that may arrive twice, out of order or not at all. The endpoint only authenticates, records each event once and hands the work to the queue (S11, S12, S24).

## ADDED Requirements

### Requirement: Only Autentique can call the webhook

`POST /api/webhooks/autentique` MUST be reachable without a user token. When a webhook secret is configured, it MUST accept a request only when the `x-autentique-signature` header equals the HMAC SHA-256 of the raw body with one of the comma-separated secrets in `AUTENTIQUE_WEBHOOK_SECRETS` (one per registered endpoint), compared in constant time. Anything else MUST get 401 and change nothing.

#### Scenario: A forged event

- **WHEN** a webhook secret is configured and a request arrives with a wrong or missing signature header
- **THEN** the response is 401 and no event is recorded nor job enqueued

#### Scenario: A stale app token does not matter

- **WHEN** a valid event arrives with an expired `Authorization` header
- **THEN** it is processed as any other valid event

### Requirement: Without a secret, unsigned events are accepted outside production

When `AUTENTIQUE_WEBHOOK_SECRETS` is empty, which is only allowed outside the `prod` profile, the webhook MUST accept events without the `x-autentique-signature` header. Such events MUST only trigger a reconciliation, which reads the document state from the provider, so a forged event never changes a contract. With the `prod` profile and no secret, every event MUST get 401 and change nothing, even with signing off.

#### Scenario: Production without a secret

- **WHEN** the application runs with the `prod` profile, signing off and no webhook secret, and an event arrives
- **THEN** the response is 401 and no event is recorded nor job enqueued

#### Scenario: Local development on the free plan

- **WHEN** no webhook secret is configured and a `signature.accepted` event arrives without the header
- **THEN** the answer is 200 and the reconciliation of that document is enqueued

#### Scenario: A forged unsigned event

- **WHEN** no webhook secret is configured and a forged event names a contract whose client has not signed
- **THEN** after the reconciliation runs the contract is unchanged

### Requirement: Each event is recorded once and processed asynchronously

For a valid event of type `signature.accepted`, `signature.rejected`, `document.finished` or `signature.delivery_failed`, the system MUST record the provider, event id, event type, provider document id and reception time, enqueue the reconciliation of that document in the same transaction, and answer 200. An event id already recorded MUST be answered 200 without enqueuing anything. The full payload MUST NOT be stored. The answer MUST NOT wait for a reconciliation in progress.

#### Scenario: The same event twice

- **WHEN** the same valid `signature.accepted` event arrives twice
- **THEN** both answers are 200, one event row exists and one reconciliation job was enqueued

#### Scenario: Events out of order

- **WHEN** `document.finished` arrives before the client's `signature.accepted`
- **THEN** after the jobs run the contract is `SIGNED` with both signature times filled

#### Scenario: A failed e-mail delivery

- **WHEN** a valid `signature.delivery_failed` event arrives for a sent contract
- **THEN** the answer is 200 and, after the job runs, the contract document records when the delivery failed

### Requirement: Events that are not ours are ignored

Events of other types, and events whose sandbox flag differs from the configured one, MUST be answered 200 and change nothing.

#### Scenario: A sandbox event in a non-sandbox environment

- **WHEN** sandbox is off and an event for a sandbox document arrives
- **THEN** the answer is 200 and nothing is recorded
