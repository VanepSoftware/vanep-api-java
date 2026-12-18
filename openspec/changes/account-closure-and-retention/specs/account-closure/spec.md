## Purpose

The holder of an account closes it themselves (LGPD art. 18, VI), as a person and not as a profile: one flow for clients, drivers and assistants. Closing is refused while a contract obliges them, ends right away what has no reason to last, keeps what has a legal basis, and leaves a withdrawal period before the retention job anonymizes the rest.

## ADDED Requirements

### Requirement: The holder previews the closure

`GET /api/user/me/closure/preview`, for any authenticated client, driver or assistant, MUST answer without changing anything:

- `blockers`: the contracts in progress (`AWAITING_SIGNATURES`, `SIGNED`, `ACTIVE`, `SUSPENDED`) where the user is a party, each with `type` `CONTRACT`, the contract `token`, its `status` and the other party's name;
- `effects`: how many service requests, proposals, links without contract, vehicles, pending invites and linked assistants the closure would end;
- `gracePeriodDays`: the withdrawal period.

An admin MUST receive HTTP 403.

#### Scenario: A driver with an active contract

- **WHEN** a driver with one `ACTIVE` contract and one `SENT` proposal calls the preview
- **THEN** `blockers` lists the contract and `effects` counts one proposal, and nothing changes

### Requirement: The closure is confirmed by a code sent by e-mail

`POST /api/user/me/closure/code` MUST send a 6-digit code to the user's e-mail, valid for 15 minutes, with purpose `ACCOUNT_CLOSURE`. It MUST answer HTTP 202 and follow the same issue policy and rate limits as the other e-mail codes. A new code MUST invalidate the previous one. The code MUST work for accounts without a password (Google only).

#### Scenario: A Google account asks for the code

- **WHEN** a client who signed up with Google and has no password asks for the closure code
- **THEN** the API answers 202 and an e-mail with the code is queued

### Requirement: The holder requests closure

`POST /api/user/me/closure` with `code` MUST, when the code is valid, unused and not expired, and nothing blocks:

- record the closure request with the moment of the request and its effective date (the request plus the withdrawal period);
- move the account to `CLOSING`;
- end what is ephemeral for that profile;
- answer HTTP 202 with `requestedAt` and `effectiveAt`.

All of this MUST happen in one transaction. It MUST answer:

- HTTP 409 `account.closure.blocked`, with `blockers` as in the preview, when a contract in progress exists;
- HTTP 400 `account.closure.invalid_code` for a wrong, used or expired code;
- HTTP 409 `account.closure_pending` when the account is already `CLOSING`.

A rejected request MUST change nothing, and MUST NOT consume a valid code.

#### Scenario: A client with no contract closes the account

- **WHEN** a client with no contract in progress sends a valid code
- **THEN** the API answers 202 with `effectiveAt` 30 days after `requestedAt`, and the account is `CLOSING`

#### Scenario: Blocked by a signed contract

- **WHEN** a client with a `SIGNED` contract sends a valid code
- **THEN** the API answers 409 with `code` `account.closure.blocked` and the contract in `blockers`, the account is still `ACTIVE`, and the code is still valid

#### Scenario: Repeated request

- **WHEN** a client whose account is `CLOSING` sends `POST /api/user/me/closure` again
- **THEN** the API answers 409 with `code` `account.closure_pending` and the dates do not change

### Requirement: The closure ends what is ephemeral

Requesting closure MUST, in the same transaction:

- **for every profile:**
  - delete every OAuth2 authorization (sessions and refresh tokens) of the user;
  - delete their push device tokens and their pending e-mail codes;
- **for a client:**
  - withdraw every open service request (`OPEN`, `ANSWERED` → `WITHDRAWN`), which withdraws its proposals as the existing withdrawal does;
  - move every link without a contract in progress to `INACTIVE`;
