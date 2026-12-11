-- With vanep.seed.enabled=false (the default outside the local profile) the seeder never syncs
-- the ADMIN bundle, so this migration grants the user lookup permissions there. They go to no
-- other bundle: the lookup shows the CPF and phone of any account.
--
-- Idempotent: each permission is appended only if the bundle does not have it yet.

update role_permissions
set permissions = permissions || '["list_users"]'::jsonb
where name = 'ADMIN'
  and not permissions @> '["list_users"]'::jsonb;

update role_permissions
set permissions = permissions || '["show_user"]'::jsonb
where name = 'ADMIN'
  and not permissions @> '["show_user"]'::jsonb;
