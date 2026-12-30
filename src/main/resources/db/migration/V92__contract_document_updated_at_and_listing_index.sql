alter table contract_document
    add column updated_at timestamptz not null default now();

-- Backfill from real document and signature lifecycle events; signature_last_reconciled_at is
-- intentionally excluded because periodic sweeps without news are not contract activity.
update contract_document
set updated_at = greatest(
    created_at,
    coalesce(rendered_at, created_at),
    coalesce(failed_at, created_at),
    coalesce(signature_send_failed_at, created_at),
    coalesce(signature_sent_at, created_at),
    coalesce(signature_client_signed_at, created_at),
    coalesce(signature_driver_signed_at, created_at),
    coalesce(signature_finished_at, created_at),
    coalesce(signature_delivery_failed_at, created_at),
    coalesce(signature_document_missing_at, created_at),
    coalesce(cancelled_at, created_at)
);

comment on column contract_document.updated_at is
    'Timestamp of the last document or signature lifecycle change (excludes no-op reconciliation sweeps).';

create index contract_client_driver_status_idx
    on contract (client_driver_id, status) where deleted_at is null;
