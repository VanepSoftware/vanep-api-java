## Purpose

The generated contract is an immutable snapshot: the terms as structured data, the PDF rendered from them and the PDF's hash, so editing the registry afterwards never changes what the parties agreed to and the document can be proven unaltered (D5 of the spike). The proof (the terms snapshot and the template version) is written with the acceptance; the PDF is printed from it right after, so a rendering failure never undoes nor blocks an acceptance.

## ADDED Requirements

### Requirement: Every generated contract has one immutable document

A contract generated from a proposal MUST have exactly one document with: the template type and version used, the terms snapshot, a status, and, once ready, the PDF and the SHA-256 of the PDF bytes. A contract created by an admin MUST NOT have a document. The template, the terms snapshot and the contract MUST never change after the document is written. The PDF and its hash MUST be written once, when the document becomes `READY`, and never change afterwards; the signature phase adds fields, never rewrites these.

#### Scenario: The admin contract has no document

- **WHEN** a party reads a contract created by an admin
- **THEN** its `document` is `null`

#### Scenario: The hash matches the PDF

- **WHEN** a party downloads the PDF of a contract whose document is `READY` and computes its SHA-256
- **THEN** it equals the `document.pdfSha256` of the contract response

### Requirement: The terms snapshot holds everything the PDF shows

The terms snapshot MUST hold, as read at the moment of acceptance: the contract token, both parties' qualification, the vehicle and the school transport credentials of the driver and the vehicle, each item (dependent name and birth date, school name, full pickup address, slots), the terms (period, total, installments, installment amounts, due day, enrollment fee, adjustment and cancellation policies), the proposal token, version and `acceptedAt`, the parental consent timestamp and the generation moment (the acceptance). The PDF MUST be rendered only from the template version recorded in the document and the snapshot, never from the live registry nor from the template published at rendering time.

#### Scenario: Editing the registry after acceptance changes nothing

- **WHEN** after the acceptance the client renames a dependent and the driver edits the vehicle's color
- **THEN** the contract's PDF, hash and summary still show the original name and color

#### Scenario: A new template version published before the PDF is printed

- **WHEN** a contract is accepted under template version 1 and version 2 is published before its PDF is printed
- **THEN** the PDF is printed from version 1 and the document still reports `templateVersion` 1

### Requirement: The PDF is printed right after the acceptance

The acceptance MUST write the document as `PENDING` and enqueue the printing of its PDF in the same transaction. The worker MUST then render the PDF, store it privately, compute its SHA-256 and move the document to `READY`. Printing a document that is already `READY` MUST change nothing. The same snapshot and template version MUST produce the same PDF bytes whenever it is printed.

#### Scenario: The document becomes ready

- **WHEN** a client accepts a proposal and the worker runs
- **THEN** right after the acceptance the contract's `document.status` is `PENDING` and `document.pdfSha256` is `null`
- **AND** after the worker runs, `document.status` is `READY` and `document.pdfSha256` has 64 hexadecimal characters

#### Scenario: Printing twice changes nothing

- **WHEN** the printing job of a document that is already `READY` runs again
- **THEN** the document keeps its PDF, its hash and its `READY` status, and no other file is stored

### Requirement: A failed printing is marked, logged and can be retried

The printing MUST retry a transient failure (storage or I/O) and MUST NOT retry a permanent one (the template text no longer matches its registered hash, a rendering error). When the queue gives up, the document MUST become `FAILED` with a failure code (`TEMPLATE_CHANGED`, `RENDER_FAILED`, `STORAGE_FAILED` or `UNKNOWN`), in the same transaction that moves the job to the failed jobs, and an error MUST be logged once for that document. A document MUST NOT stay `PENDING` once its job has given up. A transient failure MUST be replayed automatically later; a successful replay MUST move the document to `READY`.

`POST /api/contracts/{token}/document/retry`, for callers with `update_contract`, MUST send the printing of a `FAILED` document back to the queue and answer HTTP 202 with the document `PENDING`. It MUST answer HTTP 409 (`contract.document.already_ready`) for a `READY` document, HTTP 409 (`contract.document.render_in_progress`) while the document is `PENDING`, HTTP 404 (`contract.document.not_found`) for a contract without document, and HTTP 403 to anyone else.

`GET /api/contracts` MUST accept `documentStatus` (`PENDING`, `READY` or `FAILED`) and then list only the contracts whose document has that status.

#### Scenario: The template was edited after publication

- **WHEN** the text of the template version recorded in a `PENDING` document no longer matches its registered SHA-256 and the worker prints it
- **THEN** the document becomes `FAILED` with failure code `TEMPLATE_CHANGED`, without a new attempt
- **AND** the contract, its items and the proposal stay as the acceptance left them

#### Scenario: The storage fails until the queue gives up

- **WHEN** storing the PDF fails on every attempt of the queue
- **THEN** the document becomes `FAILED` with failure code `STORAGE_FAILED` and no file is left in storage
- **AND** when the storage works again and the replay runs, the document becomes `READY`

#### Scenario: An admin retries a failed document

