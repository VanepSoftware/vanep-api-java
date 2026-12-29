alter table service_request rename column decline_reason to decline_note;

alter table service_request
    add column decline_reason varchar(32),
    add column opened_at timestamptz,
    add constraint service_request_decline_reason_check
        check (decline_reason in ('NO_SEATS', 'OUT_OF_ROUTE', 'SCHEDULE_MISMATCH',
                                  'CANNOT_MEET_PRICE', 'OTHER')),
    add constraint service_request_decline_reason_status_check
        check (decline_reason is null or status = 'DECLINED');

comment on column service_request.decline_reason is
    'ServiceRequestDeclineReason given by the driver on DECLINED. Null when the driver blocked the client or declined before the reason became a closed list.';
comment on column service_request.decline_note is
    'Optional message of the driver on DECLINED.';
comment on column service_request.opened_at is
    'First time the driver opened the request. Written once.';

alter table proposal rename column decline_reason to decline_note;

alter table proposal
    add column decline_reason varchar(32),
    add constraint proposal_decline_reason_check
        check (decline_reason in ('PRICE_TOO_HIGH', 'SCHEDULE_MISMATCH', 'CHOSE_ANOTHER_DRIVER',
                                  'NO_LONGER_NEEDED', 'OTHER')),
    add constraint proposal_decline_reason_status_check
        check (decline_reason is null or status = 'DECLINED');

comment on column proposal.decline_reason is
    'ProposalDeclineReason given by the client on DECLINED. Null when the request was withdrawn instead or the proposal was declined before the reason became a closed list.';
comment on column proposal.decline_note is
    'Optional message of the client on DECLINED.';
comment on table proposal is
    'Immutable, versioned answer of a driver to a service_request. Only status, accepted_at, decline_reason, decline_note and resulting_contract_id are written after creation.';
