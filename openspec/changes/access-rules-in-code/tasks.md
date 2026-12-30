# VAN-159 — Tarefas

O porquê e as decisões estão no [`design.md`](design.md). Quem pode o quê hoje está no [`access.md`](access.md).

Substitui o plano das PRs #446, #447, #448 e vanep-frontend#100, fechadas. O que ainda serve delas está indicado em cada etapa.

## Plano de PRs

| PR | Conteúdo | Rotas | `hasRole` | Policy | Depende de |
|---|---|---|---|---|---|
| Spec | Esta change e as regras 5, 21, 22 e 23 da constituição | — | — | — | — |
| 1 | Base e lado do motorista: vans, motorista, documentos e catálogos | 66 | 38 | 28 | Spec |
| 2 | Lado da família: avaliações, cliente, assistentes, vínculos, viagens, conversas, contratos e dependentes | 66 | 31 | 35 | 1 |
| 3 | Limpeza: remove cargos, permissões, `@sec` e as tabelas do banco | — | — | — | 2 e a PR do painel, no ambiente |

A remoção das telas Cargos e Permissões do painel é uma PR à parte, na `vanep-frontend`. Ela precisa entrar antes da PR 3, que remove as rotas que essas telas chamam.

São 132 rotas em 29/12/2026. O número muda se outra PR com rota nova entrar antes.

**Exceção às regras 39 e 41.** As PRs 1 e 2 passam de 600 linhas e de 10 arquivos novos, e a 3 junta código e migration. Foi uma escolha, para ter menos PRs. Para a revisão continuar possível:

- **Um commit por recurso**, com a policy, os testes e a troca das rotas. Dá para revisar e reverter um recurso sozinho.
- **Vans é o primeiro commit de rotas e serve de piloto.** O formato é revisado nela antes de repetir nos outros recursos.

## Em toda PR deste plano

### A cada iteração: conferir o que entrou na `staging`

Ao começar, antes de cada push e logo antes do merge.

- [ ] Ver se entrou algum ponto de contato novo desde a última atualização da branch:

  ```bash
  git fetch origin && git log -p -G"PreAuthorize|hasAuthority|@sec|SecurityEvaluator|PermissionEnum|role_permissions" HEAD..origin/staging -- src
  ```

- [ ] Se entrou, atualizar a branch com a `staging`, migrar também o que chegou, corrigir o `access.md` e rodar os testes de novo

### Depois de cada merge: avisar as PRs abertas

Quem entra primeiro ganha, e a outra PR se adapta.

- [ ] Listar as PRs abertas com `gh pr list --state open --limit 100`
- [ ] Comentar em todas, pedindo para atualizar a branch com a `staging`. O comentário diz o que mudou, qual formato usar (regra 22) e o link do `design.md`

## 1. Antes de trocar qualquer rota

- [x] 1.1 Escolher o modelo: `hasRole` para cargo, policy para dono
- [x] 1.2 Decidir o fim das tabelas de cargos: saem na PR 3
- [ ] 1.3 Rodar em staging e comparar com o seed. Diferença encontrada é decidida antes da PR 1:

  ```sql
  select r.role_name, r.name, r.deleted_at, rp.permissions,
         (select count(*) from users u where u.role_id = r.id) as users
  from roles r left join role_permissions rp on rp.id = r.role_permissions_id;
  ```

## Passos de cada recurso (PRs 1 e 2)

