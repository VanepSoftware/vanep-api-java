## ADDED Requirements

### Requirement: Administrators search users without exposing personal data in the URL

`POST /api/users/search` MUST require the `list_users` permission and take `page`, `size`, and optional `q`, `type` and `accountStatus` in the request body. It MUST return a page of users, newest first, whose rows carry `token`, `name`, `email`, `type`, `accountStatus` and `createdAt`, and MUST NOT carry the CPF or the phone. Accounts of type `ADMIN` MUST NOT be returned, even when `type` is `ADMIN`.

#### Scenario: Search by part of the name or e-mail

- **WHEN** an administrator searches with `q` equal to a part of a user's name or e-mail, in any letter case
- **THEN** the page contains that user and every other user matching it

#### Scenario: Search by CPF

- **WHEN** `q` is a whole CPF, with or without punctuation
- **THEN** the page contains the user with that CPF
- **AND** a partial CPF matches no document

#### Scenario: Wildcard characters are literal

- **WHEN** `q` is `%` or `_`
- **THEN** only users whose name or e-mail contains that character are returned

#### Scenario: Filter by type

- **WHEN** `type` is `DRIVER`
- **THEN** only drivers are returned

#### Scenario: The query never travels in the URL

- **WHEN** `GET /api/users/search` is requested
- **THEN** no search is performed

#### Scenario: Invalid pagination

- **WHEN** `page` is negative, or `size` is below 1 or above 100, or either is missing
- **THEN** the response is 400 with `code` `validation.failed` and the field error `user.search.page.*` or `user.search.size.*`

#### Scenario: Text over the limit

- **WHEN** `q` has more than 200 characters
- **THEN** the response is 400 with the field error `user.search.query.too_long`

#### Scenario: Account status is not available yet

- **WHEN** `accountStatus` is present
- **THEN** the response is 400 with the field error `user.search.account_status.unavailable`
- **AND** rows carry `accountStatus` as `null`

#### Scenario: Deleted accounts are hidden

- **WHEN** a user's account is soft-deleted
- **THEN** the user is absent from the search

#### Scenario: Missing permission

- **WHEN** the caller lacks `list_users`
- **THEN** the response is 403, and 401 without a session

### Requirement: Administrators open a user's registration and links

`GET /api/users/{token}` MUST require the `show_user` permission and return the row fields plus `phone`, `document`, `birthDate` and `links`. `links` MUST list the people the user is tied to, each with `token` (the other person's `users` token), `name`, `type` and `status` (`PENDING`, `ACTIVE`, `INACTIVE` or `BLOCKED`).

#### Scenario: Client

- **WHEN** the user is a client linked to a driver
- **THEN** `links` contains that driver with the link status

#### Scenario: Driver

- **WHEN** the user is a driver with clients and assistants
- **THEN** `links` contains each client with the link status and each assistant with the assistant status

#### Scenario: Assistant

- **WHEN** the user is an assistant linked to a driver
- **THEN** `links` contains that driver as `ACTIVE`

#### Scenario: No links

- **WHEN** the user has no link
- **THEN** `links` is `[]`

#### Scenario: Unknown, administrator or deleted account

- **WHEN** the token does not exist, belongs to an `ADMIN`, or belongs to a deleted account
- **THEN** the response is 404 with `code` `user.account.not_found`

#### Scenario: Missing permission

- **WHEN** the caller lacks `show_user`
- **THEN** the response is 403, and 401 without a session

### Requirement: Only the administrator bundle receives the lookup permissions

`list_users` and `show_user` MUST be part of `PermissionEnum`, so the seeder syncs them into the `ADMIN` bundle, and a Flyway migration MUST append them to the `ADMIN` bundle idempotently. No other bundle receives them.

#### Scenario: Migration is idempotent

- **WHEN** the migration runs on a bundle that already has the permissions
- **THEN** the bundle is unchanged
