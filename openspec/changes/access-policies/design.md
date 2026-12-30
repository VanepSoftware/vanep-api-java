# VAN-159 — Acesso decidido por policies

## Por que

Hoje a regra de acesso de uma rota pode estar em três lugares:

| Onde | O que decide | Exemplo |
|---|---|---|
| Tabela `role_permissions` | O que cada cargo pode fazer | `hasAuthority('create_country')` |
| `SecurityEvaluator` (`@sec`) e `AssistantSecurityService` | Quem é o dono | `@sec.isVehicleOwner(#token, authentication)` |
| Dentro do service | Cargo e dono das rotas `isAuthenticated()` | `requireByTokenAndType`, `DependentService.assertOwnership` |

A tabela é editável pelo painel, cada permissão nova pede uma migration, e nada disso é necessário: os cargos são quatro e fixos (`UserType`).

## O que muda

A regra inteira de cada recurso, cargo e dono, fica em uma classe no código. No fim, saem `roles`, `role_permissions`, `PermissionEnum`, `@sec` e o claim `permissions`.

**Quem consegue fazer algo hoje continua conseguindo, e ninguém ganha acesso.** O retrato de hoje está em [`access.md`](access.md). O que muda é a resposta de algumas recusas (D6).

## Como fica o código

```java
@PatchMapping("/{token}")
@PreAuthorize("@vehicleAccessPolicy.update(#token, authentication)")
public VehicleResponseDTO update(@PathVariable String token, ...) { ... }
```

```java
@Component
public class VehicleAccessPolicy {

  public boolean list(Authentication authentication) {
    return SecurityHelper.isAdmin(authentication);
  }

  public boolean update(String vehicleToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication) || isOwner(vehicleToken, authentication);
  }

  boolean isOwner(String vehicleToken, Authentication authentication) {
    return SecurityHelper.isDriver(authentication)
        && SecurityHelper.isCaller(
            authentication, vehicles.findDriverUserTokenByVehicleToken(vehicleToken));
  }
}
```

- **`#token`** é o identificador do recurso, da URL. Quem chama pode trocá-lo, e a checagem de dono recusa.
- **`authentication`** é quem está logado, montado pelo Spring a partir do JWT já validado. Quem chama não consegue alterá-lo.

## Decisões

### D1. Uma classe `<Recurso>AccessPolicy` por recurso, em `<feature>.policy`

O sufixo é `AccessPolicy`, e não `Policy`, porque o projeto já tem 32 classes `*Policy` com regras de negócio (`TripTransitionPolicy`, `ProposalAcceptancePolicy`). O nome do bean é o padrão do Spring.

O parâmetro da policy leva o nome do recurso (`vehicleToken`), para não ser confundido com o JWT.

### D2. Um método por ação, com o verbo do controller

`create`, `list`, `show`, `update`, `delete`, `restore` e as ações próprias (`approve`, `pause`). Rotas com a mesma regra usam o mesmo método: enviar a foto da van é `update`.

### D3. A policy pergunta pelo cargo, não por uma permissão

Com quatro cargos fixos, uma lista de permissões separada só divide a regra em dois lugares. Se um dia existirem cargos internos (suporte, financeiro), a mudança fica dentro das policies.

O cargo vem da authority `ROLE_*`, que já nasce do `users.type` no token. O token não muda até a PR 15.

### D4. Admin não entra em tudo

Nenhuma base comum libera o admin automaticamente. Hoje ele não lê mensagens de uma conversa, não assina contrato e não bloqueia vínculo. Cada método diz se ele entra.

### D5. O que não é acesso continua no service

- Estado e prazo: `driver.not_approved`, `client_driver.unblock.not_blocker`.
- Filtro de listagem: a policy libera a chamada, e a consulta traz só os registros da pessoa. Quando a mesma rota lista tudo para o admin, o controller passa ao service o resultado de um método da policy (`listAll`).
- Validação dos campos.

### D6. O que muda nas recusas

