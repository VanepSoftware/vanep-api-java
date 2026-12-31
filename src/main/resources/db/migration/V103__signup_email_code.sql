create table signup_email_code (
    id              bigint generated always as identity primary key,
    email           varchar(255) not null,
    code_hash       varchar(64)  not null,
    failed_attempts integer      not null default 0,
    expires_at      timestamptz  not null,
    consumed_at     timestamptz,
    created_at      timestamptz  not null default now()
);

create index idx_signup_email_code_email_created on signup_email_code (email, created_at);
create index idx_signup_email_code_created on signup_email_code (created_at);
