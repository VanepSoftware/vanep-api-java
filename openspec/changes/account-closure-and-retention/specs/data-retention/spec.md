## Purpose

Personal data is kept only while there is a legal basis for it (LGPD arts. 15 and 16). Each category of data has a retention period and a fate (anonymize in place, or delete); a daily job applies them, so a closed account stops identifying anyone while contracts, trips and ratings stay consistent, and files leave the storage.

## ADDED Requirements

### Requirement: Every model declares its retention category

Every JPA entity MUST be annotated either with `@PersonalData`, naming its retention category, or with `@NoPersonalData`. An architecture test MUST fail the build when an entity has neither. The categories, their legal basis, period and fate MUST be the retention table of the design (D11), and MUST be declared in one enum (`RetentionCategory`), never as loose values.

#### Scenario: A new entity without a category

- **WHEN** a developer adds an `@Entity` with neither `@PersonalData` nor `@NoPersonalData`
- **THEN** `make test` fails, naming the entity

### Requirement: A daily sweep finds what is due and runs once across instances

A scheduled sweep MUST run daily at a configurable time, read the current time from the `Clock`, and work in batches of a configurable size. It MUST hold a distributed lock, so that two API instances never run it at the same time. For each item due, it MUST enqueue one job on the existing job queue:

- `ANONYMIZE_ACCOUNT` for a closure whose effective date has passed;
- `PURGE_CONTRACT_RECORDS` for a contract whose retention ended;
- `PURGE_NEGOTIATION_RECORDS` for a negotiation whose retention ended.

Enqueuing the same item twice MUST NOT create a second pending job. Each job MUST be idempotent: running it again after success MUST change nothing. A transient failure MUST be retried and replayed by the queue. Each job MUST log one line with the item token and what it changed. The sweep MUST be disabled unless configured, like the expiry sweep.

#### Scenario: Two instances at the same time

- **WHEN** two API instances trigger the sweep at the same moment
- **THEN** only one of them runs it, and each due closure has exactly one `ANONYMIZE_ACCOUNT` job

#### Scenario: Running the anonymization twice

- **WHEN** the `ANONYMIZE_ACCOUNT` job of an account that is already `CLOSED` runs again
- **THEN** nothing changes and no file is deleted twice

### Requirement: The expiry sweep holds the same lock

The existing expiry sweep of proposals and service requests MUST hold a distributed lock in the same way, so that it never runs twice at the same time.

#### Scenario: Expiry on two instances

- **WHEN** two API instances trigger the expiry sweep at the same moment
- **THEN** only one of them expires the overdue proposals

### Requirement: A closed account is anonymized in place

`ANONYMIZE_ACCOUNT` MUST, in one transaction:

- overwrite the user's name, e-mail, username, CPF, phone, birth date, gender and password with neutral values that identify no one and are unique per row;
- clear the profile's bio, CNPJ and photo;
- anonymize and soft-delete the user's personal address and the addresses and data of their dependents not referenced by a retained contract;
- delete the driver's service areas;
- move the account to `CLOSED` and record the anonymization moment on the closure record.

The user, client, driver and assistant rows MUST stay live (not soft-deleted), so that every link, contract, trip, rating and conversation that references them can still be read. Wherever the API shows the name of a `CLOSED` user, it MUST show the translated text of the message key `account.closed.display_name` ("Usuário removido") instead of the stored value. A `CLOSED` driver MUST never appear in search again.

#### Scenario: The family's history after the driver is anonymized

- **WHEN** a driver with an `ENDED` contract is anonymized and the client reads that contract
- **THEN** the contract answers 200, with "Usuário removido" as the driver's name and no CPF, e-mail or phone of the driver

#### Scenario: Ratings keep their value

- **WHEN** a client who rated a driver is anonymized
- **THEN** the driver's rating average is unchanged and the rating's author is shown as "Usuário removido"

### Requirement: The files of a closed account leave the storage

`ANONYMIZE_ACCOUNT` MUST delete from the storage every file of the account: profile photo, assistant photo, CNH, driver documents, vehicle photos and vehicle documents, after the commit, through the existing media discard. The media rows MUST stay with the object key cleared, and the closure record MUST store the moment the files were deleted. Files referenced by a retained contract (the contract PDF) MUST NOT be deleted by this job. A storage failure MUST be retried, and MUST NOT undo the anonymization.

#### Scenario: The CNH file is gone

- **WHEN** a driver with a CNH file is anonymized
- **THEN** the CNH object no longer exists in the storage and the closure record has the purge moment

### Requirement: What has no basis to stay is deleted

`ANONYMIZE_ACCOUNT` MUST physically delete, for that account:

- the notifications;
- the dependents not referenced by any contract item;
- the conversations and messages with drivers or clients with whom the user never had a contract that reached `ACTIVE`.

Conversations with a counterpart of a contract that reached `ACTIVE` MUST be kept until that contract's retention ends, with the sender shown as "Usuário removido". The retention job MUST be the only code that physically deletes rows of soft-deletable tables.

#### Scenario: A chat that never became a contract

- **WHEN** a client who only chatted with a driver, without any contract, is anonymized
- **THEN** that conversation and its messages no longer exist, for both sides

### Requirement: A contract's records are kept for its legal period and then purged

A contract MUST keep its items, terms snapshot and PDF until its retention ends: 5 years after it reached `ENDED`, `TERMINATED` or `SUPERSEDED`, or 180 days after it reached `CANCELLED` without being signed. Then `PURGE_CONTRACT_RECORDS` MUST:

- replace the personal data in the terms snapshot and in the item snapshots with neutral values;
- delete the PDF from the storage;
- keep the contract row, its status, dates and amounts.

Contracts in any other status MUST NOT be purged.

#### Scenario: Five years after the end

- **WHEN** a contract `ENDED` more than 5 years ago is swept
- **THEN** its PDF is gone, its snapshots name no one, and its amounts and dates are still readable by an admin

#### Scenario: An active contract is never purged

- **WHEN** the sweep runs over an `ACTIVE` contract that started 6 years ago
- **THEN** nothing in it changes

### Requirement: Children's data from negotiations that did not become a contract is anonymized

180 days after a service request reaches `DECLINED`, `EXPIRED` or `WITHDRAWN` (and was never `CONVERTED`), `PURGE_NEGOTIATION_RECORDS` MUST replace with neutral values the dependents' data copied into it and into its proposals (names, birth dates, photos and addresses), keeping statuses, dates and amounts. This MUST apply to every account, closed or not.

#### Scenario: An expired request half a year later

- **WHEN** a service request `EXPIRED` 181 days ago is swept
- **THEN** it and its proposals no longer hold the dependent's name, birth date or address

### Requirement: The holder's request is recorded for the ANPD

Each closure MUST keep a record with the user token, the profile type, the moment of the request, the effective date and, when they happen, the moments of the cancellation, the anonymization and the file purge. The record MUST hold no other personal data. It MUST be kept for 5 years after the anonymization or the cancellation, and then be deleted by the job. No route MUST edit or delete it.

#### Scenario: Answering the ANPD

- **WHEN** an account requested on 2027-01-10 is anonymized on 2027-02-09
- **THEN** its closure record shows both moments and the moment the files were deleted
