alter table proposal_adjustment add column answered_at timestamptz;

comment on column proposal_adjustment.answered_at is
    'When the driver kept the terms as they are. A new version answers by superseding the proposal.';
