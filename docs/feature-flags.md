# Feature flags

Uma feature flag libera uma funcionalidade em tempo de execução, sem deploy. Usamos o [Togglz](https://www.togglz.org/), com o estado no Postgres. As regras de uso (quando criar, como remover) estão na regra 58 da [constituição](../constitution.md).

**Toda flag nasce desligada.** Uma flag sem linha na tabela `feature_flag` está desligada.

## Criar e usar uma flag

1. Declare a constante no enum `FeatureFlag` (`br.com.vanep.featureflag.enums`).
2. Proteja a funcionalidade no `@Service` com `featureFlags.requireEnabled(FeatureFlag.MINHA_FLAG)`. Com a flag desligada, a API responde 404 com `code` `feature_flag.disabled`.
3. No app, declare a flag com o mesmo nome. O app lê todas em `GET /api/feature-flags`, já resolvidas para o usuário logado.
4. Crie no Genwork a task para remover a flag.

### Cheque a flag antes de abrir a transação

`isEnabled`, `isEnabledFor` e `requireEnabled` dão erro se forem chamados dentro de um `@Transactional`. Quando o cache expira, o Togglz pega outra conexão para ler a flag, e sob carga isso esgotaria o pool. Cheque em um `@Service` sem `@Transactional`, que depois chama o transacional:

```java
public ProposalResponseDTO accept(...) {
  featureFlags.requireEnabled(FeatureFlag.MINHA_FLAG);
  return acceptance.accept(...); // outro bean, com @Transactional
}
```

### Funcionalidade que depende do motorista e da família

A flag é resolvida para quem está logado. Com percentual ou lista, o motorista poderia cair no fluxo novo e a família não. Por isso, quando os dois lados participam:

1. **O motorista decide.** A flag é resolvida pelo `uid` dele, mesmo quando quem está logado é a família.
2. **A decisão é gravada uma vez**, no registro que os dois compartilham (a proposta ou o contrato), quando ele é criado.
3. **Os dois apps e o worker seguem o valor gravado**, e não `GET /api/feature-flags`.
4. **Mudar a flag só afeta registros novos.** Quem começou em um fluxo termina nele.

Só ligue a flag quando os dois lados já tiverem a versão do app com a tela nova. Para resolver a flag pelo motorista, use `featureFlags.isEnabledFor(FeatureFlag.MINHA_FLAG, uidDoMotorista)`, também fora de transação.

### Exemplo: `CONTRACT_SIGNATURE`

Libera a assinatura digital do contrato (Autentique). O `ProposalAcceptanceService` resolve a flag pelo motorista quando a família aceita a proposta, e o resultado fica em `contract.digital_signature`. Daí em diante a API e o worker leem essa coluna. A flag só é consultada de novo no reenvio do admin:

- **Contrato aceito com a flag desligada fica aguardando o envio.** Ligar a flag não envia nenhum sozinha: o admin escolhe cada um, pelo `POST /api/contracts/{token}/signature/retry`. Se a flag estiver ligada para o motorista, a coluna passa a `true` e o contrato é enviado; senão, responde 409 (`contract.signature.disabled`).
- **Só as duas partes assinam.** O `PATCH` do admin para `SIGNED` responde sempre 409 (`contract.signature.required`), com a flag ligada ou não.
- **O app descobre pelo link de assinatura.** O status `NOT_SENT` é o mesmo nos dois casos; `GET /api/contracts/{token}/signature-link` responde 409 `contract.signature.disabled` quando o contrato não tem assinatura digital.
- **Desligar a flag não para os contratos em andamento.** Para parar um deles, o admin cancela o contrato.

### Flag que depende de configuração

Se a funcionalidade precisa de algo no `.env`, implemente `FeatureFlagActivationGuard`. O `PUT` que liga a flag chama o guard, que recusa enquanto faltar a configuração; desligar é sempre aceito. A `CONTRACT_SIGNATURE` responde 409 (`contract.signature.not_configured`) sem o `AUTENTIQUE_API_TOKEN` ou, em produção, sem o `AUTENTIQUE_WEBHOOK_SECRETS`. A API e o worker também chamam o guard ao subir: com a flag ligada e sem a configuração, eles não sobem.

## Ligar e desligar

Só pelo admin, em `PUT /api/feature-flags/settings/{name}` (permissão `update_feature_flag`). O corpo substitui a configuração inteira da flag. `GET /api/feature-flags/settings` (`list_feature_flags`) mostra o estado atual.

Outros processos, como o worker, podem levar até 10 segundos para ver a mudança, por causa do cache (`VANEP_FEATURE_FLAG_CACHE_SECONDS`). O mínimo é 1: com `0`, o cache nunca expira.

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
| `{"enabled":false,"percentage":25}` | `0` | `gradual` | `percentage=25` |

- **`gradual`:** o Togglz calcula um hash do `uid` do usuário com o nome da flag e vê se cai dentro do percentual. A mesma pessoa recebe sempre a mesma resposta, sem gravar nada por usuário.
- **`username`:** apesar do nome, a comparação é com o `uid` do usuário (o `token` público), não com nome ou e-mail.
- **Desligada:** com `feature_enabled` em `0`, a flag fica desligada para todos, mesmo com uma estratégia gravada. Para desligar sem perder a regra, mande-a junto, como o painel faz; só `{"enabled":false}` apaga a regra.
- **Uma estratégia por flag:** percentual e lista juntos respondem 400 (`feature_flag.rollout.conflict`).
- **Lista vazia ou campo desconhecido:** respondem 400, para um erro de digitação não ligar a flag para todos. Para liberar para todos, mande só `{"enabled":true}`.
- **Valores fixos:** `gradual` e `username` são constantes do Togglz (`GradualActivationStrategy.ID` e `UsernameActivationStrategy.ID`), usadas no `FeatureFlagMapper`. Para adotar outra estratégia, atualize também o `CHECK` da coluna em uma nova migration.

## Limitação no worker

No worker não há usuário logado, então uma flag com `gradual` ou `username` fica desligada ali. Decida a flag na requisição e grave o resultado no job.
