alter table contract add column digital_signature boolean not null default false;

update contract
set digital_signature = true
where id in (
    select document.contract_id
    from contract_document document
    where document.signature_send_job_token is not null
       or document.signature_provider_document_id is not null
);
