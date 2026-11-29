-- VAN-119: remove o conceito de dependente padrao (RN12).
drop index if exists dependent_default_per_client_key;

alter table dependent drop column is_default;
