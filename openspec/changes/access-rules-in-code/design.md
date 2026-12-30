# VAN-159 — Regras de acesso no código: opções

> **Decisão em aberto.** Este documento registra as opções discutidas, com o que se ganha e o que se perde em cada uma. Nenhuma foi escolhida.

## O problema

Hoje a regra de uma rota pode estar em três lugares:

| Onde | O que decide | Exemplo |
|---|---|---|
| Tabela `role_permissions` | O que cada cargo pode fazer | `hasAuthority('update_vehicle')` |
| `SecurityEvaluator` (`@sec`) e `AssistantSecurityService` | Quem é o dono | `@sec.isVehicleOwner(#token, authentication)` |
| Service | Cargo e dono de parte das rotas | `requireByTokenAndType`, `DependentService.assertOwnership` |

A tabela é editável pelo painel, e isso pode abrir acesso sem ninguém perceber. Editar uma van usa esta regra:

```java
@PreAuthorize("hasAuthority('update_vehicle') or @sec.isVehicleOwner(#token, authentication)")
```

Por causa do `or`, quem tem `update_vehicle` edita **qualquer** van, e o service não confere o dono. O seed não dá essa permissão ao motorista. Se alguém der pelo painel, todo motorista passa a editar a van de qualquer outro.

## As rotas hoje

São 220 rotas, sem contar as 12 de cargos e permissões. Quem pode o quê em cada uma está no [`access.md`](access.md).

| Rotas | Regra atual |
|---|---|
| 74 | Permissão do banco, sem conferir o dono na rota |
| 47 | Permissão do banco junto com a regra de dono |
| 11 | Só dono |
| 77 | `isAuthenticated()`: 23 abertas a qualquer pessoa logada e 54 em que o service confere o cargo |
| 11 | Públicas |

## Opções

Todas usam `@PreAuthorize`, que é o padrão do Spring Security. O Spring não define onde a regra deve morar.

Em qualquer uma, `#token` é o recurso da URL, que quem chama pode trocar. Quem está logado vem do JWT validado, que quem chama não consegue alterar.

### 1. Manter a tabela `role_permissions`

- **Ganha:** nenhum trabalho. Um cargo novo pode ser criado sem publicar código.
- **Perde:** o problema acima continua. Cada permissão nova pede uma migration, e o acesso real pode ser diferente em cada ambiente.

### 2. Mapa de permissões no código

