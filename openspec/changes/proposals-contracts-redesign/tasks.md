## Phase 1: reasons, data and search (branch `feat/VAN-158-1-decline-reasons-contract-data`)

- [x] 1.1 `V98`: `decline_reason` enum and `decline_note` in `service_request` and `proposal`; `service_request.opened_at`
- [x] 1.2 Decline reason and note, client and driver, with e-mails and seeders
- [x] 1.3 `POST /{token}/open` and `openedAt`
- [x] 1.4 Contract search by student, with the N+1 probe and the `contract-listings` note updated
- [x] 1.5 Vehicle year, client phone and visibility by signature; proposal without the vehicle for the client
- [x] 1.6 Signed PDF of a cancelled contract
- [x] 1.7 `make lint`, `make test-coverage`, `make audit-n-plus-one`
- [x] 1.8 QA against the running API

## Phase 2: adjustment (branch `feat/VAN-158-2-adjustment-suggestion`)

- [x] 2.1 `V99`: `suggestion jsonb`, new check, `suggested_value` removed
- [x] 2.2 Request, validation, storage and response by field
- [x] 2.3 `pendingAdjustments` in the summary, with the N+1 probe
- [x] 2.4 E-mail, messages and seeders
- [x] 2.5 `make lint`, `make test-coverage`, `make audit-n-plus-one`
- [x] 2.6 QA against the running API
- [x] 2.7 Live signal `/user/queue/negotiation-changes` for an open app
