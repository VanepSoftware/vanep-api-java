alter table service_request
    add column withdrawal_reason varchar(32),
    add constraint service_request_withdrawal_reason_check
        check (withdrawal_reason in ('CONTRACTED_ELSEWHERE')),
    add constraint service_request_withdrawal_reason_status_check
        check (withdrawal_reason is null or status = 'WITHDRAWN');

comment on column service_request.withdrawal_reason is
    'Why the request was withdrawn automatically, when not withdrawn by the client.';

alter table contract_document
    drop constraint contract_document_cancel_reason_check,
    add constraint contract_document_cancel_reason_check check (
        cancel_reason in ('CLIENT_REFUSED', 'DRIVER_REFUSED', 'SIGNATURE_EXPIRED',
                          'SLOT_TAKEN', 'ADMIN_CANCELLED', 'CONTRACTED_ELSEWHERE'));
