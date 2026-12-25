## Purpose

Moderation is reversible and accountable: an admin suspends a driver, a client or an assistant with a reason, and lifts it the same way, and every step records who did it and when. It replaces the profile `DELETE`, which erased the profile without a reason, without checking anything that depended on it, and left the person logged in.

## ADDED Requirements

### Requirement: An admin suspends an account with a reason

`POST /api/users/{token}/suspension`, for callers with `suspend_user`, MUST suspend the user of that token. The body MUST have `reasonCode` (`FRAUD`, `DOCUMENT_EXPIRED`, `COMPLAINT`, `POLICY_VIOLATION` or `OTHER`) and `reason` (1 to 1000 characters, not blank). The suspension MUST record the reason, the admin and the moment, MUST move the account to `SUSPENDED` and MUST answer HTTP 201 with the suspension's `token`, `reasonCode`, `reason`, `suspendedAt` and `suspendedBy` (the admin's user token).

It MUST answer:

- HTTP 409 `account.already_suspended` when the account is `SUSPENDED`;
- HTTP 409 `account.suspension.admin_target` when the user is an admin;
- HTTP 409 `account.closed` when the account is `CLOSING` or `CLOSED`;
- HTTP 404 for an unknown user token;
- HTTP 400 for a missing or blank `reason`, an unknown `reasonCode`, or `LEGACY_DELETE`, which only the migration writes;
- HTTP 403 for anyone without `suspend_user`, including the user themselves.

A rejected request MUST change nothing.

#### Scenario: The admin suspends a driver for fraud

- **WHEN** an admin suspends an active driver with `reasonCode` `FRAUD` and a reason
- **THEN** the API answers 201, the driver's `accountStatus` is `SUSPENDED`, and the history lists the suspension with the admin's token

#### Scenario: Suspending twice

- **WHEN** an admin suspends a driver who is already suspended
- **THEN** the API answers 409 with `code` `account.already_suspended` and the open suspension is unchanged

#### Scenario: A driver cannot suspend anyone

- **WHEN** a driver calls `POST /api/users/{token}/suspension` for a client
- **THEN** the API answers 403

### Requirement: An admin lifts a suspension with a reason

`POST /api/users/{token}/suspension/lift`, for callers with `lift_user_suspension`, MUST close the open suspension with a `reason` (1 to 1000 characters, not blank), the admin and the moment, MUST move the account back to `ACTIVE`, and MUST answer HTTP 200 with the closed suspension. It MUST answer HTTP 409 `account.not_suspended` when the account has no open suspension, and HTTP 409 `account.closed` when it is `CLOSING` or `CLOSED`. A driver whose suspension is lifted MUST return to search only if they are approved and turn their availability on. Lifting MUST NOT reopen anything the suspension blocked.

#### Scenario: The admin reactivates a client

- **WHEN** an admin lifts the suspension of a suspended client with a reason
- **THEN** the client's `accountStatus` is `ACTIVE` and the client can open a service request again

#### Scenario: Lifting an active account

- **WHEN** an admin lifts the suspension of an account with no open suspension
- **THEN** the API answers 409 with `code` `account.not_suspended`

### Requirement: The suspension history is kept

A user MUST have at most one open suspension. Every suspension MUST keep, forever while the account exists and for the retention period afterwards, its reason code, reason, admin and moment, plus the lift reason, admin and moment once lifted. `GET /api/users/{token}/suspensions`, for callers with `show_user_suspension`, MUST list them newest first. A suspension MUST never be edited or deleted by any route.

#### Scenario: Two suspensions in the history

- **WHEN** a driver is suspended, reactivated and suspended again
- **THEN** the history lists two suspensions, the newest open and the oldest with its lift reason and admin

### Requirement: The admin sees the impact before suspending

`GET /api/users/{token}/suspension/impact`, for callers with `suspend_user`, MUST list what the suspension would affect without changing anything:

- for a driver, the contracts in progress (`AWAITING_SIGNATURES`, `SIGNED`, `ACTIVE`, `SUSPENDED`) with the client's name and token, the `SENT` proposals and the linked assistants;
- for a client, the contracts in progress with the driver's name and token, and the open service requests;
- for an assistant, the driver they are linked to.

#### Scenario: The impact of suspending a driver with two families

- **WHEN** an admin reads the impact for a driver with two `ACTIVE` contracts
- **THEN** the answer lists both contracts with each client's name and token, and nothing changes

### Requirement: A suspended driver is out of the market

While a driver is `SUSPENDED`:

