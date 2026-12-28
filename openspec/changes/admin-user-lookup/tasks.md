## 0. Preparation

- [x] 0.1 Ler `constitution.md` inteiro antes de qualquer trabalho (`openspec/rules.md` regra 1)
- [x] 0.2 Conferir o próximo número de Flyway em todas as branches e PRs abertas: `V93`, `V94` e `V95` já estão em `staging` e a #399 usa `V94`, então a migration é `V96` (era `V93`, renumerada antes do merge)

## 1. Single phase — permissions and lookup (this PR)

> Goal: a tela admin de usuários do front tem as duas rotas que espera.
> Order: test → migration → repository → security → request DTO → service → controller → response DTO

- [x] 1.1 Testes: `UserControllerTest` (busca, filtros, CPF, curinga, paginação, validação, permissões, detalhe por tipo, 404) e `UserLookupServiceTest`
- [x] 1.2 `PermissionEnum`: `LIST_USERS`, `SHOW_USER`
- [x] 1.3 Migration `V96__admin_lists_and_shows_users.sql`
- [x] 1.4 `UserRepository.search` (admin nunca; tipo; texto; CPF inteiro)
- [x] 1.5 `UserSearchRequestDTO`, `UserSummaryResponseDTO`, `UserDetailResponseDTO`, `UserLinkResponseDTO`, mensagens `user.search.*` em en e pt-BR
- [x] 1.6 `UserLookupService`, `UserLookupMapper`, `UserController` (`/api/users`)
- [x] 1.7 `make check-migrations`, `./mvnw spotless:check`, `./mvnw verify`, `make audit-n-plus-one`
- [x] 1.8 QA da regra 55 (`scripts/qa/admin-user-lookup/qa.sh`, resultado em `qa.md`)
- [ ] 1.9 Prints e vídeo na descrição do PR, só se o autor achar necessário (regra 56)

## 2. Depois, fora desta PR

- [ ] 2.1 `accountStatus` real e filtro por situação, quando a VAN-90 (#389) entregar `users.account_status`
- [ ] 2.2 Decidir com o time se abrir o detalhe precisa de auditoria (D4)
