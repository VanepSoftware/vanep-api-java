## Purpose

A person's standing in Vanep lives on the user, not on the profile: one status that every API request, the login and the user's own view agree on. Suspension (moderation), closure (the holder's request, within the withdrawal period) and anonymization (after it) are states of that one value, so no feature has to know how each of them is recorded.

## ADDED Requirements

### Requirement: Every user has one account status

Every user MUST have exactly one account status: `ACTIVE`, `SUSPENDED`, `CLOSING` or `CLOSED`. A new user MUST start `ACTIVE`. The status MUST change only through the suspension, the closure and the retention job of this change:

- `ACTIVE` → `SUSPENDED` (an admin suspends) and back (an admin lifts it);
- `ACTIVE` or `SUSPENDED` → `CLOSING` (the holder requests closure);
- `CLOSING` → the status it had before (the holder cancels within the withdrawal period);
- `CLOSING` → `CLOSED` (the retention job anonymizes the account).

`CLOSED` MUST be final. An admin user MUST always be `ACTIVE`.

#### Scenario: A new account is active

- **WHEN** a client, a driver or an assistant signs up
- **THEN** `GET /api/user/me` answers `accountStatus` `ACTIVE`

#### Scenario: Cancelling the closure of a suspended account keeps it suspended

- **WHEN** a suspended driver requests closure and cancels it within the withdrawal period
- **THEN** the account status is `SUSPENDED` again and the open suspension is unchanged

### Requirement: A suspended account can only read

For a `SUSPENDED` user, every request under `/api/**` with a method other than `GET`, `HEAD` or `OPTIONS` MUST answer HTTP 403 with `code` `account.suspended` and change nothing. The only exceptions MUST be the closure routes under `/api/user/me/closure` and unregistering a push device. `GET` requests MUST keep their usual authorization.

#### Scenario: A suspended client cannot open a service request

- **WHEN** a suspended client sends `POST` to create a service request
- **THEN** the API answers 403 with `code` `account.suspended` and no service request is created

#### Scenario: A suspended driver can still read their own profile

- **WHEN** a suspended driver calls `GET /api/drivers/me`
- **THEN** the API answers 200

#### Scenario: A suspended user can request closure

- **WHEN** a suspended client calls `POST /api/user/me/closure/code`
- **THEN** the API does not answer `account.suspended`

### Requirement: An account in closure only reaches its profile and the closure routes

For a `CLOSING` user, every request under `/api/**` MUST answer HTTP 403 with `code` `account.closure_pending` and change nothing. The only exceptions MUST be `GET /api/user/me`, the routes under `/api/user/me/closure`, and unregistering a push device. The login MUST still work during the withdrawal period, so that the holder can cancel.

#### Scenario: A client in closure cannot list drivers

- **WHEN** a client whose account is `CLOSING` calls `GET /api/drivers/search`
- **THEN** the API answers 403 with `code` `account.closure_pending`

#### Scenario: A client in closure logs in to cancel

- **WHEN** a client whose account is `CLOSING` logs in through the mobile password grant and calls `DELETE /api/user/me/closure`
- **THEN** the login issues tokens and the cancellation answers 204

### Requirement: A closed account cannot log in

A `CLOSED` user MUST NOT obtain tokens through any grant (password, Google, refresh token) nor through the web login. Its access tokens still within their lifetime MUST be rejected on `/api/**` with HTTP 401 and `code` `auth.unauthenticated`.

#### Scenario: Refresh after anonymization

- **WHEN** a refresh token issued before the account was anonymized is used at `/oauth2/token`
- **THEN** no token is issued

### Requirement: The status is enforced on every request with a fresh value

The status check MUST read a value no older than the last status change: a change MUST take effect on the next request of that user, not when the access token expires. Reading the status MUST NOT add more than one query per request. When the cache is unavailable, the status MUST be read from the database instead of letting the request through.

#### Scenario: Suspension applies to a token issued before it

- **WHEN** an admin suspends a driver who holds an access token issued a minute before, and the driver uses that token to update their availability
- **THEN** the API answers 403 with `code` `account.suspended`

#### Scenario: Redis is down

- **WHEN** the cache is unavailable and a suspended client sends a `POST`
- **THEN** the API still answers 403 with `code` `account.suspended`

### Requirement: The user sees their own status

`GET /api/user/me` MUST answer `accountStatus`. It MUST also answer:

- `suspension`, with `reasonCode`, `reason` and `suspendedAt`, when the account is `SUSPENDED`, and `null` otherwise;
- `closure`, with `requestedAt` and `effectiveAt`, when the account is `CLOSING`, and `null` otherwise.

It MUST NOT reveal which admin suspended the account.

#### Scenario: A suspended driver reads the reason

- **WHEN** a driver suspended with `reasonCode` `COMPLAINT` calls `GET /api/user/me`
- **THEN** the answer has `accountStatus` `SUSPENDED`, `suspension.reasonCode` `COMPLAINT`, the reason text and `suspendedAt`, and no admin identifier
