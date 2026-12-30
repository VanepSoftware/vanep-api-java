# VAN-159 — Tarefas

O porquê e as decisões estão no [`design.md`](design.md). Quem pode o quê hoje está no [`access.md`](access.md).

Substitui o plano anterior (#446, #447, #448 e vanep-frontend#100, fechadas). O que ainda serve delas está indicado em cada etapa.

## Plano de PRs

| PR | Conteúdo | Rotas que trocam | Depende de | Em paralelo com |
|---|---|---|---|---|
| Spec | Esta change e as regras 5, 21, 22 e 23 da constituição | 0 | — | — |
| 1 | Base: helpers e testes de guarda | 0 | Spec | 14 |
| 2 | Avaliações (piloto) | 9 | 1 | 14 |
| 3 | Catálogos e administração | 16 | 2 | 4 a 12, 14 |
| 4 | Cliente e conta | 9 | 2 | 3 a 12, 14 |
| 5 | Motorista | 21 | 2 | 3 a 12, 14 |
| 6 | Vans | 21 | 2 | 3 a 12, 14 |
| 7 | Documentos do motorista | 18 | 2 | 3 a 12, 14 |
| 8 | Assistentes | 15 | 2 | 3 a 12, 14 |
| 9 | Vínculos e passageiros | 20 | 2 | 3 a 12, 14 |
| 10 | Contratos | 17 | 6 e 9 | 11, 12, 14 |
| 11 | Pedidos e propostas | 18 | 2 | 3 a 12, 14 |
| 12 | Viagens, conversas e avisos | 14 | 2 | 3 a 11, 14 |
| 13 | Dependentes | 8 | 2 e VAN-93 (#399 a #401) | 3 a 12, 14 |
| 14 | `vanep-frontend`: remove Cargos e Permissões | — | Spec | 1 a 13 |
| 15 | Remove cargos, permissões e `@sec` | — | 3 a 14 | — |
| 16 | Migration e `vanep-dbdiagram` | — | 15 no ambiente | — |

São 186 rotas. Outras 23 continuam com `isAuthenticated()` (D7), 11 são públicas e 12 saem na PR 15.

Cada branch nasce da `staging`. Uma PR que passar de ~600 linhas produtivas é dividida (regra 41). A troca de 186 regras pode ser pausada depois de qualquer PR: os dois formatos funcionam juntos.

## 1. PR 1 — Base

- [ ] 1.1 `SecurityHelper`: `isAdmin`, `isClient`, `isDriver`, `isAssistant` e `isCaller(authentication, ownerUserToken)`, com testes
- [ ] 1.2 `AccessPolicyReferenceTest`: policy, método e `#parametro` existem; toda rota tem regra ou está na lista das 11 públicas; `PENDING` com as 186 rotas, separadas por controller
- [ ] 1.3 Conferir que o teste 1.2 falha com um método errado, um parâmetro errado e uma rota sem regra
- [ ] 1.4 Helper de teste que monta o usuário logado por cargo, só com `uid` e `ROLE_*`
- [ ] 1.5 Teste do token alterado: `user_type` ou `roles` trocado sem reassinar responde `401`
- [ ] 1.6 `make lint` e `./mvnw verify`

## 2. Antes da PR 2

- [ ] 2.1 Rodar em staging e comparar com o seed. Diferença encontrada é decidida antes de seguir:

  ```sql
  select r.role_name, r.name, r.deleted_at, rp.permissions,
         (select count(*) from users u where u.role_id = r.id) as users
  from roles r left join role_permissions rp on rp.id = r.role_permissions_id;
  ```

## 3. Passos de cada PR de recurso (2 a 13)

- Escrever a `<Recurso>AccessMatrixTest` a partir do `access.md` e vê-la passar **com a regra atual**. Se não passar, o `access.md` está errado: corrigir antes de continuar.
- Escrever a `<Recurso>AccessPolicy` e o teste unitário dela.
- Trocar os `@PreAuthorize`, tirar do service a checagem de cargo e de dono que virou duplicada, e tirar as rotas da `PENDING`.
- Rodar a mesma matriz. Só muda o que está no D6.
- Conferir no app e no painel os `code` que saem.
- Trocar, nos testes do grupo, as listas de permissões pelo helper da PR 1.
- Apagar do `SecurityEvaluator` os métodos que ficaram sem uso.
- `make lint` e `./mvnw verify`.

## 4. PRs 2 a 13 — O que cada uma tem de próprio

- [ ] 4.1 **PR 2, avaliações.** `ClientRatingAccessPolicy` e `DriverRatingAccessPolicy`. Cobre admin, cliente, motorista e dono em 9 rotas. No fim, revisar o formato com o time antes das próximas
- [ ] 4.2 **PR 3, catálogos.** `Country`, `School`, `User` e `FeatureFlag`: só admin. Cidades, estados, CEP, `schools/resolve` e `GET /feature-flags` não mudam
- [ ] 4.3 **PR 4, cliente.** `ClientAccessPolicy`, com o "Meu dia" e a prontidão para contrato. Perfil e endereço próprios não mudam
- [ ] 4.4 **PR 5, motorista.** `DriverAccessPolicy` e `DriverComplianceAccessPolicy`. A foto continua visível para quem está logado quando o motorista aparece na busca. A aprovação deixa de usar `hasRole('ADMIN')`
- [ ] 4.5 **PR 6, vans.** `VehicleAccessPolicy` e `VehicleDocumentAccessPolicy`. O `delete` recebe do controller se é o admin apagando: hoje isso vem de `hasAuthority('delete_vehicle_document')`
- [ ] 4.6 **PR 7, documentos.** `DriverCnhAccessPolicy` e `DriverDocumentAccessPolicy`. Mesmo cuidado no `delete` e no `restore`; `create` e `list` recebem o motorista escolhido só do admin
- [ ] 4.7 **PR 8, assistentes.** `AssistantAccessPolicy` substitui o `AssistantSecurityService`. `assistant.link.forbidden` e `assistant.invite.forbidden` viram `auth.forbidden`; o app já trata os três do mesmo jeito
- [ ] 4.8 **PR 9, vínculos.** `ClientDriverAccessPolicy`, com `isParty` para os contratos, e `UnlinkedPassengerAccessPolicy`. Desbloquear só por quem bloqueou continua no service
- [ ] 4.9 **PR 10, contratos.** `ContractAccessPolicy`, usada também por documento, assinatura e credenciais. O `ContractViewerPolicy` passa a decidir pelo cargo; conferir se `ContractViewer.ADMIN` ainda é usado, porque todo admin já cai em `ADMIN_WITH_DIAGNOSTICS`
- [ ] 4.10 **PR 11, pedidos e propostas.** `ServiceRequestAccessPolicy` e `ProposalAccessPolicy`: só o cargo. O dono continua na consulta do service, que responde `404`
- [ ] 4.11 **PR 12, viagens, conversas e avisos.** `TripAccessPolicy`, `ConversationAccessPolicy` e `NotificationAccessPolicy`. O `ConversationSubscriptionInterceptor` (WebSocket) passa a usar a `ConversationAccessPolicy`
- [ ] 4.12 **PR 13, dependentes.** Combinar com o autor da VAN-93 antes. `DependentAccessPolicy` com titular e responsável secundário; refazer a parte de dependentes do `access.md` depois das #399 a #401

## 5. PR 14 — Painel

- [ ] 5.1 Branch nova a partir da `staging`, reaproveitando de `feat/VAN-159-panel-permissions` só a remoção das telas, rotas, textos e testes. O `useCan` e o `/api/admin/me` ficam de fora (D10)
- [ ] 5.2 Lint, tipos, testes e build

## 6. PR 15 — Limpeza da API

- [ ] 6.1 Conferir que a `PENDING` está vazia e remover a lista do teste
- [ ] 6.2 Remover `role`, `rolepermission` e `GET /api/permissions`, a partir de `feat/VAN-159-remove-roles`
- [ ] 6.3 Remover `PermissionEnum`, `PermissionRegistry`, `SecurityEvaluator` e o claim `permissions`
- [ ] 6.4 Tirar o cargo do cadastro, do login com Google, do `UserModel`, do seed e do `clean.sql` dos testes
- [ ] 6.5 Constituição: tirar o trecho de transição da regra 22, a citação ao `PermissionEnum` da regra 21 e trocar o exemplo `role_permission.name.duplicate` da regra 46
- [ ] 6.6 `make lint` e `./mvnw clean verify`. O `clean` é necessário: classes apagadas ficam em `target/` e confundem os testes que varrem o código

## 7. PR 16 — Banco

- [ ] 7.1 Migration que remove `users.role_id`, `roles` e `role_permissions`, a partir de `feat/VAN-159-drop-role-tables`. Conferir o número: era a `V102`
- [ ] 7.2 Subir em um PostgreSQL já populado pela versão anterior e conferir login e cadastro
- [ ] 7.3 Merge do vanep-dbdiagram#1 junto

Depois desta PR, voltar para uma versão anterior à PR 15 exige recriar as tabelas ou restaurar um backup.
