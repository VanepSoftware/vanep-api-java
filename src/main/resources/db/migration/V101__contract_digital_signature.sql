-- Whether the contract is signed digitally, decided by the driver's CONTRACT_SIGNATURE flag when the
-- contract is created. Changing the flag later never changes an existing contract.
alter table contract add column digital_signature boolean not null default false;

-- Contracts already on their way to the provider stay there; the others keep the manual path.
update contract
set digital_signature = true
where id in (
    select document.contract_id
    from contract_document document
    where document.signature_send_job_token is not null
       or document.signature_provider_document_id is not null
);
