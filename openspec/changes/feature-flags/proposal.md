## Why

Hoje uma funcionalidade nova só pode ser liberada com deploy, e para todos ao mesmo tempo. As chaves que existem (`vanep.signature.enabled`, `vanep.worker.enabled`) são configuração de ambiente: exigem restart e não distinguem usuário. A VAN-83 pede uma base de feature flags.

## What Changes

- **Togglz** (`togglz-core-spring-boot-starter`) guarda o estado das flags no Postgres (tabela `feature_flag`, migration `V100`), com cache de 10 s.
- `GET /api/feature-flags` (qualquer usuário autenticado): as flags já resolvidas para quem chama. É o que os apps leem.
- `GET /api/feature-flags/settings` (`list_feature_flags`) e `PUT /api/feature-flags/settings/{name}` (`update_feature_flag`): consulta e alteração pelo admin, com liberação para todos, por percentual ou por lista de usuários.
- `FeatureFlagService.requireEnabled(...)`: a funcionalidade desligada responde 404 com `code` `feature_flag.disabled`.
- **Constituição:** regra 58 (toda flag nasce em `false`) e ajuste da regra 3, que mandava feature flag vir do `.env`.

**Fora de escopo:** a primeira flag real (o enum `FeatureFlag` nasce vazio), a tela de admin e flags antes do login.

## Capabilities

### New Capabilities

- `feature-flags`: leitura, administração e aplicação de feature flags em tempo de execução.

## Impact

- **Schema:** tabela nova `feature_flag`; `V100` acrescenta duas permissões ao bundle `ADMIN`. Tokens emitidos antes exigem novo login para enxergá-las.
- **Sem breaking change.** Nenhum endpoint existente muda.
- **Contrato público novo:** os `code` `feature_flag.disabled`, `feature_flag.not_found` e `feature_flag.rollout.conflict`. Em `errors[].code`, os de validação: `feature_flag.enabled.required`, `feature_flag.percentage.invalid`, `feature_flag.user_tokens.empty`, `feature_flag.user_tokens.too_many` e `feature_flag.user_tokens.invalid`.