| Caso | Hoje | Depois |
|---|---|---|
| Cargo errado em rota `isAuthenticated()` | `403 user.type.forbidden` ou `contract.me.not_party_role` | `403 auth.forbidden` |
| Dependente de outra pessoa | `403 dependent.forbidden` | `403 auth.forbidden` |
| Admin sem perfil de motorista ou cliente em rota só deles | `400`, `403` ou `404`, conforme a rota | `403 auth.forbidden` |
| Cargo errado com corpo inválido | `400` da validação | `400`, igual: a validação roda antes |
| Recurso que não existe, rota com `@sec` | `403` para quem não é admin | igual |
| Dependente que não existe | `404 dependent.not_found` | igual: a policy deixa passar e o service responde |

Pela regra 57, um `code` é contrato público. No app, `user.type.forbidden` e `dependent.forbidden` estão declarados, mas nenhuma tela os trata. `client.profile.not_found` é tratado e **não muda**. Cada PR confere de novo antes de trocar.

### D7. Rota aberta a qualquer pessoa logada continua com `isAuthenticated()`

São 23, como `/user/me`, cidades e notificações. Uma policy que só devolve `true` não acrescenta nada.

### D8. A regra 22 da constituição muda

Ela mandava centralizar o dono em `@sec` e proibia uma classe por feature, porque antes cada uma repetia a mesma busca. O `@sec` resolveu isso, mas já depende de 14 repositories e só cobre metade da regra.

O risco de repetição é tratado com `SecurityHelper.isCaller(authentication, ownerUserToken)`: a policy só diz de onde vem o dono.

A regra nova já vale para rota nova. As que existem seguem com `hasAuthority` e `@sec` até a PR do seu grupo.

### D9. Migração por recurso, sem modo sombra

`hasAuthority`, `@sec` e policies funcionam juntos, então cada PR troca um grupo e pode ser revertida sozinha. A segurança vem do teste por cargo: ele é escrito e passa **com a regra antiga**, e depois passa igual com a policy.

### D10. O painel não recebe a lista de permissões

Só admin entra no painel, então esconder botões por permissão não muda nada hoje. A PR 14 só remove as telas Cargos e Permissões.

## Testes

1. **Referências (`AccessPolicyReferenceTest`, PR 1).** O nome do método fica em um texto dentro do `@PreAuthorize`, e o compilador não o confere. O teste lê todas as rotas e falha se:
   - a policy, o método ou um `#parametro` não existir;
   - uma rota não tiver regra e não estiver na lista das 11 públicas;
   - uma rota usar a regra antiga sem estar na lista `PENDING`, que começa com 186 e só pode diminuir.
2. **Matriz por cargo (`<Recurso>AccessMatrixTest`).** Chama cada rota como admin, dono, outra pessoa do mesmo cargo, os outros cargos e sem login. É a resposta para "o que o motorista pode fazer?", tirada do código real.
3. **Unitário da policy**, com Mockito, para os casos de dono.
4. **Token alterado (PR 1).** Trocar o `user_type` ou o `roles` sem reassinar responde `401`.

A matriz confere a recusa pelo `code`, não só pelo status, porque um `403` também pode ser regra de negócio.

## Riscos

| Risco | Tratamento |
|---|---|
| Uma troca abre ou fecha acesso sem querer | A matriz passa antes e depois, no mesmo PR |
| `role_permissions` de staging diferente do seed: a policy mudaria o acesso real | Rodar a consulta das tarefas antes da PR 2 |
| Conflito com a VAN-93 (#399, #400 e #401), que mexe no acesso de dependentes | Dependentes é o último recurso, depois delas. O responsável secundário entra na policy |
| Pelo menos 37 classes de teste montam o usuário com permissões | Cada PR troca só os testes do seu grupo, com um helper da PR 1 |
| Cargo alterado só vale quando o token expira (15 min) | Já é assim. Fora do escopo |

## Fora do escopo

- Mudar quem pode fazer o quê. **Para decidir depois:** qualquer motorista lê as avaliações de todos os clientes (`GET /client-ratings`).
- Trocar `403` por `404` para esconder que o recurso existe.
- Cargos novos.

## Grafo

```
PR 1 base ─ PR 2 avaliações (piloto) ─┬─ PR 3 a 12, um grupo por PR ─┐
                                      └─ PR 13 dependentes ──────────┼─ PR 15 limpeza ─ PR 16 banco
            VAN-93 (#399 a #401) ───────┘                            │
PR 14 painel ────────────────────────────────────────────────────────┘
```
