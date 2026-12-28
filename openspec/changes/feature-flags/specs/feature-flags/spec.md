## ADDED Requirements

### Requirement: Every feature flag is off by default

A flag MUST be off until an administrator turns it on. A flag without stored state MUST be off.

#### Scenario: A flag that was never configured

- **WHEN** an authenticated user requests `GET /api/feature-flags`
- **THEN** the flag is `false`

### Requirement: Clients read the flags resolved for the caller

`GET /api/feature-flags` MUST require authentication and return `flags`, a map from every flag name to whether it is on for the caller.

#### Scenario: Rollout to a list of users

- **WHEN** a flag is on for a list of users
- **THEN** it is `true` only for the users in that list

#### Scenario: Gradual rollout

- **WHEN** a flag is on for a percentage of users
- **THEN** the same user always gets the same answer while the percentage does not change

### Requirement: Administrators change the flags at runtime

`GET /api/feature-flags/settings` MUST require `list_feature_flags`, and `PUT /api/feature-flags/settings/{name}` MUST require `update_feature_flag`. The body takes `enabled` and, optionally, either `percentage` (1 to 100) or `userTokens` (1 to 100). An empty `userTokens` or an unknown field MUST be rejected, so a mistake never turns the flag on for everyone.

#### Scenario: Unknown flag

- **WHEN** the name is not a declared flag
- **THEN** the response is `404` with `code` `feature_flag.not_found`

#### Scenario: Two rollouts at once

- **WHEN** both `percentage` and `userTokens` are sent
- **THEN** the response is `400` with `code` `feature_flag.rollout.conflict`

#### Scenario: Misspelled rollout field

- **WHEN** the body has a field that does not exist, such as `percentge`
- **THEN** the response is `400` and the flag does not change

### Requirement: The API enforces a disabled feature

An endpoint behind a flag that is off for the caller MUST answer `404` with `code` `feature_flag.disabled`.

#### Scenario: Calling a disabled feature

- **WHEN** the caller requests an endpoint whose flag is off
- **THEN** the response is `404` with `code` `feature_flag.disabled`
