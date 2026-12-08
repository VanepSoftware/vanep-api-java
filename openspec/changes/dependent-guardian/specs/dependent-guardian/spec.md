## ADDED Requirements

### Requirement: Secondary guardian reads a shared dependent

A client with an `ACTIVE` row in `dependent_guardian` for a dependent SHALL read that dependent (`GET /api/dependent/{token}`) and its school days (`GET /api/dependent/{token}/school-days`). The response SHALL carry `guardianAccess` with the owner's name and the permission flags; the owner's response SHALL have `guardianAccess` null.

#### Scenario: Active guardian

- **WHEN** the owner approved the secondary guardian
- **THEN** the guardian reads the dependent with `guardianAccess.ownerName` and the three flags

#### Scenario: Not approved yet

- **WHEN** the guardian row is `INVITED` or `AWAITING_APPROVAL`
- **THEN** the API answers 403 with `dependent.forbidden`

#### Scenario: Removed guardian

- **WHEN** the guardian row was soft deleted
- **THEN** the API answers 403 with `dependent.forbidden`

#### Scenario: Owner deleted the dependent

- **WHEN** the owner deleted the dependent
- **THEN** the guardian gets 404 and cannot restore it (403)

### Requirement: The owner invites one secondary guardian

`POST /api/dependent/{token}/guardian-invite` SHALL create an `INVITED` row with a 12-character code valid for 72 hours and the three permission flags from the body. Only the owner SHALL invite, read (`GET .../guardian`), approve, change permissions or remove. A dependent SHALL have at most one live guardian row; a new invite SHALL answer 409 `dependent_guardian.already_exists` unless the existing row is an expired `INVITED` one, which it replaces.

#### Scenario: Second invite while the first is valid

- **WHEN** the owner invites again before the code expires or after someone accepted
- **THEN** the API answers 409 `dependent_guardian.already_exists`

#### Scenario: Expired invite

- **WHEN** the code expired unused and the owner invites again
- **THEN** a new code is created and the old one answers 404

### Requirement: Another client previews and accepts the code once

`GET /api/guardian-invites/{code}` SHALL return the dependent's name, the owner's first name, the expiry and `possibleDuplicate`, true when the caller has an own dependent with the same name (case-insensitive) and birth date; nothing is merged. `POST /api/guardian-invites/{code}/accept` SHALL set the caller as the guardian with status `AWAITING_APPROVAL` and notify the owner (`GUARDIAN_INVITE_ACCEPTED`). A used code SHALL answer 409 `dependent_guardian.invite.used`, an expired one 422 `dependent_guardian.invite.expired`, the owner's own code 422 `dependent_guardian.invite.own_dependent`.

#### Scenario: Two clients accept at once

- **WHEN** two clients accept the same code concurrently
- **THEN** one gets 204 and the other 409

### Requirement: Approval, permissions, removal and leave notify the other side

Approving (`POST .../guardian/approve`, only from `AWAITING_APPROVAL`) SHALL make the row `ACTIVE` and notify the guardian (`GUARDIAN_APPROVED`). Changing the permissions of an active guardian SHALL notify it (`GUARDIAN_PERMISSIONS_CHANGED`). The owner's `DELETE .../guardian` SHALL cancel, reject or remove, notifying the guardian (`GUARDIAN_REMOVED`) when someone had accepted. The guardian's `DELETE /api/clients/me/shared-dependents/{token}` SHALL end its access and notify the owner (`GUARDIAN_LEFT`). Deleting the dependent SHALL remove its guardian for good.

#### Scenario: Owner deletes and restores the dependent

- **WHEN** the owner deletes a dependent with an active guardian and restores it
- **THEN** the guardian was notified of the removal and has no access after the restore

### Requirement: The guardian writes only what the owner allowed

An active guardian SHALL update the dependent's details and address only with `canEditDetails`, and replace the school days only with `canEditSchoolDays`; otherwise the API answers 403 `dependent_guardian.permission.denied`. The CPF and `isSelf` SHALL stay with the owner (403 `dependent_guardian.owner_only_field`). Delete and restore SHALL stay with the owner whatever the flags. An open contract SHALL lock school and address for the guardian as it does for the owner. A permission change SHALL apply to the guardian's next request.

#### Scenario: Flag off

- **WHEN** an active guardian without `canEditSchoolDays` replaces the school days
- **THEN** the API answers 403 and the school days are unchanged

#### Scenario: Guardian with every flag deletes

- **WHEN** an active guardian with every flag sends DELETE
- **THEN** the API answers 403 and the dependent stays

### Requirement: Read-only contract summary

`GET /api/dependent/{token}/contract` SHALL answer the owner, or an active guardian with `canViewContract`, with the contract in force today for that child: status, driver name, van, dates and only that child's item. Amounts, the client's data and the signed document SHALL stay out. Without the flag the API answers 403; without a contract in force, 404 `dependent.contract.not_found`.

#### Scenario: Contract with two children

- **WHEN** the guardian of one child reads a contract that also covers a sibling
- **THEN** the summary holds only the guardian's child's item

### Requirement: The driver sees both guardians

`GET /api/drivers/me/students` SHALL list, for each student tied to a dependent, its owner (`primary: true`) and its active secondary guardian, each with name and phone. A guardian awaiting approval, removed or gone SHALL not appear.

#### Scenario: Guardian left

- **WHEN** the secondary guardian leaves
- **THEN** the driver's list shows only the owner

### Requirement: Shared dependents list

`GET /api/dependent/shared` SHALL list the dependents shared with the caller through an `ACTIVE` guardian row, ordered by name, each with `guardianAccess`. `GET /api/dependent` SHALL keep listing only the caller's own dependents. The number of SQL statements SHALL not grow with the number of shared dependents.

#### Scenario: Mixed statuses

- **WHEN** the caller has two active shares and one awaiting approval
- **THEN** the list has the two active dependents, ordered by name, each with its owner's name

#### Scenario: Nothing shared

- **WHEN** nothing is shared with the caller
- **THEN** the list is empty

### Requirement: The guardian's day includes shared dependents

`GET /api/clients/me/day` SHALL include the vans of the active contracts of dependents shared with the caller, next to the caller's own.

#### Scenario: Shared child rides today

- **WHEN** a shared dependent has an active contract riding today
- **THEN** the caller's day lists that van with the dependent as a rider
