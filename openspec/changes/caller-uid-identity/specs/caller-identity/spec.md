## Purpose

Every authenticated route identifies the Vanep user from the access token's `uid` claim (the immutable `users.token`), never from `sub` (the e-mail used at login), so a route keeps serving the same person after an e-mail change and never serves another account that later took the old e-mail.

## ADDED Requirements

### Requirement: Routes resolve the caller by the token's uid

Every route outside the authorization server that needs the calling Vanep user MUST resolve it from the access token's `uid` claim (`SecurityHelper.requireCallerUid`) and look the user up by `users.token` (`UserService.requireByToken` or `requireByTokenAndType`). No such route MUST read `sub` (`jwt.getSubject()`) or look the caller up by e-mail.

This covers at least:

- `POST /api/driver-cnhs` and `GET /api/driver-cnhs` (`DriverCnhController`);
- `POST /api/vehicles` and `GET /api/vehicles` (`VehicleController`);
- the driver's assistant routes in `AssistantController`: create and cancel an invite, list the driver's assistants, pause, resume and revoke an assistant;
- `POST /api/client-ratings` (`ClientRatingController`);
- `POST /api/driver-ratings` and the driver's rating status for the caller (`DriverRatingController`);
- every dependent route (`DependentController` and `DependentService`), including the admin check.

A token without `uid` MUST be rejected without changing state: with HTTP 401 `auth.unauthenticated` when the controller reads the caller directly, or with HTTP 403 when an ownership `@PreAuthorize` check denies access before the controller runs (cancel invite, pause, resume and revoke assistant). A `uid` that matches no active user MUST be answered with HTTP 404 `user.account.not_found`, as the e-mail lookup did.

`SecurityHelper` MUST NOT offer a way to read the caller from `sub`.

#### Scenario: A driver whose e-mail changed still creates a van

- **GIVEN** a driver whose current e-mail is `new@vanep.com`
- **WHEN** they call `POST /api/vehicles` with a valid body and a token whose `uid` is their `users.token` and whose `sub` is `old@vanep.com`
- **THEN** the response is HTTP 201 and the van belongs to that driver

#### Scenario: A driver whose e-mail changed still lists their CNHs, vans and assistants

- **GIVEN** a driver whose token has their `uid` and a `sub` different from their current e-mail
- **WHEN** they call `GET /api/driver-cnhs`, `GET /api/vehicles` and the assistant list
- **THEN** each response is HTTP 200 with that driver's own records

#### Scenario: The old e-mail now belongs to another account

- **GIVEN** a driver A with a token whose `sub` is `old@vanep.com`, and a driver B whose current e-mail is `old@vanep.com`
- **WHEN** A calls `POST /api/vehicles` with that token
- **THEN** the van is created for A, and B's vans are unchanged

#### Scenario: A client whose e-mail changed still manages dependents and ratings

- **GIVEN** a client whose token has their `uid` and a `sub` different from their current e-mail
- **WHEN** they list, create, update, delete and restore their dependents, and rate a linked driver
- **THEN** each request succeeds on that client's own records

#### Scenario: A driver whose e-mail changed still rates a client

- **GIVEN** a driver whose token has their `uid` and a `sub` different from their current e-mail
- **WHEN** they call `POST /api/client-ratings` for a linked client
- **THEN** the response is HTTP 201 and the rating's author is that driver

#### Scenario: A token without uid is rejected

- **WHEN** a route that reads the caller directly is called with a token that has a `sub` but no `uid`
- **THEN** the response is HTTP 401 with `code = auth.unauthenticated` and nothing changes

#### Scenario: A token without uid is denied by ownership-guarded assistant routes

- **WHEN** cancel invite, pause, resume or revoke assistant is called with a token that has a `sub` and the permission but no `uid`
- **THEN** the response is HTTP 403 and nothing changes

#### Scenario: A uid of a removed account is not found

- **WHEN** any of the routes above is called with a token whose `uid` matches no active user
- **THEN** the response is HTTP 404 with `code = user.account.not_found` and nothing changes