- **for a driver:**
  - withdraw every `SENT` proposal;
  - decline every open service request addressed to them;
  - move every link without a contract in progress to `INACTIVE`;
  - turn their availability off and deactivate their vehicles;
  - cancel their pending assistant invites;
  - revoke every linked assistant;
- **for an assistant:**
  - revoke their link with the driver, as `POST /api/assistants/me/revoke` does.

Nothing the closure ended MUST come back if the holder cancels.

#### Scenario: The driver's open negotiations end

- **WHEN** a driver with one `SENT` proposal and one `OPEN` service request addressed to them requests closure
- **THEN** the proposal is `WITHDRAWN`, the service request is `DECLINED` and the driver is out of search

#### Scenario: Sessions are gone

- **WHEN** a client requests closure and then uses their refresh token
- **THEN** `/oauth2/token` issues no token

### Requirement: Closing a driver's account releases their assistants

Requesting a driver's closure MUST revoke every assistant linked to them (`ACTIVE` or paused) and cancel every pending invite. Each revoked assistant MUST be notified by push (`ASSISTANT_LINK_ENDED`), saying that the driver closed their account. The assistants' own accounts MUST stay `ACTIVE`.

#### Scenario: A driver with two assistants

- **WHEN** a driver with two active assistants requests closure
- **THEN** both assistants are no longer linked, each receives one `ASSISTANT_LINK_ENDED` push, and both can still log in

### Requirement: Closing an assistant's account ends the link

Requesting an assistant's closure MUST revoke their link with the driver and MUST notify the driver by push (`ASSISTANT_LINK_ENDED`), saying that the assistant closed their account. What the assistant recorded on trips MUST be kept.

#### Scenario: The driver is told

- **WHEN** an active assistant requests closure
- **THEN** the driver receives one `ASSISTANT_LINK_ENDED` push and the assistant no longer appears in `GET /api/assistants`

### Requirement: The holder is told by e-mail

Requesting closure MUST queue an e-mail to the holder with the effective date and how to cancel. Cancelling MUST queue an e-mail confirming the cancellation. The e-mails MUST be sent after the commit.

#### Scenario: The confirmation e-mail

- **WHEN** a client requests closure
- **THEN** an e-mail job with the effective date is queued once

### Requirement: The holder sees and cancels the closure within the withdrawal period

`GET /api/user/me/closure` MUST answer the pending closure (`requestedAt`, `effectiveAt`) or HTTP 404 `account.closure.not_pending`. `DELETE /api/user/me/closure` MUST, before `effectiveAt`, cancel the closure and record the moment, move the account back to the status it had before the request, and answer HTTP 204. After `effectiveAt`, or without a pending closure, it MUST answer HTTP 409 `account.closure.not_pending`. The withdrawal period MUST be configurable and default to 30 days.

#### Scenario: Cancel on day 10

- **WHEN** a client cancels 10 days after requesting closure
- **THEN** the API answers 204, the account is `ACTIVE`, and the closure record has the cancellation moment

#### Scenario: Cancel after the period

- **WHEN** a client calls `DELETE /api/user/me/closure` after `effectiveAt` and before the job runs
- **THEN** the API answers 409 with `code` `account.closure.not_pending`

### Requirement: The same person cannot sign up again during the withdrawal period

During the withdrawal period, a sign-up (any route, including Google) with the CPF or the e-mail of a `CLOSING` account MUST be refused with HTTP 409 and `code` `signup.account_closure_pending`, listed among the duplicated fields as the duplicate check already does. After the account is anonymized, the same CPF and e-mail MUST be accepted as a new account.

#### Scenario: Signing up again on day 5

- **WHEN** someone signs up with the CPF of an account requested for closure 5 days before
- **THEN** the API answers 409 with `code` `signup.account_closure_pending`

#### Scenario: Signing up after anonymization

- **WHEN** someone signs up with the CPF of an account that was anonymized
- **THEN** a new account is created and the anonymized one is untouched
