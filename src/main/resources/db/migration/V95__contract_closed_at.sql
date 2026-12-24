alter table contract
    add column closed_at timestamptz;

comment on column contract.closed_at is
    'When the contract reached a final status (ENDED, TERMINATED, CANCELLED or SUPERSEDED); null while in progress.';
