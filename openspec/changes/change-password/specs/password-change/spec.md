## ADDED Requirements

### Requirement: Change the password while signed in
The system SHALL expose `POST /api/user/me/password` to any signed-in user, taking `currentPassword` and `newPassword`. When the current password matches, it MUST store the new one and answer `204`. The new password MUST have at least 8 characters, one uppercase letter and one special character.

#### Scenario: Right current password
- **WHEN** the caller sends the right current password and a valid new one
- **THEN** the answer is `204`, the new password signs in and the old one does not

#### Scenario: Wrong current password
- **WHEN** the current password does not match
- **THEN** the answer is `400 auth.password.current.incorrect` with `field` `currentPassword`, and nothing changes

#### Scenario: Account without a password
- **WHEN** the caller only signs in with Google
- **THEN** the answer is `409 auth.password.not_set`

### Requirement: Wrong attempts are limited
The system SHALL refuse further changes with `429 auth.password.change.locked` after the configured number of wrong attempts, even with the right password. The limit MUST be per account and MUST NOT block signing in. The route MUST also follow the per-address request limit of the other password routes.

#### Scenario: Too many wrong attempts
- **WHEN** the current password was wrong 5 times and the right one is sent
- **THEN** the answer is `429 auth.password.change.locked`, the password is kept and the login still works

### Requirement: Other sessions end and the owner is told
After a change, the system SHALL delete every stored authorization of the account except the one of the calling access token, and SHALL e-mail the account owner. Sessions opened before an e-mail change MUST also end.

#### Scenario: Another device
- **WHEN** the password is changed on one device
- **THEN** the other device can no longer refresh its login and the first one can

### Requirement: The profile tells whether there is a password
`GET /api/user/me` SHALL return `hasPassword`.

#### Scenario: Google-only account
- **WHEN** the account has no password
- **THEN** `hasPassword` is `false`
