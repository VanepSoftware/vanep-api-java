# QA — contract-signature (constitution rule 55)

Run from `VAN-32/3-send-and-link`. Run date: 2026-12-04. Result: **28/28 passed** in the `sending-*` steps of PR 3. The `qa.sh` run (**38/38**), `signature-smoke` (**8/8**) and the regression below ran on PRs 1 and 2.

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

PR 3 runs in five steps, with the API restarted between them, and sends one document to the real sandbox. The settings of each step are at the top of `scripts/qa/contract-signature/sending.sh`:

```bash
scripts/qa/contract-signature/qa.sh sending-off   # then -down, -up, -forgotten and -recovered
```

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

### PR 3 — signing off keeps the phase 3 behaviour
| id | scenario | expected | result |
|---|---|---|---|
| O1 | the printed contract asked for no sending | 0/ | PASS |
| O2 | the link is disabled | 409 | PASS |
| O3 | the retry is disabled | 409 | PASS |
| O4 | the admin still moves the contract to SIGNED | 200 | PASS |

### PR 3 — the provider is unreachable
| id | scenario | expected | result |
|---|---|---|---|
| D1 | the seeded contract asked for its own sending, which waits in the queue | 1 | PASS |
| D2 | the contract shows it was not sent | 200 | PASS |
| D3 | there is no link yet | 409 | PASS |
| D4 | the admin cannot send it twice | 409 | PASS |

### PR 3 — the network is back
| id | scenario | expected | result |
|---|---|---|---|
| U1 | the contract was sent without anyone acting, in the sandbox | AUTENTIQUE/t/0 | PASS |
| U2 | the contract awaits the client and shows no link | 200 | PASS |
| U3 | the client gets their link, with 48 h to sign | 200 | PASS |
| U4 | the driver waits | 409 | PASS |
| U5 | the admin sees the link of the turn | 200 | PASS |
| U6 | another client is refused | 403 | PASS |
| U7 | no token is refused | 401 | PASS |
| U8 | an invalid token is refused | 401 | PASS |
| U9 | an unknown contract is not found | 404 | PASS |
| U10 | a sent contract is not sent again | 409 | PASS |
| U11 | a party cannot retry | 403 | PASS |
| U12 | the driver gets their own link after the client signs | 200 | PASS |
| U13 | the client's turn is over | 409 | PASS |

### PR 3 — Vanep forgets the document and the network drops again
| id | scenario | expected | result |
|---|---|---|---|
| F1 | the admin asks for the sending | 202 | PASS |
| F2 | the queue gave up and the contract is still unsent | 1/ | PASS |

### PR 3 — the retry finds the document instead of creating another
| id | scenario | expected | result |
|---|---|---|---|
| R1 | the admin retries the failed sending | 202 | PASS |
| R2 | the same provider document was recorded again | the same document id | PASS |
| R3 | the failure was cleared | 0 | PASS |
| R4 | Autentique has exactly one document of the contract | the same document id | PASS |
| R5 | the QA document was deleted | true | PASS |