- the driver MUST NOT appear in `GET /api/drivers/search` nor in `GET /api/drivers/recommended`;
- their public profile, photo and vehicles MUST NOT be reachable by other users;
- a client MUST NOT open a service request to them (HTTP 404, the same as an unknown driver);
- a client accepting one of their `SENT` proposals MUST receive HTTP 409 `proposal.accept.driver_suspended`, with the proposal still `SENT`;
- their contracts MUST keep their status. The suspension MUST NOT end, suspend nor cancel a contract.

#### Scenario: The family tries to accept a proposal of a suspended driver

- **WHEN** a client accepts a `SENT` proposal from a driver who was suspended after sending it
- **THEN** the API answers 409 with `code` `proposal.accept.driver_suspended`, no contract is created and the proposal stays `SENT`

#### Scenario: The contract survives the suspension

- **WHEN** an admin suspends a driver who has an `ACTIVE` contract
- **THEN** the contract is still `ACTIVE`

### Requirement: A suspended client cannot negotiate

While a client is `SUSPENDED`, a driver answering one of their open service requests with a proposal MUST receive HTTP 409 `service_request.client_suspended`, and nothing changes. The client's own writes MUST be blocked by the account status.

#### Scenario: A driver answers a suspended client

- **WHEN** a driver sends a proposal to an open service request of a suspended client
- **THEN** the API answers 409 with `code` `service_request.client_suspended` and no proposal is created

### Requirement: The holder and the affected families are told

Suspending MUST notify the holder by push (`ACCOUNT_SUSPENDED`) and by e-mail, with the reason. Lifting MUST notify the holder by push (`ACCOUNT_REACTIVATED`) and by e-mail. Suspending a driver MUST notify by push (`DRIVER_SUSPENDED`) each client with a contract in progress with them, once per client, without the reason. Lifting it MUST notify the same clients (`DRIVER_REACTIVATED`). The notices MUST be sent after the commit, and a failure to send them MUST NOT undo the suspension.

#### Scenario: Two contracts with the same family

- **WHEN** an admin suspends a driver who has two contracts in progress with the same client
- **THEN** that client receives one `DRIVER_SUSPENDED` push

### Requirement: The admin lists accounts by status

`GET /api/drivers` and `GET /api/clients` MUST answer on each item `accountStatus`, plus `closureRequestedAt` and `closureEffectiveAt` when the account is `CLOSING` (both `null` otherwise). They MUST accept the filter `accountStatus`. An unknown value MUST answer HTTP 400. A `CLOSED` item MUST show the anonymized display name.

#### Scenario: Only the suspended drivers

- **WHEN** an admin calls `GET /api/drivers?accountStatus=SUSPENDED`
- **THEN** only suspended drivers are listed

### Requirement: No route deletes a profile

`DELETE /api/drivers/{token}`, `DELETE /api/clients/{token}` and `POST /api/drivers/{token}/restore` MUST NOT exist. The permissions `delete_driver`, `restore_driver` and `delete_client` MUST NOT exist. `PATCH /api/clients/{token}` MUST NOT accept `active`: a body with `active` MUST answer HTTP 400 and change nothing.

#### Scenario: The old delete route

- **WHEN** an admin calls `DELETE /api/drivers/{token}`
- **THEN** the API does not delete nor soft-delete the driver

#### Scenario: Toggling active by PATCH

- **WHEN** an admin sends `PATCH /api/clients/{token}` with `{"active": false}`
- **THEN** the API answers 400 and the client's `accountStatus` is unchanged

### Requirement: Profiles deleted by the old route become suspensions

Every driver or client soft-deleted before this change MUST become live again, and its user MUST be `SUSPENDED` with `reasonCode` `LEGACY_DELETE`, authored by the system and dated at the old `deleted_at`. No legacy profile MUST be anonymized by the retention job unless its holder requests closure. A link, contract or assistant pointing to such a driver or client MUST be readable after the migration. If the user already has another live profile of the same kind, the legacy one MUST stay soft-deleted and be listed in the migration log for the admin.

#### Scenario: The family's contract with a deleted driver

- **WHEN** a driver soft-deleted before this change has an `ENDED` contract and the client lists their contracts
- **THEN** the list answers 200 with that contract and the driver's name

#### Scenario: The legacy profile stays out of search

- **WHEN** a driver soft-deleted before this change is converted by the migration
- **THEN** the driver is `SUSPENDED` with `reasonCode` `LEGACY_DELETE` and does not appear in search
