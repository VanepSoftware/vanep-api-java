-- Contracts are only generated when a guardian accepts a proposal; admin direct creation was
-- removed. Strip the retired permission from every bundle and drop any leftover notifications of
-- the removed CONTRACT_CREATED type so enum deserialization stays valid.

update role_permissions
set permissions = permissions - 'create_contract'
where permissions ? 'create_contract';

delete from notification
where type = 'CONTRACT_CREATED';
