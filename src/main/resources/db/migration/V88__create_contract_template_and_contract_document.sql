create table contract_template (
    id            bigint       generated always as identity primary key,
    contract_type varchar(16)  not null,
    version       integer      not null,
    status        varchar(16)  not null,
    resource_path varchar(255) not null,
    body_sha256   char(64)     not null,
    published_at  timestamptz  not null,
    constraint contract_template_type_check check (contract_type in ('CONTRACT', 'AMENDMENT', 'RENEWAL')),
    constraint contract_template_status_check check (status in ('PUBLISHED', 'ARCHIVED')),
    constraint contract_template_version_check check (version > 0),
    constraint contract_template_body_sha256_check check (body_sha256 ~ '^[0-9a-f]{64}$')
);

create unique index contract_template_type_version_key on contract_template (contract_type, version);

create unique index contract_template_published_key on contract_template (contract_type)
    where status = 'PUBLISHED';

comment on table contract_template is
    'The versions of the contract text. The text itself is the file at resource_path, in the repository; a published version is never edited (body_sha256 is checked before every generation) and a new text is a new version, published by a migration that archives the previous one. No soft delete: a version is archived, never removed.';

insert into contract_template (contract_type, version, status, resource_path, body_sha256, published_at)
values ('CONTRACT', 1, 'PUBLISHED', 'templates/contract/contract-v1.html',
        '0e99305132b26a434ae7e5a9111a919d87f5395dbcea6902ceebbb1b1ffa5918', now());

create table contract_document (
    id                   bigint      generated always as identity primary key,
    contract_id          bigint      not null references contract (id),
    contract_template_id bigint      not null references contract_template (id),
    terms_snapshot       jsonb       not null,
    status               varchar(16) not null,
    pdf_media_id         bigint      references media_file (id),
    pdf_sha256           char(64),
    rendered_at          timestamptz,
    render_job_token     varchar(32) not null,
    failure_code         varchar(32),
    failed_at            timestamptz,
    created_at           timestamptz not null default now(),
    constraint contract_document_contract_key unique (contract_id),
    constraint contract_document_status_check check (status in ('PENDING', 'READY', 'FAILED')),
    constraint contract_document_failure_code_check check (
        failure_code is null
        or failure_code in ('TEMPLATE_CHANGED', 'RENDER_FAILED', 'STORAGE_FAILED', 'UNKNOWN')),
    constraint contract_document_ready_check check (
        (status = 'READY' and pdf_media_id is not null and pdf_sha256 is not null and rendered_at is not null)
        or (status <> 'READY' and pdf_media_id is null and pdf_sha256 is null and rendered_at is null)),
    constraint contract_document_failed_check check (
        (status = 'FAILED' and failure_code is not null and failed_at is not null)
        or (status <> 'FAILED' and failure_code is null and failed_at is null)),
    constraint contract_document_pdf_sha256_check check (
        pdf_sha256 is null or pdf_sha256 ~ '^[0-9a-f]{64}$'),
    constraint contract_document_terms_snapshot_check check (
        terms_snapshot ?& array['version', 'contractToken', 'client', 'driver', 'vehicle', 'credentials', 'items', 'terms', 'proposal', 'consent', 'generatedAt'])
);

create index contract_document_not_ready_idx on contract_document (status)
    where status <> 'READY';

create unique index contract_document_pdf_media_key on contract_document (pdf_media_id)
    where pdf_media_id is not null;

comment on table contract_document is
    'Proof of a contract generated from an accepted proposal: the template version and terms snapshot are written once on acceptance with status PENDING; a worker prints the PDF and moves it to READY (final) or FAILED. Nothing is regenerated from the live registry. The contract created by an admin has none. No soft delete: a removed contract keeps it for when it is restored.';
comment on column contract_document.terms_snapshot is
    'Everything the PDF shows: both parties, the van, the school transport credentials, each item with its full pickup address and slots, the terms, the proposal reference and the parental consent moment (LGPD art. 14).';
comment on column contract_document.status is
    'Printing lifecycle: PENDING while queued, READY (final) once the PDF and its hash are stored, FAILED once the job queue gives up.';
comment on column contract_document.render_job_token is
    'Token of the GENERATE_CONTRACT_PDF job currently responsible for printing this document, used to replay from failed_jobs.';

comment on column proposal.adjustment_policy is
    'AdjustmentPolicy, a closed menu shared with the contract. The values are provisional until the legal review.';
comment on column proposal.cancellation_policy is
    'CancellationPolicy, a closed menu shared with the contract. The values are provisional until the legal review.';