- Escrever o teste por cargo a partir do `access.md` e vê-lo passar **com a regra atual**. Se não passar, o `access.md` está errado: corrigir antes de continuar.
- Nas listas que não são só de admin, criar registros de duas pessoas e conferir que cada uma recebe só os dela. Nas rotas com identificador no corpo ou em um filtro, enviar o de outra pessoa.
- Escrever a policy e o teste unitário dela.
- Trocar os `@PreAuthorize` e tirar as rotas da `PENDING`.
- Rodar o mesmo teste por cargo, sem mudar o que ele espera. As únicas exceções são as recusas listadas no [`design.md`](design.md#o-que-muda-nas-recusas): o `dependent.forbidden` e o admin em 7 rotas de motorista ou cliente.
- Trocar, nos testes do recurso, as listas de permissões pelo helper da base.
- Apagar do `SecurityEvaluator` os métodos que ficaram sem uso.
- `make lint` e um commit.

## 2. PR 1 — Base e lado do motorista

Base:

- [ ] 2.1 `SecurityHelper`: `isAdmin`, `isDriver`, `isClient` e `isAssistant`, com testes. O `DependentController` já tem uma cópia privada de `isAdmin`
- [ ] 2.2 `AccessRuleReferenceTest`, com a `PENDING` das rotas que existirem no início (hoje, 132), separada por controller, e a [lista de exceções](design.md#exceções-do-teste-de-leitura) com o motivo de cada rota
- [ ] 2.3 Conferir que o teste 2.2 falha com um método errado, um parâmetro errado, um cargo errado, uma rota sem regra e uma rota com `hasRole` que recebe um identificador, no caminho, no filtro ou no corpo, fora das exceções
- [ ] 2.4 Helper de teste que monta o usuário logado por cargo, só com `uid` e `ROLE_*`
- [ ] 2.5 Teste do token alterado: cargo trocado sem reassinar responde `401`
- [ ] 2.6 `make lint` e um commit

Recursos, nesta ordem:

- [ ] 2.7 **Vans (19 rotas).** `VehicleAccess` e `VehicleDocumentAccess`. A foto continua visível para quem está logado quando a van aparece na busca. A exclusão de documento recebe do controller se é o admin apagando: hoje isso vem de `delete_vehicle_document`. **É o piloto:** revisar o formato com o time antes de seguir para os outros recursos
- [ ] 2.8 **Motorista (13 rotas).** `DriverAccess`. A foto continua visível para quem está logado quando o motorista aparece na busca. Aprovação e pendências ficam com `hasRole('ADMIN')`
- [ ] 2.9 **Documentos (18 rotas).** `DriverCnhAccess` e `DriverDocumentAccess`. Mesmo cuidado da 2.7 na exclusão de CNH e de documento e na restauração de CNH. Criar o teste que falta: `GET /driver-documents` com documentos de dois motoristas
- [ ] 2.10 **Catálogos (16 rotas).** Países, escolas, usuários e feature flags: só admin, nenhuma policy
- [ ] 2.11 `make lint` e `./mvnw verify`

## 3. PR 2 — Lado da família

- [ ] 3.1 **Avaliações (9 rotas).** `ClientRatingAccess` (excluir) e `DriverRatingAccess` (ver). `GET /client-ratings/{token}` usa `hasAnyRole('ADMIN', 'DRIVER')` e entra na lista de exceções. O admin passa a receber `403` em `POST /client-ratings`, `POST /driver-ratings` e `GET /driver-ratings/status`
- [ ] 3.2 **Cliente (6 rotas).** `ClientAccess`
- [ ] 3.3 **Assistentes (8 rotas).** `AssistantAccess` substitui o `AssistantSecurityService`. O assistente mexe só na própria foto; pausar, retomar e revogar são do motorista. O admin passa a receber `403` em `GET /assistants` e `POST /assistants/invites`. Criar o teste que falta: `GET /assistants` com assistentes de dois motoristas
- [ ] 3.4 **Vínculos (7 rotas).** `ClientDriverAccess`. O admin vê, mas não bloqueia nem desbloqueia
- [ ] 3.5 **Viagens, conversas e avisos (13 rotas).** `TripAccess`, `ConversationAccess` e `NotificationAccess`. O `ConversationSubscriptionInterceptor` (WebSocket) passa a usar a `ConversationAccess`. `GET /conversations/me` aceita o admin, que recebe uma lista vazia, como hoje. Ao iniciar e finalizar viagem, o `code` do admin vira `auth.forbidden`
- [ ] 3.6 **Contratos (15 rotas).** `ContractAccess`, usada também por documento, assinatura e credenciais. Os contratos de um vínculo usam a `ClientDriverAccess`, e as credenciais de uma van, a `VehicleAccess`. O `ContractViewerPolicy` passa a decidir só pelo cargo
- [ ] 3.7 **Dependentes (8 rotas).** `DependentAccess`. Se a VAN-93 (#399 a #401) já tiver entrado, a policy inclui o responsável secundário, e a parte de dependentes do `access.md` é refeita antes. Se não, são elas que se adaptam. Conferir no app e no painel o `dependent.forbidden`, que sai. Dependente que não existe e cliente sem perfil continuam respondidos pelo service
- [ ] 3.8 Conferir que a `PENDING` está vazia
- [ ] 3.9 `make lint` e `./mvnw verify`

## 4. PR 3 — Limpeza

Só começa com a PR 2 e o painel rodando no ambiente: o painel atual ainda chama as rotas removidas aqui.

Primeiro commit, código:

- [ ] 4.1 Remover a `PENDING` do teste, já vazia
- [ ] 4.2 Remover `PermissionEnum`, `PermissionRegistry`, `SecurityEvaluator` e o claim `permissions`
- [ ] 4.3 Remover os módulos `role` e `rolepermission` e `GET /api/permissions`, a partir de `feat/VAN-159-remove-roles`
- [ ] 4.4 Tirar o cargo do cadastro, do login com Google, do `UserModel`, do seed e do `clean.sql` dos testes
- [ ] 4.5 Constituição: tirar o trecho de transição da regra 22 e trocar os exemplos com permissões das regras 19 e 46

Segundo commit, banco:

- [ ] 4.6 Migration que remove `users.role_id`, `roles` e `role_permissions`, a partir de `feat/VAN-159-drop-role-tables`. Conferir o número: era a `V102`
- [ ] 4.7 Subir em um PostgreSQL já populado pela versão da PR 2 e conferir login e cadastro
- [ ] 4.8 `make lint` e `./mvnw clean verify`. O `clean` é necessário: classes apagadas ficam em `target/` e confundem os testes que varrem o código

No merge:

- [ ] 4.9 Backup das duas tabelas e de `users.role_id` antes do deploy de cada ambiente. **Sem ele não há volta:** a versão da PR 2 ainda lê essas tabelas, e voltar para ela exige recriá-las
- [ ] 4.10 Merge do vanep-dbdiagram#1 junto
