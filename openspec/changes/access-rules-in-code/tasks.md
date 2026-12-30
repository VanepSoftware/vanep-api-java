# VAN-159 — Tarefas

O porquê e as decisões estão no [`design.md`](design.md). Quem pode o quê hoje está no [`access.md`](access.md).

Substitui o plano das PRs #446, #447, #448 e vanep-frontend#100, fechadas. O que ainda serve delas está indicado em cada etapa.

## Plano de PRs

| PR | Conteúdo | `hasRole` | Policy | Depende de | Em paralelo com |
|---|---|---|---|---|---|
| Spec | Esta change e as regras 5, 21, 22 e 23 da constituição | — | — | — | — |
| 1 | Base: helpers e testes de leitura das rotas | — | — | Spec | 14 |
| 2 | Vans (piloto) | 5 | 14 | 1 | 14 |
| 3 | Catálogos e administração | 16 | 0 | 2 | 4 a 11, 14 |
| 4 | Avaliações | 7 | 2 | 2 | 3 a 11, 14 |
| 5 | Cliente | 3 | 3 | 2 | 3 a 11, 14 |
| 6 | Motorista | 8 | 5 | 2 | 3 a 11, 14 |
| 7 | Documentos do motorista | 9 | 9 | 2 | 3 a 11, 14 |
| 8 | Assistentes | 2 | 6 | 2 | 3 a 11, 14 |
| 9 | Vínculos | 4 | 3 | 2 | 3 a 8, 11, 14 |
| 10 | Viagens, conversas e avisos | 7 | 6 | 2 | 3 a 9, 11, 14 |
| 11 | Contratos | 6 | 9 | 2 e 9 | 3 a 8, 10, 14 |
| 12 | Dependentes | 2 | 6 | 2 | 3 a 11, 14 |
| 13 | API: remove cargos, permissões e `@sec` | — | — | 3 a 12 e 14 | — |
| 14 | `vanep-frontend`: remove Cargos e Permissões | — | — | Spec | 1 a 12 |
| 15 | Banco: migration e `vanep-dbdiagram` | — | — | 13 no ambiente | — |

São 132 rotas em 29/12/2026: 69 com `hasRole` ou `hasAnyRole` e 63 com policy. O número muda se outra PR com rota nova entrar antes.

A PR 2 é o piloto: a primeira a trocar rotas, para validar o formato antes de repetir nos outros grupos.

Uma PR que passar de ~600 linhas produtivas ou 10 arquivos novos é dividida (regra 41). A migração pode ser pausada depois de qualquer PR: os formatos antigo e novo funcionam juntos.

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
- [x] 1.2 Decidir o fim das tabelas de cargos: saem na PR 15
- [ ] 1.3 Rodar em staging e comparar com o seed. Diferença encontrada é decidida antes da PR 2:

  ```sql
  select r.role_name, r.name, r.deleted_at, rp.permissions,
         (select count(*) from users u where u.role_id = r.id) as users
  from roles r left join role_permissions rp on rp.id = r.role_permissions_id;
  ```

## 2. PR 1 — Base

- [ ] 2.1 `SecurityHelper`: `isAdmin`, `isDriver`, `isClient` e `isAssistant`, com testes. O `DependentController` já tem uma cópia privada de `isAdmin`
- [ ] 2.2 `AccessRuleReferenceTest`, com a `PENDING` das rotas que existirem no merge (hoje, 132), separada por controller
- [ ] 2.3 Conferir que o teste 2.2 falha com um método errado, um parâmetro errado, um cargo errado e uma rota sem regra
- [ ] 2.4 Helper de teste que monta o usuário logado por cargo, só com `uid` e `ROLE_*`
- [ ] 2.5 Teste do token alterado: cargo trocado sem reassinar responde `401`
- [ ] 2.6 `make lint` e `./mvnw verify`

## 3. Passos de cada PR de rotas (2 a 12)

- Escrever o teste por cargo a partir do `access.md` e vê-lo passar **com a regra atual**. Se não passar, o `access.md` está errado: corrigir antes de continuar.
- Escrever a policy e o teste unitário dela.
- Trocar os `@PreAuthorize` e tirar as rotas da `PENDING`.
- Rodar o mesmo teste por cargo, sem mudar o que ele espera.
- Trocar, nos testes do grupo, as listas de permissões pelo helper da PR 1.
- Apagar do `SecurityEvaluator` os métodos que ficaram sem uso.
- `make lint` e `./mvnw verify`.

