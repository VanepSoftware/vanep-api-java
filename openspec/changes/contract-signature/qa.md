# QA — contract-signature (constitution rule 55)

Run from `VAN-32/2-autentique-adapter`. Run date: 2026-12-04. Result: **38/38 passed** in `qa.sh` and **8/8** in `qa.sh signature-smoke`, plus the regression below, which ran on PR 1.

## How to run

The script needs a throwaway database whose contracts were generated before this change, so the migration runs over real documents. It writes only inside transactions that are rolled back. PR 1 delivers no endpoint: the API is used to apply the migration and to read a contract through the new mapping.

```bash
# 1. Throwaway Postgres, seeded by the API of `main` (V88): seed and worker on, Places pointed at
#    scripts/qa/service-request-proposal/places-stub.py, mail and the expiry sweep off. Wait for the
#    seeded document to be READY.
# 2. Before this branch's migration: keep a copy of the existing documents
scripts/qa/contract-signature/qa.sh prepare
# 3. Restart on this branch (Flyway applies V90 over the generated contracts) and run
scripts/qa/contract-signature/qa.sh
```

`BASE_URL` (default `http://localhost:8083`) and `QA_DB_CONTAINER` (default `vanep-van32-qa-db`) point the script at the API and the Postgres container.

The adapter is checked against the real Autentique sandbox, without API or database:

```bash
AUTENTIQUE_API_TOKEN=... QA_CLIENT_EMAIL=... QA_DRIVER_EMAIL=... \
  scripts/qa/contract-signature/qa.sh signature-smoke target/vanep-0.0.1-SNAPSHOT.jar
```

It creates one sandbox document, which e-mails the first signer, and deletes it at the end. It takes about a minute, because Autentique accepts 10 requests per minute.

## Regression and PostgreSQL checks

| Check | Result |
|---|---|
| `scripts/qa/contract-generation/qa.sh`, on the same database after V90 (seeded from V86) | 173/173 |
| API startup on an empty PostgreSQL 17 | V1 to V90 applied |
| `ContractDocumentRepositoryTest` and `SignatureWebhookEventRepositoryTest` on PostgreSQL 17 instead of H2 | 22/22 |

## Results

### PR 1 — V90 on a database with generated contracts
| id | scenario | expected | result |
|---|---|---|---|
| M1 | V90 applied by Flyway | 1 | PASS |
| M1.1 | every document from before V90 is there, unchanged | t | PASS |
| M2 | no existing document got a signature or a cancellation | 0 | PASS |
| M3 | the API still reads the contract and its document | 200 | PASS |

### PR 1 — the document refuses impossible signature states
| id | scenario | expected | result |
|---|---|---|---|
| S1 | a whole sending | accepted | PASS |
| S2.provider | a sending without signature_provider | rejected by contract_document_signature_sent_check | PASS |
| S2.provider_document_id | a sending without signature_provider_document_id | rejected by contract_document_signature_sent_check | PASS |
| S2.sandbox | a sending without signature_sandbox | rejected by contract_document_signature_sent_check | PASS |
| S2.client_signature_id | a sending without signature_client_signature_id | rejected by contract_document_signature_sent_check | PASS |
| S2.driver_signature_id | a sending without signature_driver_signature_id | rejected by contract_document_signature_sent_check | PASS |
| S2.client_url | a sending without signature_client_url | rejected by contract_document_signature_sent_check | PASS |
| S2.driver_url | a sending without signature_driver_url | rejected by contract_document_signature_sent_check | PASS |
| S2.sent_at | a sending without signature_sent_at | rejected by contract_document_signature_sent_check | PASS |
| S3 | the send job token alone, before the sending | accepted | PASS |
| S4 | an unknown provider | rejected by contract_document_signature_provider_check | PASS |
| S5 | the driver signed and the client did not | rejected by contract_document_signature_order_check | PASS |
| S6 | both signed and finished | accepted | PASS |
| S7 | finished with only the client's signature | rejected by contract_document_signature_finished_check | PASS |
| S8 | a signed PDF pointing to a missing file | rejected by contract_document_signed_pdf_media_id_fkey | PASS |
| S9 | a PAdES pointing to a missing file | rejected by contract_document_pades_media_id_fkey | PASS |
| S10 | two documents with the same provider document | rejected by contract_document_signature_provider_document_key | PASS |

### PR 1 — the document refuses impossible cancellations
| id | scenario | expected | result |
|---|---|---|---|
| C1 | a deadline cancellation | accepted | PASS |
| C2 | a slot taken after both signed | accepted | PASS |
| C3 | a refusal with OTHER and a note | accepted | PASS |
| C4 | a cancel reason without its time | rejected by contract_document_cancelled_check | PASS |
| C5 | a cancellation time without its reason | rejected by contract_document_cancelled_check | PASS |
| C6 | an unknown cancel reason | rejected by contract_document_cancel_reason_check | PASS |
| C7 | a refusal reason on a document that was not cancelled | rejected by contract_document_refusal_check | PASS |
| C8 | a refusal reason on a deadline cancellation | rejected by contract_document_refusal_check | PASS |
| C9 | an unknown refusal reason | rejected by contract_document_refusal_reason_check | PASS |
| C10 | a note without a refusal reason | rejected by contract_document_refusal_note_check | PASS |
| C11 | a note on a reason other than OTHER | rejected by contract_document_refusal_note_check | PASS |
| C12 | a note at the limit of 280 characters | accepted | PASS |
| C13 | a note one character past the limit | rejected by character varying(280) | PASS |

### PR 1 — each webhook event is recorded once
| id | scenario | expected | result |
|---|---|---|---|
| W1 | the same event twice | rejected by signature_webhook_event_key | PASS |
| W2 | the same event twice, ignoring the repetition | accepted | PASS |
| W3 | an unknown provider | rejected by signature_webhook_event_provider_check | PASS |
| W4 | nothing was left behind by the checks | 0|0 | PASS |

### PR 2 — the adapter against the Autentique sandbox
| id | scenario | expected | result |
|---|---|---|---|
| A1 | a wrong key fails as permanent | permanent | PASS |
| A2 | a sandbox document is created, open for signing | true | PASS |
| A3 | the client signs first and the driver last | true | PASS |
| A4 | each signer gets a signing link | true | PASS |
| A5 | the state shows two signers and no signature | true | PASS |
| A6 | the document is found by its reference, only once | 1 | PASS |
| A7 | a cancelled document can no longer be signed | true | PASS |
| A8 | a deleted document reads as missing | true | PASS |
