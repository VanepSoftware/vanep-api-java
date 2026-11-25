## Purpose

The contract text is written once, versioned, and never edited after publication, so every contract can say exactly which text it came from and changing the template never changes a contract already generated.

## ADDED Requirements

### Requirement: The template is versioned with one published version per type

The system MUST keep a registry of contract templates by type (`CONTRACT`, `AMENDMENT`, `RENEWAL`) and version, each `PUBLISHED` or `ARCHIVED`, with the publication time and the SHA-256 of the template text. There MUST be at most one `PUBLISHED` template per type, enforced by the database, and a (type, version) pair MUST NOT repeat. A new text MUST be a new version: publishing it archives the previous one. A published template's text MUST NOT change.

#### Scenario: The first version is published

- **WHEN** the application starts on a database with this change applied
- **THEN** there is exactly one `PUBLISHED` template of type `CONTRACT`, version 1
- **AND** there is no published template of type `AMENDMENT` nor `RENEWAL`

#### Scenario: Two published versions of the same type are refused

- **WHEN** a second template of type `CONTRACT` is marked `PUBLISHED` while version 1 is still `PUBLISHED`
- **THEN** the database rejects the write

### Requirement: A template whose text does not match its hash generates nothing

The system MUST compute the SHA-256 of the template's text and compare it with the registered hash twice: at acceptance, for the published template it records in the document, and again before printing the PDF, for the template recorded in the document. At acceptance, a mismatch MUST fail the acceptance (HTTP 500), log the template type and version, and persist nothing; a missing published template for the `CONTRACT` type MUST fail the same way. At printing, a mismatch MUST make the document `FAILED` with failure code `TEMPLATE_CHANGED`, without a new attempt (see `contract-document`).

#### Scenario: The template file was edited after publication

- **WHEN** the text of the published version differs from the registered SHA-256 and a client accepts a proposal
- **THEN** the acceptance fails with HTTP 500
- **AND** the proposal is still `SENT` and no contract exists

### Requirement: The contract text follows the provisional legal recommendations

Until the legal review (D10 of the spike), the `CONTRACT` version 1 document MUST be laid out as: a header with the title, the contract number (its token) and the generation date; a summary table (parties, vehicle, students, period, total, installments, due day, enrollment fee when present, adjustment, cancellation and the proposal it came from); the general clauses, numbered with sub-items; a signature block with place, date and both parties by name and CPF, with no lines to sign, stating that the parties sign electronically on the Vanep platform and that each signature is recorded there with the document's verification code; Annex I with each student and the service; and Annex II with the credentials checked at acceptance. Its text MUST contain, besides the parameterized terms:

- the qualification of both parties and of the vehicle: the client's name, CPF, e-mail, phone when present and personal address, stated as residence and domicile; the driver as an individual, with name, CPF, the CNPJ as a registration of that same person when present, personal address stated as residence and domicile, CNH category and the school transport credentials; the vehicle's plate, brand, model, year, color and capacity
- each dependent as a form with name, birth date, school and pickup address, and a table of the weekdays with the pickup time of the outbound and of the return leg
- the pickup times of Annex I as the ones expected at acceptance, which the driver may adjust along the route, telling the client in the app, arriving at school before the shift starts and leaving after it ends
- the installments as the period's price split into parts: due also in school holiday months, with no discount for the student's absences
- late payment fine of 2% of the installment plus interest of 1% per month (CDC art. 52 §1º)
- the cancellation clause chosen in the proposal, with no fine when the cause is a failure of the driver or an expired document, and a late payment of more than 30 days as just cause for the driver to terminate with a 10-day notice
- the adjustment clause chosen in the proposal, with no unilateral price change during the period (CDC art. 51 X)
- the enrollment fee, when present, saying it is returned on withdrawal
- the right of withdrawal within 7 days of the signature, with only the days already served charged (CDC art. 49)
- the temporary replacement of the van or the driver, only by one with valid school transport credentials and with prior notice to the client
- the driver's liability for damages to the students during the transport (Civil Code art. 734)
- the parental consent for the child's data, the minimum data shared with the driver, and the deletion of the students' data at the end of the contract, except what the law requires keeping (LGPD art. 14)
- changes of pickup address, school, weekdays or legs only by an amendment accepted by both parties; a change of pickup time needs none
- the parties' acceptance of the electronic signature (MP 2.200-2 art. 10 §2º)
- a clause in which the driver declares complying with the school transport regulation of the municipality where the service is provided, including any municipal authorization it requires, and the municipal authorization's number and validity when the driver has one
- a clause saying Vanep provides the platform and does not provide the transport
- the jurisdiction (foro) of the client's domicile, without naming a city, so it follows the client if they move

CPF, CNPJ, phone numbers and zip codes MUST be printed formatted, and a missing optional field (phone, birth date, last installment amount, a credential's number or validity) MUST NOT break the rendering. Both personal addresses are always present: the proposal is only sent and accepted with them (see `contract-generation` and `proposal-school-transport-credentials`).

Optional clauses MUST appear only when their field exists (the enrollment fee).

A page MUST NOT end with a heading (section, clause or annex), and a page break MUST NOT split a clause sub-item.

The text MUST be written in the PDF in reading order, so a copy, a search or a screen reader gets each sentence whole.

#### Scenario: A proposal without enrollment fee

- **WHEN** a contract is generated from a proposal with `enrollmentFee = 0`
- **THEN** the PDF does not contain the enrollment fee clause

#### Scenario: The local regulation declaration is always present

- **WHEN** a contract is generated for a driver without a municipal authorization
- **THEN** the PDF contains the driver's declaration of complying with the local school transport regulation
- **AND** it does not cite any municipal authorization number

#### Scenario: The driver with a CNPJ is the individual

- **WHEN** a contract is generated for a driver with a CNPJ
- **THEN** the PDF qualifies the driver by name and CPF, registered in the CNPJ
- **AND** it does not say the driver is represented by anyone

#### Scenario: A heading never ends a page

- **WHEN** a contract is generated with one to three students, with or without enrollment fee, CNPJ or municipal authorization, and with each cancellation policy
- **THEN** no page of the PDF ends with a heading

#### Scenario: The signature block has no lines to sign

- **WHEN** a contract is generated
- **THEN** the signature block names both parties with their CPF and states that they sign electronically on the Vanep platform
- **AND** it has no line to sign on

#### Scenario: The pickup times are shown as expected, not binding

- **WHEN** a contract is generated from a proposal whose Monday outbound pickup is at 06:40
- **THEN** Annex I lists Monday with `06:40` in the outbound column
- **AND** the PDF says the driver may adjust the pickup times along the route without an amendment

#### Scenario: The text reads in order

- **WHEN** the text of a generated PDF is read in the order it is written in the file
- **THEN** each party's qualification reads as one sentence, with every value in its place

#### Scenario: The forum is the client's domicile, wherever it is

- **WHEN** a contract is generated
- **THEN** the PDF elects the forum of the client's domicile without naming a city

#### Scenario: The cancellation clause follows the menu

- **WHEN** a contract is generated from a proposal with `cancellationPolicy = NOTICE_30_DAYS_WITH_FEE`
- **THEN** the PDF states a 30-day notice and a fee of 10% of the remaining balance, limited to one installment, with no fee when the cause is a failure of the driver
