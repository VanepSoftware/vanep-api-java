alter table contract_document
    add column signature_send_job_token       varchar(32),
    add column signature_send_failure_code    varchar(32),
    add column signature_send_failed_at       timestamptz,
    add column signature_provider             varchar(16),
    add column signature_provider_document_id varchar(64),
    add column signature_sandbox              boolean,
    add column signature_client_signature_id  varchar(64),
    add column signature_driver_signature_id  varchar(64),
    add column signature_client_url           varchar(512),
    add column signature_driver_url           varchar(512),
    add column signature_sent_at              timestamptz,
    add column signature_client_signed_at     timestamptz,
    add column signature_driver_signed_at     timestamptz,
    add column signature_finished_at          timestamptz,
    add column signed_pdf_media_id            bigint references media_file (id),
    add column signed_pdf_sha256              varchar(64),
    add column pades_media_id                 bigint references media_file (id),
    add column signature_delivery_failed_at   timestamptz,
    add column signature_last_reconciled_at   timestamptz,
    add column signature_document_missing_at  timestamptz,
    add column cancel_reason                  varchar(24),
    add column refusal_reason                 varchar(32),
    add column refusal_note                   varchar(280),
    add column cancelled_at                   timestamptz,
    add constraint contract_document_signature_provider_check check (
        signature_provider in ('AUTENTIQUE')),
    add constraint contract_document_signature_sent_check check (
        num_nonnulls(signature_provider, signature_provider_document_id, signature_sandbox,
            signature_client_signature_id, signature_driver_signature_id,
            signature_client_url, signature_driver_url, signature_sent_at) in (0, 8)),
    add constraint contract_document_signature_send_failure_code_check check (
        signature_send_failure_code in ('INVALID_CLIENT_EMAIL', 'INVALID_DRIVER_EMAIL',
            'INVALID_SIGNER_EMAIL', 'DUPLICATE_DOCUMENT',
            'PROVIDER_AUTH_FAILED', 'PROVIDER_REJECTED', 'PROVIDER_UNAVAILABLE', 'UNKNOWN')),
    add constraint contract_document_signature_send_failed_check check (
        (signature_send_failure_code is null) = (signature_send_failed_at is null)),
    add constraint contract_document_signature_send_not_both_check check (
        signature_send_failed_at is null or signature_sent_at is null),
    add constraint contract_document_signature_order_check check (
        signature_driver_signed_at is null or signature_client_signed_at is not null),
    add constraint contract_document_signature_finished_check check (
        signature_finished_at is null
        or (signature_client_signed_at is not null and signature_driver_signed_at is not null)),
    add constraint contract_document_cancel_reason_check check (
        cancel_reason in ('CLIENT_REFUSED', 'DRIVER_REFUSED', 'SIGNATURE_EXPIRED', 'SLOT_TAKEN', 'ADMIN_CANCELLED')),
    add constraint contract_document_cancelled_check check (
        (cancel_reason is null) = (cancelled_at is null)),
    add constraint contract_document_refusal_reason_check check (
        refusal_reason in ('FOUND_ANOTHER_TRANSPORT', 'NO_LONGER_NEEDED', 'DISAGREE_WITH_TERMS', 'WRONG_CONTRACT_DATA', 'NO_SEATS', 'CANNOT_SERVE_ROUTE', 'OTHER')),
    -- "is true" because a check also passes when its expression is null.
    add constraint contract_document_refusal_check check (
        refusal_reason is null or (cancel_reason in ('CLIENT_REFUSED', 'DRIVER_REFUSED')) is true),
    add constraint contract_document_refusal_note_check check (
        refusal_note is null or (refusal_reason = 'OTHER') is true);

create unique index contract_document_signature_provider_document_key
    on contract_document (signature_provider_document_id, signature_provider)
    where signature_provider_document_id is not null;

create index contract_document_awaiting_signature_idx on contract_document (signature_sent_at)
    where signature_sent_at is not null and cancel_reason is null and signature_finished_at is null;

comment on column contract_document.signature_send_job_token is
    'Token of the last job that sends this document for signature, used to find its failure and replay it.';
comment on column contract_document.signature_send_failure_code is
    'Classified reason why sending this document for signature gave up. Cleared on retry or sending.';
comment on column contract_document.signature_send_failed_at is
    'When sending this document for signature last gave up. Cleared on retry or sending.';
comment on column contract_document.signature_provider_document_id is
    'The document at the e-signature provider. Written once, together with the signature ids and links, when the document is sent.';
comment on column contract_document.signature_sandbox is
    'Whether the provider document was created in sandbox, with no legal value.';
comment on column contract_document.signed_pdf_media_id is
    'The PDF with both signatures, the one the parties open. The original PDF stays in pdf_media_id.';
comment on column contract_document.pades_media_id is
    'The PAdES file, kept as technical proof and served by no route.';
comment on column contract_document.signature_last_reconciled_at is
    'When the expiry sweep last read this document at the provider, so one it cannot read does not hold the others back.';
comment on column contract_document.signature_document_missing_at is
    'When the provider last answered that the document does not exist. Null again once it is there.';
comment on column contract_document.cancel_reason is
    'Why the signing fell. Null for a contract cancelled before signing existed.';
comment on column contract_document.refusal_note is
    'Free text of a refusal with reason OTHER. Only Vanep reads it.';

create table signature_webhook_event (
    id                   bigint      generated always as identity primary key,
    provider             varchar(16) not null,
    event_id             varchar(64) not null,
    event_type           varchar(48) not null,
    provider_document_id varchar(64) not null,
    received_at          timestamptz not null,
    processed_at         timestamptz,
    constraint signature_webhook_event_provider_check check (provider in ('AUTENTIQUE')),
    constraint signature_webhook_event_key unique (provider, event_id)
);

create index signature_webhook_event_pending_idx on signature_webhook_event (provider_document_id)
    where processed_at is null;

comment on table signature_webhook_event is
    'Each e-signature provider event received, recorded once. The payload is not stored: it carries the CPF, IP and location of who signs. No soft delete: it is a delivery record.';
