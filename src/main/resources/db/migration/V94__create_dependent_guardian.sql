create table dependent_guardian (
    id                   bigint generated always as identity primary key,
    token                varchar(32)  not null,
    dependent_id         bigint       not null references dependent (id),
    client_id            bigint       references client (id),
    code                 varchar(16)  not null,
    status               varchar(24)  not null,
    expires_at           timestamptz  not null,
    can_edit_school_days boolean      not null default false,
    can_edit_details     boolean      not null default false,
    can_view_contract    boolean      not null default false,
    accepted_at          timestamptz,
    approved_at          timestamptz,
    created_at           timestamptz  not null default now(),
    updated_at           timestamptz  not null default now(),
    deleted_at           timestamptz
);

create unique index dependent_guardian_token_active_key
    on dependent_guardian (token) where deleted_at is null;

create unique index dependent_guardian_code_active_key
    on dependent_guardian (code) where deleted_at is null;

-- One secondary guardian per dependent, counting a pending invite.
create unique index dependent_guardian_dependent_active_key
    on dependent_guardian (dependent_id) where deleted_at is null;

create index dependent_guardian_client_idx
    on dependent_guardian (client_id) where deleted_at is null;
