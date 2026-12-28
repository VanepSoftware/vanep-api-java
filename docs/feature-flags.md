# Feature flags

Uma feature flag libera uma funcionalidade em tempo de execução, sem deploy. Usamos o [Togglz](https://www.togglz.org/), com o estado no Postgres. As regras de uso (quando criar, como remover) estão na regra 58 da [constituição](../constitution.md).

**Toda flag nasce desligada.** Uma flag sem linha na tabela `feature_flag` está desligada.

## Criar e usar uma flag

1. Declare a constante no enum `FeatureFlag` (`br.com.vanep.featureflag.enums`).
2. Proteja a funcionalidade no `@Service` com `featureFlags.requireEnabled(FeatureFlag.MINHA_FLAG)`. Com a flag desligada, a API responde 404 com `code` `feature_flag.disabled`.
3. No app, declare a flag com o mesmo nome. O app lê todas em `GET /api/feature-flags`, já resolvidas para o usuário logado.
4. Crie no Genwork a task para remover a flag.

## Ligar e desligar

Só pelo admin, em `PUT /api/feature-flags/settings/{name}` (permissão `update_feature_flag`). O corpo substitui a configuração inteira da flag. `GET /api/feature-flags/settings` (`list_feature_flags`) mostra o estado atual.

Outros processos, como o worker, podem levar até 10 segundos para ver a mudança, por causa do cache (`VANEP_FEATURE_FLAG_CACHE_SECONDS`).

## A tabela `feature_flag`

O Togglz define o formato da tabela, inclusive o nome das colunas. O endpoint acima preenche tudo; não é preciso editar à mão.

| Coluna | O que guarda |
|---|---|
| `feature_name` | O nome da constante no enum |
| `feature_enabled` | Liga/desliga geral: `1` ou `0` |
| `strategy_id` | **Para quem** a flag está ligada: a regra de liberação. Só aceita `gradual`, `username` ou vazio (`null`), que vale para todos |
| `strategy_params` | Os dados dessa regra, um `chave=valor` por linha |

O que cada pedido do admin grava:

| Corpo do `PUT` | `feature_enabled` | `strategy_id` | `strategy_params` |
|---|---|---|---|
| `{"enabled":true}` | `1` | vazio | vazio |
| `{"enabled":true,"percentage":25}` | `1` | `gradual` | `percentage=25` |
| `{"enabled":true,"userTokens":["abc","def"]}` | `1` | `username` | `users=abc,def` |
| `{"enabled":false}` | `0` | vazio | vazio |

- **`gradual`:** o Togglz calcula um hash do `uid` do usuário com o nome da flag e vê se cai dentro do percentual. A mesma pessoa recebe sempre a mesma resposta, sem gravar nada por usuário.
- **`username`:** apesar do nome, a comparação é com o `uid` do usuário (o `token` público), não com nome ou e-mail.
- **Desligada:** com `feature_enabled` em `0`, a estratégia é ignorada.
- **Uma estratégia por flag:** percentual e lista juntos respondem 400 (`feature_flag.rollout.conflict`).
- **Lista vazia ou campo desconhecido:** respondem 400, para um erro de digitação não ligar a flag para todos. Para liberar para todos, mande só `{"enabled":true}`.
- **Valores fixos:** `gradual` e `username` são constantes do Togglz (`GradualActivationStrategy.ID` e `UsernameActivationStrategy.ID`), usadas no `FeatureFlagMapper`. Para adotar outra estratégia, atualize também o `CHECK` da coluna em uma nova migration.

## Limitação no worker

No worker não há usuário logado, então uma flag com `gradual` ou `username` fica desligada ali. Decida a flag na requisição e grave o resultado no job.