- **WHEN** an admin calls `POST /api/contracts/{token}/document/retry` for a `FAILED` document and the worker runs
- **THEN** the response is HTTP 202 with `document.status` `PENDING`
- **AND** after the worker runs, the document is `READY`

#### Scenario: Retrying a ready document

- **WHEN** an admin calls `POST /api/contracts/{token}/document/retry` for a `READY` document
- **THEN** the response is HTTP 409 with `code` `contract.document.already_ready`

#### Scenario: The admin finds the failed documents

- **WHEN** an admin calls `GET /api/contracts?documentStatus=FAILED`
- **THEN** the page lists only the contracts whose document is `FAILED`

### Requirement: A generated contract is signed only with its document ready

Moving a contract with a document to `SIGNED` MUST be rejected with HTTP 409 (`contract.document.not_ready`) while the document is not `READY`, leaving the contract unchanged. Cancelling MUST be allowed whatever the document status. A contract without document (created by an admin) is not affected. A printing MUST still run when the contract was cancelled or removed meanwhile.

#### Scenario: The admin signs a contract whose PDF is not ready

- **WHEN** an admin moves to `SIGNED` a generated contract whose document is `PENDING` or `FAILED`
- **THEN** the system returns HTTP 409 with `code` `contract.document.not_ready`
- **AND** the contract is still `AWAITING_SIGNATURES`

#### Scenario: The admin cancels a contract whose PDF failed

- **WHEN** an admin moves to `CANCELLED` a generated contract whose document is `FAILED`
- **THEN** the contract is `CANCELLED`

### Requirement: The PDF is readable and fit for an adhesion contract

The PDF MUST use a font of at least 12 points for the contract text (CDC art. 54 §3º), render Portuguese accented characters correctly, and break pages without cutting lines.

#### Scenario: Accented text survives the rendering

- **WHEN** a contract is generated for a dependent named "João Conceição" at "Colégio São José"
- **THEN** the text extracted from the PDF contains "João Conceição" and "Colégio São José"
- **AND** every text run of the contract body has a font size of at least 12 points

### Requirement: Only the parties and authorized admins read the document

`GET /api/contracts/{token}/document` MUST return the PDF (`application/pdf`) of a `READY` document to the client and the driver of the contract and to callers with `show_contract`, named `contrato-<client>-<driver>-<start year>.pdf`, with the first and last name of each party in lowercase, without accents, joined by hyphens. Anyone else MUST get HTTP 403, an unauthenticated caller HTTP 401, an unknown token HTTP 404, a contract without document HTTP 404 (`contract.document.not_found`), and a document that is `PENDING` or `FAILED` HTTP 409 (`contract.document.not_ready`). The PDF MUST be stored privately: it MUST NOT be reachable without going through this authorization.

#### Scenario: The client downloads the contract

- **WHEN** the client of a generated contract whose document is `READY` calls `GET /api/contracts/{token}/document`
- **THEN** the response is HTTP 200 with `Content-Type: application/pdf` and the PDF bytes

#### Scenario: The PDF is not printed yet

- **WHEN** the client calls `GET /api/contracts/{token}/document` while the document is `PENDING`
- **THEN** the response is HTTP 409 with `code` `contract.document.not_ready`

#### Scenario: The downloaded file has a readable name

- **WHEN** a party downloads the PDF of a contract between "Maria da Conceição Silva" and "Carlos Ribeiro" starting in 2027
- **THEN** the `Content-Disposition` file name is `contrato-maria-silva-carlos-ribeiro-2027.pdf`

#### Scenario: A third party is refused

- **WHEN** another client calls `GET /api/contracts/{token}/document` for a contract that is not theirs
- **THEN** the response is HTTP 403

#### Scenario: An admin contract has no PDF

- **WHEN** a party calls `GET /api/contracts/{token}/document` for a contract created by an admin
- **THEN** the response is HTTP 404 with the message resolved from `contract.document.not_found`

### Requirement: The contract response describes its document

The contract response MUST include `document`: `null` for a contract without document, otherwise the `status`, the template type and version, the generation time (the acceptance moment) and the `pdfSha256`, which MUST be `null` until the document is `READY`. The failure code MUST NOT be exposed.

#### Scenario: Reading a generated contract

- **WHEN** a party reads a generated contract whose document is `READY`
- **THEN** `document.status` is `READY`, `document.templateVersion` is `1`, `document.templateType` is `CONTRACT` and `document.pdfSha256` has 64 hexadecimal characters

### Requirement: The client is told when a late document is ready

When a document becomes `READY` after having been `FAILED`, or more than 60 seconds after it was created, the client of the contract MUST receive, after the commit, a `CONTRACT_DOCUMENT_READY` notification ("Seu contrato está pronto") carrying the contract token. A document that becomes `READY` within 60 seconds of the acceptance MUST NOT notify anyone, and the driver MUST NOT receive this notification.

#### Scenario: The document recovers from a failure

- **WHEN** a `FAILED` document becomes `READY` after a replay
- **THEN** the client receives one `CONTRACT_DOCUMENT_READY` notification with the contract token

#### Scenario: The usual case notifies nobody

- **WHEN** a document becomes `READY` a few seconds after the acceptance
- **THEN** no `CONTRACT_DOCUMENT_READY` notification is sent
