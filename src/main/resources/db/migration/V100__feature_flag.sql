-- Schema expected by the Togglz JDBCStateRepository. A flag without a row here is off.
create table feature_flag (
    feature_name varchar(100) primary key,
    feature_enabled integer not null default 0,
    strategy_id varchar(200),
    strategy_params text,
    -- Togglz keeps a flag off, without any error or log, when it does not know the strategy.
    constraint feature_flag_strategy_check
        check (strategy_id is null or strategy_id in ('gradual', 'username'))
);

-- With vanep.seed.enabled=false (the default outside the local profile) the seeder never syncs
-- the ADMIN bundle, so this migration grants the feature flag permissions there.
--
-- Idempotent: each permission is appended only if the bundle does not have it yet.

update role_permissions
set permissions = permissions || '["list_feature_flags"]'::jsonb
where name = 'ADMIN'
  and not permissions @> '["list_feature_flags"]'::jsonb;

update role_permissions
set permissions = permissions || '["update_feature_flag"]'::jsonb
where name = 'ADMIN'
  and not permissions @> '["update_feature_flag"]'::jsonb;
