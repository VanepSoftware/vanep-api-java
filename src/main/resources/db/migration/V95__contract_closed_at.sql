alter table contract
    add column closed_at timestamptz;

-- Contracts closed before this column only have their last activity to tell when they closed.
update contract
set closed_at = greatest(
    contract.updated_at,
    coalesce(
        (select document.updated_at
         from contract_document document
         where document.contract_id = contract.id),
        contract.updated_at))
where status in ('ENDED', 'TERMINATED', 'CANCELLED', 'SUPERSEDED');

comment on column contract.closed_at is
    'When the contract reached a final status (ENDED, TERMINATED, CANCELLED or SUPERSEDED); null while in progress.';
