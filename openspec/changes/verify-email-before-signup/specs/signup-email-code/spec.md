## ADDED Requirements

### Requirement: Send a sign-up code before the account exists
The system SHALL expose the public route `POST /api/auth/signup/email-code`, taking `email`, `document` and an optional `phone`. When none of them belongs to an account, the system MUST store a new 6-digit code for the e-mail, invalidate the previous unused one, send the code by e-mail without any link, and answer `200` with `expiresInSeconds` and `resendInSeconds`. It MUST NOT create an account. The code MUST NOT be stored in plaintext.

#### Scenario: Free e-mail
- **WHEN** a valid request is posted for data that no account uses
- **THEN** the answer is `200`, one e-mail with the code is sent and no user exists

#### Scenario: Data already taken
- **WHEN** the e-mail, the CPF or the phone belongs to an account
- **THEN** the answer is `409` listing every taken field and no e-mail is sent

#### Scenario: New code replaces the previous one
- **WHEN** code A is sent and, after the cooldown, code B is sent to the same e-mail
- **THEN** signing up with code A fails with `auth.error.invalid_code`

### Requirement: Sending is limited and says when to try again
The system SHALL refuse a send within the cooldown (60 seconds) with `429 auth.signup.code.cooldown`, and beyond the daily cap (10 in 24 hours) with `429 auth.signup.code.daily_limit`, both per e-mail regardless of case and with `retryAfter`. It SHALL refuse sends beyond the configured cap per client address with `429 request.rate_limited`. A refused send MUST keep the last code valid.

#### Scenario: Second request within the cooldown
- **WHEN** a code is requested again 10 seconds later for the same e-mail with a different case
- **THEN** the answer is `auth.signup.code.cooldown`, no e-mail is sent and the first code still works

#### Scenario: Requests at the same moment
- **WHEN** several requests for the same e-mail arrive together
- **THEN** one e-mail is sent and the others get `auth.signup.code.cooldown`

#### Scenario: Daily cap
- **WHEN** ten codes were sent in the last 24 hours and another is requested
- **THEN** the answer is `auth.signup.code.daily_limit` and `retryAfter` is 24 hours after the oldest of them

### Requirement: Password sign-up requires the code
`POST /api/auth/signup/client`, `/driver` and `/assistant` SHALL require `code`. With the active code of that e-mail, the system MUST create the account already verified with its role record, consume the code and answer `201` with `emailVerified=true`, all in one transaction. A wrong, expired, replaced, used or exhausted code MUST get `400 auth.error.invalid_code` and create nothing. No verification e-mail is sent.

#### Scenario: Correct code
- **WHEN** a valid sign-up is posted with the active code
- **THEN** the account exists, is verified, and a password grant returns tokens

#### Scenario: Missing code
- **WHEN** a sign-up is posted without `code`
- **THEN** the answer is `400 validation.failed` with an entry for `code`

#### Scenario: Code of another e-mail
- **WHEN** a sign-up for one e-mail is posted with the code sent to another
- **THEN** the answer is `auth.error.invalid_code` and no account is created

#### Scenario: CPF taken in the meantime
- **WHEN** the CPF was registered after the code was sent
- **THEN** the answer is `409` and the code still works with another CPF

### Requirement: Wrong codes are capped
A wrong submission SHALL be counted even though the request fails. After five, the code MUST stop working, including its correct value.

#### Scenario: Correct code after five wrong ones
- **WHEN** five wrong codes and then the correct one are submitted
- **THEN** the last answer is `auth.error.invalid_code` and no account is created

### Requirement: Old codes are deleted
The expiry sweep SHALL delete codes created more than 24 hours ago, and MUST keep newer ones.

#### Scenario: Sweep
- **WHEN** the sweep runs with one code from 25 hours ago and one from 1 hour ago
- **THEN** only the newer one remains
