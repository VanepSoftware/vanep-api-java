# QA — contract-generation (constitution rule 55)

Run from `VAN-31/4-credentials`. Run date: 2026-11-28. Result: **94/94 passed** in `qa.sh`, the PR 2 render check passed, plus the regressions below.

## How to run

The script writes rows (contracts, items, a second van), ends the seed's contract and renames a dependent, so it only points at a throwaway database seeded on an empty schema.

```bash
# 1. Throwaway Postgres, seeded by the API of `main` (V86): seed on, Places pointed at
#    scripts/qa/service-request-proposal/places-stub.py, mail and the expiry sweep off.
# 2. Before this branch's migrations: an ended contract whose dependent is then removed
scripts/qa/contract-generation/qa.sh prepare
# 3. Restart on this branch (Flyway applies V87 over the seeded contracts) and run
scripts/qa/contract-generation/qa.sh
```

`BASE_URL` (default `http://localhost:8083`) and `QA_DB_CONTAINER` (default `vanep-van31-qa-db`) point the script at the API and the Postgres container. Tokens come from the mobile password grant on `/oauth2/token` for Ana and Bruno (clients), Fabio and Gustavo (drivers) and the admin.

## Regressions

Each one on a fresh copy of a database seeded by this branch.

| QA | Result |
|---|---|
| `scripts/qa/contract-core/qa.sh` | all passed (its SQL insert of an item now carries a snapshot) |
| `scripts/qa/service-request-proposal/qa.sh` | 563/563 on PR 1 and again on PR 4 (T17 now expects the removed dependent's item; V2 sends the `reasonCode` the reject requires since VAN-86) |
| `scripts/qa/driver-students-family/qa.sh` | 70/70 |
| `scripts/qa/driver-credentials-review/qa.sh` | on PR 4: 307 passed up to the e-mail section, which was not run (it needs mail on and empties the local Mailpit inbox); `Z1x` needs the API in a zone whose date differs from São Paulo's (`TZ=UTC`, `QA_JVM_ZONE=UTC`) and `QA_MEDIA_ROOT` |

## Results

### PR 1 — V87 on a database seeded before it
| id | scenario | expected | result |
|---|---|---|---|
| M1 | V87 applied by Flyway | 1 | PASS |
| M2 | every item has a snapshot | 0 | PASS |
| M3 | item of a removed dependent got the dependent's name | Marina Souza | PASS |
| M4 | snapshot has school and pickup city with state | t | PASS |
| M5 | CHECK refuses a snapshot without its keys | rejected by contract_item_snapshot_check | PASS |
| M6 | snapshot is NOT NULL | rejected by null value | PASS |
| M7 | contract.vehicle_id exists, null on old contracts | 0 | PASS |
| M8 | partial index on contract.vehicle_id | 1 | PASS |
| M9 | vehicle_id must reference a vehicle | rejected by contract_vehicle_id_fkey | PASS |

### PR 1 — the contract is read from itself
| id | scenario | expected | result |
|---|---|---|---|
| C1 | admin reads an ended contract whose dependent was removed | 200 | PASS |
| C2 | admin contract has no van | 200 | PASS |
| C3 | the client reads it too | 200 | PASS |
| C4 | the driver reads it too | 200 | PASS |
| C5 | another client is refused | 403 | PASS |
| C6 | another driver is refused | 403 | PASS |
| C7 | no token | 401 | PASS |
| C8 | invalid token | 401 | PASS |
| C9 | renaming the dependent does not rename the contract | 200 | PASS |
| C10 | the link's contracts list both, the ended one with its item | 200 | PASS |

### PR 1 — route, occupancy and students by van
| id | scenario | expected | result |
|---|---|---|---|
| R1 | students list the seed's contract student | 200 | PASS |
| R2 | a contract without a van answers no vehicleToken | 200 | PASS |
| R3 | filtering by the contract's van keeps its student, with the van's token | 200 | PASS |
| R4 | another van leaves the contract's student out | 200 | PASS |
| R5 | without a filter the student is there, with the van | 200 | PASS |
| R6 | occupancy of the contract's van counts the student | 200 | PASS |
| R7 | occupancy of another van does not | 200 | PASS |
| R8 | occupancy without a filter is the same as before the van was set | 200 | PASS |
| R9 | the contract still answers the token of its removed van | 200 | PASS |
| R10 | a contract whose van was deactivated counts as without a van, in every van | 200 | PASS |
| R11 | the deactivated van itself cannot be filtered | 422 | PASS |

### PR 1 — signing checks the slots
| id | scenario | expected | result |
|---|---|---|---|
| S0 | the seed's active contract ends (frees the slots) | 200 | PASS |
| S1 | first contract awaiting signatures is signed | 200 | PASS |
| S2 | second one, same dependent and slots, is refused | 409 | PASS |
| S3 | the refused one is still awaiting signatures | AWAITING_SIGNATURES | PASS |
| S4 | cancelling it does not check the slots | 200 | PASS |
| S5 | cancelling the signed one frees the slots again | 200 | PASS |
| S6 | two concurrent signings of the same dependent: one 200, one 409 | 200 409 | PASS |
| S7 | exactly one of them is signed | 1 | PASS |
| S8 | a client cannot sign by PATCH | 403 | PASS |
| S9 | no token | 401 | PASS |
| S10 | unknown contract | 404 | PASS |

### PR 4 — school transport credentials on sending and accepting
Gustavo (seed) sends a new version of the proposal to Ana while one credential at a time is broken by SQL, with and without the personal address, then Ana accepts after the inspection expires and after Gustavo clears the address. Then Gustavo offers the seed's second van, whose inspection was sent with its file and awaits review: both parties read the proposal and their lists while the admin rejects and then approves the inspection through the review route, and Ana's accept waits meanwhile.

| id | scenario | expected | result |
|---|---|---|---|
| K1 | the offered van's inspection is pending without its file: still the driver's move | 422 | PASS |
| K1.1 | nothing was written | 1|ANSWERED | PASS |
| K2 | the offered van's inspection was rejected | 422 | PASS |
| K2.1 | nothing was written | 1|ANSWERED | PASS |
| K3 | the offered van's inspection expired yesterday | 422 | PASS |
| K3.1 | nothing was written | 1|ANSWERED | PASS |
| K4 | an inspection valid until today still counts | 201 | PASS |
| K5 | the van's registration is missing | 422 | PASS |
| K5.1 | nothing was written | 2|ANSWERED | PASS |
| K6 | the driver's school transport course expired: any van is refused | 422 | PASS |
| K6.1 | nothing was written | 2|ANSWERED | PASS |
| K7 | the driver's license is pending without its file | 422 | PASS |
| K7.1 | nothing was written | 2|ANSWERED | PASS |
| K8 | another van of the same driver without documents is refused with the van's requirements | 422 | PASS |
| K9 | the documented van goes out even without the optional municipal authorization | 201 | PASS |
| K13 | the seed gives the driver a personal address | true | PASS |
| K14 | a driver without personal address is refused | 422 | PASS |
| K14.1 | nothing was written | 3|ANSWERED | PASS |
| K10 | sending without a token | 401 | PASS |
| K11 | a client cannot send | 403 | PASS |
| K12 | accepting after the inspection expired waits for the driver | 409 | PASS |
| K12.1 | the proposal is still SENT and the request ANSWERED | SENT|ANSWERED | PASS |
| K15 | accepting after the driver cleared the personal address is stale | 409 | PASS |
| K15.1 | the proposal is still SENT | SENT | PASS |
| K16 | the seed gives the second van an inspection awaiting review, with its file | PENDING|true | PASS |
| K17 | a van whose inspection awaits review goes out, listing what holds the accept | 201 | PASS |
| K17.1 | the driver's list says what holds the proposal back | 200 | PASS |
| K18.1 | the client's list says only that the accept waits | 200 | PASS |
| K18 | the client sees the accept held back without learning which credential | 200 | PASS |
| K19 | accepting while the inspection awaits review waits for the driver | 409 | PASS |
| K19.1 | the proposal is still SENT and the request ANSWERED | SENT|ANSWERED | PASS |
| K20 | the admin rejects the inspection | 200 | PASS |
| K21 | the driver sees the open proposal now waiting on the driver | 200 | PASS |
| K21.1 | the driver's list shows the inspection is now the driver's to resend | 200 | PASS |
| K22 | the client still sees only that the accept is held back | 200 | PASS |
| K23 | with the inspection rejected the van cannot go out in a new version | 422 | PASS |
| K24 | the admin approves the resent inspection | 200 | PASS |
| K25 | the client can accept the same proposal once the review clears it | 200 | PASS |
| K26 | nothing holds the driver's proposal back | 200 | PASS |
| K26.1 | nor the driver's list | 200 | PASS |
| K27 | a new version with the first van leaves the request as the next sections expect | 201 | PASS |

### PR 3 — the template registry and the contract document
| id | scenario | expected | result |
|---|---|---|---|
| D1 | V88 leaves one published CONTRACT v1 and nothing else | CONTRACT|1|PUBLISHED | PASS |
| D2 | the registered hash is the SHA-256 of the file in the jar | 4e043a7e154b7b6b5375de37bd4768f815e98134a20ded3bfef999e4a99b1a0d | PASS |
| D3 | a second PUBLISHED version of the same type | rejected by contract_template_published_key | PASS |
| D4 | archiving v1 and publishing v2 in one migration | accepted | PASS |
| D5 | a repeated (type, version) | rejected by contract_template_type_version_key | PASS |
| D6 | a hash that is not lowercase hex | rejected by contract_template_body_sha256_check | PASS |
| D7 | an unknown template type | rejected by contract_template_type_check | PASS |
| D8 | a document with every snapshot key and a hex hash | accepted | PASS |
| D9 | a snapshot without the consent | rejected by contract_document_terms_snapshot_check | PASS |
| D10 | a PDF hash that is not 64 hex characters | rejected by contract_document_pdf_sha256_check | PASS |
| D11 | two documents for one contract | rejected by contract_document_contract_key | PASS |
| D12 | a document pointing to a missing file | rejected by contract_document_pdf_media_id_fkey | PASS |

### PR 2 — the PDF renders from the jar in a clean container

`scripts/qa/contract-generation/render-check.sh target/vanep-0.0.1-SNAPSHOT.jar` runs `RenderCheck.java` with the classes of the built jar inside `eclipse-temurin:25-jdk-jammy`, after removing every system font (`/usr/share/fonts`, `/usr/local/share/fonts`, `/etc/fonts`), and renders a contract-like HTML of 18 clauses.

| id | scenario | expected | observed | result |
|---|---|---|---|---|
| P1 | no font left in the container | 0 font files | 0 | PASS |
| P2 | the PDF has several pages | ≥ 3 | 5 | PASS |
| P3 | only the bundled font is used | NotoSans-Regular and NotoSans-Bold | `AAAYIC+NotoSans-Bold AAAPYE+NotoSans-Regular` | PASS |
| P4 | the accents survive | `João Conceição`, `Colégio São José` | true | PASS |
| P5 | render time of the three-page HTML with a warm renderer (R8) | recorded | 166 ms, 15.5 KB | PASS |

The rollback of a stored file (upload and generated PDF) is proven by `MediaFileServiceRollbackTest` against the real `LocalStorageService`; no endpoint stores a contract PDF until PR 5.