As permissões de cada cargo saem do banco e vão para uma classe, `UserTypePermissions`. É o modelo das PRs fechadas (#446, #447, #448 e vanep-frontend#100).

```java
@PreAuthorize("hasAuthority('update_vehicle') or @sec.isVehicleOwner(#token, authentication)") // igual a hoje
```

- **Ganha:** nenhuma rota muda, o código já existe e um arquivo mostra o que cada cargo pode.
- **Perde:** continua sendo o modelo de `role_permissions`, só que em outro lugar. `update_vehicle` segue querendo dizer "pode editar todas", sem o nome avisar.

### 3. Policy por recurso, com cargo e dono

Toda regra de um recurso fica em uma classe, com um método por ação.

```java
public boolean update(String vehicleToken) {
  return caller.isAdmin() || isOwner(vehicleToken);
}
```

Há dois jeitos de chamar:

```java
@PreAuthorize("@vehicleAccessPolicy.update(#token, authentication)") // 3a: recebe quem está logado
@PreAuthorize("@vehicleAccess.update(#token)")                       // 3b: a classe descobre sozinha
@PreAuthorize("@vehicleAccess.list()")                               // 3b, sem um recurso específico
```

- **Ganha:** a regra inteira em um lugar e um jeito só de escrever. É mais difícil esquecer o dono, porque ele aparece ao lado do cargo.
- **Perde:** é a que mais muda rotas (186) e cria cerca de 20 classes, várias só para dizer "é admin". Para saber quem entra, é preciso abrir a classe.
- **3a ou 3b:** a 3a deixa explícito de onde vem o usuário, mas repete `authentication` em todas as rotas. A 3b é mais curta e fácil de testar, mas precisa de um componente que leia o usuário logado. No WebSocket das conversas, o usuário vem da conexão e tem que ser passado nas duas.
- **Nome:** o projeto já tem 32 classes `*Policy` com regras de negócio. As de acesso seriam `VehicleAccessPolicy` ou `VehicleAccess`.

### 4. `hasRole` para cargo, policy só quando há dono

```java
@PreAuthorize("hasRole('ADMIN')")
@PreAuthorize("hasAnyRole('CLIENT', 'DRIVER')")
@PreAuthorize("@vehicleAccess.update(#token)")
```

`hasRole` aceita um cargo só; para mais de um, é `hasAnyRole`. O token já traz os cargos.

- **Ganha:** menos classes que a 3, e a rota que só depende do cargo se explica sozinha.
- **Perde:** a regra de um recurso fica dividida entre a rota e a policy, e quem cria a rota precisa saber qual usar. Um cargo novo mexe em cada rota.

### 5. `hasRole` para cargo, dono no service

```java
@PreAuthorize("hasAnyRole('ADMIN', 'DRIVER')") // rota: só o cargo

assertOwnership(callerUid, vehicle);           // service: o dono
```

Dependentes já funcionam assim.

- **Ganha:** nenhuma classe de acesso, e uma busca a menos no banco, porque o recurso já foi carregado.
- **Perde:** nada na rota avisa que falta conferir o dono, e um teste que lê as rotas não enxerga isso. O que está no `@sec` teria que ir para os services. Uma tarefa interna, sem usuário logado, precisa de um jeito de pular a checagem.

### 6. `hasRole` para cargo, dono no `SecurityEvaluator`

```java
@PreAuthorize("hasRole('ADMIN') or @sec.isVehicleOwner(#token, authentication)")
```

- **Ganha:** troca só a parte que vem do banco. Nenhuma classe nova, e a regra é lida inteira na linha da rota.
- **Perde:** a regra não fica em um lugar só: em dependentes e em outras rotas, o dono continua no service. O `SecurityEvaluator`, com 230 linhas e 14 repositories, continua crescendo.

### 7. `PermissionEvaluator` do Spring

```java
@PreAuthorize("hasPermission(#token, 'Vehicle', 'update')")
```

- **Ganha:** é a peça que o Spring oferece para permissão por objeto.
- **Perde:** todas as rotas caem em uma classe central, que escolhe a regra a partir de textos (`'Vehicle'`, `'update'`). Não separa por recurso sozinha.

### 8. Anotação própria

```java
@Authorize(policy = VehicleAccess.class, action = "update")
```

- **Ganha:** a classe é conferida pelo compilador, e a rota fica mais fácil de ler.
- **Perde:** a ação continua sendo texto, o `token` é descoberto por convenção, e o projeto passa a manter código próprio de segurança.

`hasRole` sozinho não está na lista porque não confere o dono: `hasRole('DRIVER')` em `/vehicles/{token}` deixaria qualquer motorista editar qualquer van.

## Comparação

| Opção | Cargo fica | Dono fica | Rotas que mudam | Classes novas |
|---|---|---|---|---|
| 1. Manter a tabela | Banco | Como hoje | 0 | 0 |
| 2. Mapa no código | Uma classe | Como hoje | 0 | 1 |
| 3. Policy com tudo | Policy | Policy | 186 | ~20 |
| 4. `hasRole` e policy | Rota | Policy | 132 | Uma por recurso com dono |
| 5. `hasRole` e service | Rota | Service | 132 | 0 |
| 6. `hasRole` e `@sec` | Rota | Como hoje | 121 | 0 |
| 7. `PermissionEvaluator` | Classe central | Classe central | Até 186 | 1 ou mais |
| 8. Anotação própria | Policy | Policy | 186 | ~20 e a anotação |

Nas opções 4, 5 e 6, a conta não inclui as 77 rotas `isAuthenticated()`, que podem ficar como estão.

## O que vale para qualquer opção, menos a 1

- **Quem consegue fazer algo hoje continua conseguindo, e ninguém ganha acesso.**
- `users.type` continua dizendo o cargo de cada pessoa. As tabelas `roles` e `role_permissions` e as telas Cargos e Permissões do painel saem.
- **Admin não entra em tudo.** Hoje ele não lê mensagens de uma conversa, não assina contrato e não bloqueia vínculo.
- Regra de negócio, como "placa repetida" e "motorista não aprovado", continua no service. Em uma lista, a consulta traz só os registros da pessoa.
- Cinco pontos do código leem uma permissão fora das rotas e mudam junto, menos na opção 2: `ContractViewerPolicy`, a exclusão de documento do motorista e da van, e a exclusão e a restauração de CNH.

## Testes, em qualquer opção

1. **Por cargo:** chama cada rota como admin, dono, outra pessoa do mesmo cargo, os outros cargos e sem login. Passa antes e depois da troca.
2. **Leitura das rotas:** a regra é um texto que o Java não confere. O teste falha se uma rota ficar sem regra ou chamar um método que não existe. Nas opções 4, 5 e 6, também falha se uma rota com `{token}` liberar quem não é admin sem conferir o dono, a não ser que esteja em uma lista de exceções.
3. **Token alterado:** trocar o cargo no JWT sem reassinar responde `401`.

## O que pesa na escolha

- **Constituição.** A regra 22 manda conferir o dono no `@sec` e proíbe uma classe de segurança por feature. As opções 3, 4, 5, 7 e 8 exigem mudar essa regra. A 6 só muda o exemplo dela. Em todas, menos a 1, a regra 21 passa a dizer que a regra de acesso fica no código.
- **VAN-93 (#399, #400 e #401).** Mexe no acesso de dependentes. Uma opção que tire essa regra do service precisa esperar essas PRs.
- **Códigos de erro (regra 57).** Se o cargo ou o dono sair do service, `user.type.forbidden` e `dependent.forbidden` viram `auth.forbidden`, com o mesmo `403`. Hoje nenhuma tela do app trata esses dois.
- **Cargos internos no futuro**, como suporte ou financeiro. Com poucos cargos fixos, perguntar pelo cargo é mais simples. Com muitos, permissões (opções 1 e 2) evitam mexer em cada regra.

## Para decidir

- [ ] Qual opção seguir. Se for a 3, também 3a ou 3b e o nome das classes.
- [ ] Se qualquer motorista deve continuar lendo as avaliações de todos os clientes (`GET /client-ratings`). É assim hoje.
