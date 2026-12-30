# VAN-159 — Regras de acesso no código

> **Decidido:** `hasRole` quando a rota depende só do cargo, e uma policy por recurso quando depende de quem é o dono. As tabelas `roles` e `role_permissions` [saem](#tabelas-de-cargos) no fim da migração.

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

## A decisão

| A rota | Usa | Exemplo |
|---|---|---|
| Recebe o identificador de um recurso no caminho da URL e aceita quem não é admin | Policy | `@vehicleAccess.update(#token, authentication)` |
| Depende só do cargo | `hasRole` ou `hasAnyRole` | `hasRole('ADMIN')` |
| Aceita qualquer pessoa logada | `isAuthenticated()` | `GET /cities` |

**Nunca `hasRole` e policy na mesma rota.** Se a rota usa policy, a regra inteira fica nela, inclusive se o admin entra. Assim, a regra de cada rota está em um lugar só.

**Identificador no corpo ou em um filtro:** a rota usa `hasRole`, e o service confere o dono. `POST /driver-cnhs` já é assim: o `driverToken` só vale quando quem chama é admin, e o motorista sempre envia a própria CNH. Como a rota não mostra essa conferência, ela entra em uma lista de exceções do [teste de leitura das rotas](#testes).

### Na rota

```java
@GetMapping
@PreAuthorize("hasRole('ADMIN')")
public Page<VehicleResponseDTO> list(...) { ... }

@GetMapping("/{token}/photo-front")
@PreAuthorize("@vehicleAccess.showPhoto(#token, authentication)")
public ResponseEntity<InputStreamResource> downloadPhotoFront(@PathVariable String token, ...) { ... }
```

- **`#token`** é o recurso da URL. Quem chama pode trocá-lo, e a policy confere o dono.
- **`authentication`** é quem está logado, montado pelo Spring a partir do JWT validado. Quem chama não consegue alterá-lo.

### Na policy

```java
@Component
public class VehicleAccess {

  private final VehicleRepository vehicles;

  public VehicleAccess(VehicleRepository vehicles) {
    this.vehicles = vehicles;
  }

  public boolean update(String vehicleToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication)
        || (SecurityHelper.isDriver(authentication) && isOwner(vehicleToken, authentication));
  }

  public boolean showPhoto(String vehicleToken, Authentication authentication) {
    return update(vehicleToken, authentication)
        || vehicles.existsOfSearchableDriverByToken(vehicleToken);
  }

  private boolean isOwner(String vehicleToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(uid -> vehicles.findDriverUserTokenByVehicleToken(vehicleToken).map(uid::equals))
        .orElse(false);
  }
}
```

Quem consegue editar uma van:

| Quem chama | Resultado |
|---|---|
| Admin | Libera, em qualquer van |
| Motorista, na própria van | Libera |
| Motorista, na van de outro | `403` |
| Cliente ou assistente | `403`, sem consultar o dono no banco |

- **Cargo e dono, os dois na policy.** O dono de uma van já é sempre um motorista, mas conferir o cargo deixa a regra clara e evita a consulta para quem nunca poderia ser dono.
- **O admin só entra onde o método diz.** Não existe liberação automática para ele.
- **Nome e lugar:** `<Recurso>Access`, em `<feature>.access`. O nome do bean é o padrão do Spring (`vehicleAccess`). O sufixo não é `Policy` porque o projeto já tem 32 classes `*Policy` com regras de negócio.
- **Métodos:** um por ação, com o verbo do controller. Rotas com a mesma regra usam o mesmo método: enviar a foto da van é `update`.
- **`authentication` é passado pela rota**, em vez de a classe buscar sozinha. Funciona igual no WebSocket das conversas, onde o usuário vem da conexão, e o teste não precisa montar um contexto de segurança.

### Quantas rotas mudam

São 132 das 209 rotas com login: 69 passam para `hasRole` ou `hasAnyRole` e 63 para 15 policies. As outras 77 já usam `isAuthenticated()` e ficam como estão. Delas, 23 são abertas a qualquer pessoa logada, e nas outras 54 o service confere o cargo e filtra pelo dono.

## O que não muda

- **Quem consegue fazer algo hoje continua conseguindo, e ninguém ganha acesso.** O retrato de hoje está no [`access.md`](access.md).
- `users.type` continua dizendo o cargo de cada pessoa, e o token já traz esse cargo.
- **Admin não entra em tudo.** Hoje ele não lê mensagens de uma conversa, não assina contrato e não bloqueia vínculo. Cada método da policy diz se ele entra.
- Regra de negócio, como "placa repetida" e "motorista não aprovado", continua no service. Em uma lista, a consulta traz só os registros da pessoa.

## O que muda nas recusas

Ninguém ganha nem perde acesso, mas a resposta de quem já era recusado muda em dois casos. Pela regra 57, um `code` é contrato público, então cada recurso confere o app e o painel de novo antes de trocar.

**Dependentes:** `403 dependent.forbidden` vira `403 auth.forbidden`, porque a conferência do dono sai do service. Hoje nenhuma tela do app trata esse `code`.

Dependente que não existe continua respondendo `404 dependent.not_found`, e cliente sem perfil, `403 client.profile.not_found`. Nesses dois casos a policy deixa passar e o service responde.

**Admin em rotas só de motorista ou de cliente:** hoje o admin tem todas as permissões, passa pela rota e é recusado no service. Com `hasRole`, é recusado antes:

| Rota | Admin hoje | Admin depois |
|---|---|---|
| `GET /assistants` e `POST /assistants/invites` | `404 user.driver_profile.not_found` | `403 auth.forbidden` |
| `POST /client-ratings` | `400 client_rating.driver_profile.not_found` | `403 auth.forbidden` |
| `POST /driver-ratings` e `GET /driver-ratings/status` | `400 driver_rating.client_profile.not_found` | `403 auth.forbidden` |
| `POST /drivers/me/trips/start` e `/finish` | `403 user.type.forbidden` | `403 auth.forbidden` |

O painel não chama nenhuma dessas 7 rotas.

## Tabelas de cargos

**Saem `roles`, `role_permissions` e `users.role_id`, junto com as telas Cargos e Permissões.**

- **Ninguém mais vai ler.** Hoje a tabela só serve para colocar as permissões no token. Com `hasRole` e policies, nenhuma rota usa essas permissões, e o cargo vem de `users.type`.
- **Manter engana.** O painel continuaria mostrando uma tela de permissões que não muda nada.
- **O que se perde:** criar um cargo pelo painel, sem publicar código. Os quatro cargos são fixos. Se um dia existirem cargos internos, como suporte ou financeiro, o modelo é desenhado para eles.

A remoção do banco vai na última PR, depois de todas as rotas migradas, porque não tem volta pelo código: voltar a uma versão que lê as tabelas exige recriá-las ou restaurar um backup.

Até a última rota migrar, a tabela ainda vale para as rotas antigas. **Durante a migração, ninguém deve editar cargos e permissões pelo painel.**

## PRs abertas durante a migração

**Quem entra primeiro ganha, e a outra PR se adapta.** Vale para a VAN-93 (#399, #400 e #401) e para qualquer PR aberta que mexa em regra de acesso. Nenhuma PR espera a outra.

- **Se a PR de refactor entrar primeiro:** as PRs abertas atualizam a branch e passam para o formato novo. Um comentário em cada uma avisa.
- **Se a outra PR entrar primeiro:** a PR de refactor atualiza a branch e migra também o que chegou.

Os passos estão no [`tasks.md`](tasks.md).

## Testes

1. **Por cargo (`<Recurso>AccessMatrixTest`):** chama cada rota como admin, dono, outra pessoa do mesmo cargo, os outros cargos e sem login. Passa **antes** da troca, com a regra antiga, e depois passa igual, menos nas recusas que [mudam de propósito](#o-que-muda-nas-recusas). Só o status não basta em dois casos:
   - **Lista que não é só de admin:** uma lista sem o filtro também responde `200`. O teste cria registros de A e de B e confere que A recebe só os dele. Vale para `GET /driver-cnhs`, `/driver-documents`, `/assistants`, `/dependent` e `/conversations/me`. Em `/driver-documents` e `/assistants` ainda não há teste com registros de outro motorista.
   - **Identificador no corpo ou em um filtro:** A envia o identificador de B, e o teste confere que a rota recusa ou ignora, sem ler nem alterar nada de B. A leitura das avaliações de clientes fica fora, porque é aberta a qualquer motorista.
2. **Leitura das rotas (`AccessRuleReferenceTest`):** a regra é um texto que o Java não confere. O teste falha se:
   - a policy, o método ou um `#parametro` não existir;
   - o cargo não existir em `UserType`: um erro de digitação negaria todo mundo;
   - uma rota não tiver regra e não estiver na lista das 11 públicas;
   - uma rota com `hasRole` ou `hasAnyRole` receber um identificador e aceitar quem não é admin, sem estar em uma lista de exceções com o motivo. O teste procura no caminho da URL, nos filtros (`@RequestParam`) e nos campos do corpo terminados em `Token`. As exceções de hoje estão [abaixo](#exceções-do-teste-de-leitura);
   - uma rota nova usar `isAuthenticated()` sem entrar na lista das 77 que já usam;
   - uma rota usar `hasAuthority` ou `@sec` sem estar na lista `PENDING`, que começa com as rotas que existirem no início da PR 1 (hoje, 132) e depois só pode diminuir.
3. **Unitário da policy**, com Mockito, para os casos de dono.
4. **Token alterado:** trocar o cargo no JWT sem reassinar responde `401`.

### Exceções do teste de leitura

São as rotas com `hasRole` ou `hasAnyRole` que recebem um identificador e aceitam quem não é admin:

| Rota | Identificador | Por que é seguro |
|---|---|---|
| `GET /client-ratings/{token}` | `token`, no caminho | Qualquer motorista lê todas as avaliações |
| `GET /client-ratings` | `clientToken`, no filtro | Qualquer motorista lê todas as avaliações |
| `POST /client-ratings` | `clientToken`, no corpo | O service exige vínculo entre esse cliente e quem chama |
| `POST /driver-ratings` | `driverToken`, no corpo | O service exige vínculo entre esse motorista e quem chama |
| `GET /driver-ratings/status` | `driverToken`, no filtro | O service só olha o vínculo de quem chama |
| `POST /driver-cnhs` e `POST /driver-documents` | `driverToken`, no corpo | O service só usa o `driverToken` quando é admin |
| `GET /driver-documents` | `driverToken`, no filtro | O service só usa o `driverToken` quando é admin |
| `POST /dependent` | `clientToken` e `schoolToken`, no corpo | O service só usa o `clientToken` quando é admin, e escola é catálogo |

## Riscos

| Risco | Tratamento |
|---|---|
| Uma troca abre ou fecha acesso sem querer | O teste por cargo passa antes e depois, na mesma PR |
| `role_permissions` de staging diferente do seed: a troca mudaria o acesso real | Rodar a consulta do [`tasks.md`](tasks.md) antes da primeira troca |
| Uma PR entra na `staging` com regra antiga ou acesso novo no meio da migração | Conferir a `staging` a cada iteração e avisar as PRs abertas a cada merge |
| Cargo alterado só vale quando o token expira | Já é assim. Fora do escopo |

## Opções avaliadas

| Opção | Por que não |
|---|---|
| Manter a tabela `role_permissions` | O problema continua: o painel pode abrir acesso sem ninguém perceber |
| Mapa de permissões no código (#446) | Mesmo modelo em outro lugar: `update_vehicle` segue querendo dizer "pode editar todas" |
| Policy também para as rotas só de cargo | Criaria classes e métodos só para dizer "é admin" |
| `hasRole` e dono no service | Nada na rota avisa que falta conferir o dono, e tarefas internas chamam services sem usuário logado |
| `hasRole` e dono no `SecurityEvaluator` | Uma classe só, que já depende de 14 repositories, continuaria crescendo |
| `PermissionEvaluator` do Spring | Todas as rotas passam por uma classe central, que escolhe a regra a partir de textos. Separar por recurso daria as mesmas policies, com um intermediário a mais |
| Anotação própria (`@Authorize`) | Código próprio de segurança para manter, com pouco ganho |

## Fora do escopo

- Mudar quem pode fazer o quê. Qualquer motorista continua lendo as avaliações de todos os clientes (`GET /client-ratings`), como hoje.
- Trocar as 54 rotas `isAuthenticated()` em que o service confere o cargo. Elas não dependem da tabela.
- Trocar `403` por `404` para esconder que o recurso existe.