## 4. PRs 2 a 12 — O que cada uma tem de próprio

- [ ] 4.1 **PR 2, vans.** `VehicleAccess` e `VehicleDocumentAccess`. A foto continua visível para quem está logado quando a van aparece na busca. A exclusão de documento recebe do controller se é o admin apagando: hoje isso vem de `delete_vehicle_document`. No fim, revisar o formato com o time antes das próximas
- [ ] 4.2 **PR 3, catálogos.** Países, escolas, usuários e feature flags: só admin, nenhuma policy
- [ ] 4.3 **PR 4, avaliações.** `ClientRatingAccess` (excluir) e `DriverRatingAccess` (ver). `GET /client-ratings/{token}` usa `hasAnyRole('ADMIN', 'DRIVER')` e entra na lista de exceções
- [ ] 4.4 **PR 5, cliente.** `ClientAccess`
- [ ] 4.5 **PR 6, motorista.** `DriverAccess`. A foto continua visível para quem está logado quando o motorista aparece na busca. Aprovação e pendências ficam com `hasRole('ADMIN')`
- [ ] 4.6 **PR 7, documentos.** `DriverCnhAccess` e `DriverDocumentAccess`. Mesmo cuidado da 4.1 na exclusão de CNH e de documento e na restauração de CNH
- [ ] 4.7 **PR 8, assistentes.** `AssistantAccess` substitui o `AssistantSecurityService`. O assistente mexe só na própria foto; pausar, retomar e revogar são do motorista
- [ ] 4.8 **PR 9, vínculos.** `ClientDriverAccess`. O admin vê, mas não bloqueia nem desbloqueia
- [ ] 4.9 **PR 10, viagens, conversas e avisos.** `TripAccess`, `ConversationAccess` e `NotificationAccess`. O `ConversationSubscriptionInterceptor` (WebSocket) passa a usar a `ConversationAccess`. `GET /conversations/me` aceita o admin, que recebe uma lista vazia, como hoje
- [ ] 4.10 **PR 11, contratos.** `ContractAccess`, usada também por documento, assinatura e credenciais. Os contratos de um vínculo usam a `ClientDriverAccess`, e as credenciais de uma van, a `VehicleAccess`. O `ContractViewerPolicy` passa a decidir só pelo cargo
- [ ] 4.11 **PR 12, dependentes.** `DependentAccess`. Se a VAN-93 (#399 a #401) já tiver entrado, a policy inclui o responsável secundário, e a parte de dependentes do `access.md` é refeita antes. Se não, são elas que se adaptam. Conferir no app e no painel o `dependent.forbidden`, que sai. Dependente que não existe e cliente sem perfil continuam respondidos pelo service

## 5. PR 13 — Limpeza da API

- [ ] 5.1 Conferir que a `PENDING` está vazia e remover a lista do teste
- [ ] 5.2 Remover `PermissionEnum`, `PermissionRegistry`, `SecurityEvaluator` e o claim `permissions`
- [ ] 5.3 Remover os módulos `role` e `rolepermission` e `GET /api/permissions`, a partir de `feat/VAN-159-remove-roles`
- [ ] 5.4 Tirar o cargo do cadastro, do login com Google, do `UserModel`, do seed e do `clean.sql` dos testes
- [ ] 5.5 Constituição: tirar o trecho de transição da regra 22 e trocar os exemplos com permissões das regras 19 e 46
- [ ] 5.6 `make lint` e `./mvnw clean verify`. O `clean` é necessário: classes apagadas ficam em `target/` e confundem os testes que varrem o código

## 6. PR 14 — Painel

- [ ] 6.1 Branch nova a partir da `staging`, reaproveitando de `feat/VAN-159-panel-permissions` só a remoção das telas, rotas, textos e testes. O filtro de botões por permissão fica de fora: só admin entra no painel
- [ ] 6.2 Lint, tipos, testes e build

## 7. PR 15 — Banco

- [ ] 7.1 Migration que remove `users.role_id`, `roles` e `role_permissions`, a partir de `feat/VAN-159-drop-role-tables`. Conferir o número: era a `V102`
- [ ] 7.2 Backup das duas tabelas antes de aplicar em cada ambiente
- [ ] 7.3 Subir em um PostgreSQL já populado pela versão anterior e conferir login e cadastro
- [ ] 7.4 Merge do vanep-dbdiagram#1 junto
