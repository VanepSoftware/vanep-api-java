## Purpose

The authorization server builds the user claims of every access token (`uid`, `user_type`, `roles`, `permissions`, `driver_status`, `assistant_status`) from a stable user identifier stored in the authorization, never from the e-mail, so a refresh after an e-mail change keeps the same user and can never issue a token for another account.

## ADDED Requirements

### Requirement: Every login stores the user's token in the authorization principal

Every flow that authenticates a Vanep user and leads to an access token MUST store, in the principal kept in the OAuth2 authorization, the user's `users.token`:

- the mobile password grant and the web form login (`VanepUserDetails`, as today);
- the mobile Google grant;
- the web Google/Apple login (`OidcUser`, as a `uid` claim);
- the web login performed right after completing a sign-up.

The principal's name MAY stay the e-mail (it is the token's `sub`), but MUST NOT be used to find the user.

#### Scenario: The mobile Google grant keeps the user's token

- **WHEN** a registered user signs in with the mobile Google grant
- **THEN** the stored authorization's principal carries that user's `users.token`

#### Scenario: The web Google login keeps the user's token

- **WHEN** a registered user signs in on the web with Google and the web client exchanges the code
- **THEN** the stored authorization's principal carries that user's `users.token`

#### Scenario: The web sign-up login keeps the user's token

- **WHEN** a user completes the web sign-up and the web client exchanges the code
- **THEN** the stored authorization's principal carries that user's `users.token`

### Requirement: Access token claims are resolved by the user's token

The access token customizer MUST find the user by the `users.token` carried by the principal and MUST NOT look the user up by e-mail. The `uid` claim MUST be that `users.token`, and `user_type`, `roles`, `permissions`, `driver_status` and `assistant_status` MUST come from that user as stored at issuance time.

This MUST hold for the first token of a login and for every token issued by the refresh grant.

#### Scenario: Refresh after an e-mail change keeps the same user

- **GIVEN** a user who signed in as `old@vanep.com` and then changed their e-mail to `new@vanep.com`
- **WHEN** the client refreshes the token
- **THEN** the new access token's `uid` is that user's `users.token`, and its `roles` and `permissions` are that user's

#### Scenario: Refresh after the old e-mail was taken never issues the other account

- **GIVEN** a user A who signed in as `old@vanep.com` and then changed their e-mail, and a user B who then signed up with `old@vanep.com`
- **WHEN** A's client refreshes the token
- **THEN** the new access token's `uid` is A's `users.token`, never B's

#### Scenario: Refresh reflects a role change

- **GIVEN** a user whose role's permissions changed after login
- **WHEN** the client refreshes the token
- **THEN** the new access token's `permissions` are the current ones

### Requirement: No access token is issued without a resolved user

When the principal carries no `users.token`, or the token matches no active user, the authorization server MUST refuse to issue the access token with the OAuth2 error `invalid_grant` (HTTP 400), on any grant including the refresh grant. It MUST NOT issue a token without the user claims.

#### Scenario: Refresh of a removed account is refused

- **GIVEN** a user who signed in and whose account was then removed
- **WHEN** the client refreshes the token
- **THEN** the response is HTTP 400 with `error = invalid_grant` and no access token

#### Scenario: Refresh of an authorization without the user's token is refused

- **GIVEN** a stored authorization whose principal carries only an e-mail
- **WHEN** the client refreshes with it
- **THEN** the response is HTTP 400 with `error = invalid_grant`, and the client must sign in again
