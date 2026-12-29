# VAN-159 — Permissões de cada cargo no código

O que cada cargo pode fazer sai das tabelas `roles` e `role_permissions` e passa a ser definido no código da API, por `UserType`. As regras de dono do recurso (`@sec`) não mudam.

| PR | Conteúdo | Depende de |
|---|---|---|
| 1. `vanep-api-java` | Mapa por cargo, permissões calculadas a cada requisição, permissões no `/api/user/me` | — |
| 2. `vanep-frontend` | Remove Cargos e Permissões; menu e botões seguem as permissões | 1 |
| 3. `vanep-api-java` | Remove os módulos `role` e `rolepermission` e o claim `permissions` | 2 em produção |
| 4. `vanep-api-java` e `vanep-dbdiagram` | Migration que remove as tabelas | 3 em produção |

## 1. PR 1 — API: permissões no código

- [x] 1.1 Teste que fixa a lista exata de permissões de cada cargo
- [x] 1.2 `UserTypePermissions`: mapa `UserType` → `PermissionEnum`, com o ADMIN calculado a partir do enum
- [x] 1.3 `SecurityConfig`: permissões pelo claim `user_type`; o claim `permissions` passa a ser ignorado
- [x] 1.4 Teste que falha se um `@PreAuthorize` usar uma permissão fora do enum
- [x] 1.5 `DriverOnboardingController`: só `approve_driver`, sem `hasRole('ADMIN')`
- [x] 1.6 `GET /api/user/me` devolve `permissions`
- [x] 1.7 Constituição: as permissões de cada cargo ficam em `UserTypePermissions`
- [x] 1.8 `make lint` e `./mvnw verify`
- [x] 1.9 Conferir na API rodando: login de admin, cliente e motorista

O claim `permissions` continua no token até a PR 3: se a PR 1 for revertida, os tokens já emitidos seguem valendo.

## 2. PR 2 — Painel

- [x] 2.1 Remover as telas Cargos e Permissões, com rotas, textos e testes
- [x] 2.2 Ler as permissões da pessoa logada em `/api/user/me`
- [x] 2.3 Menu: mostrar só os itens que a pessoa pode abrir
- [x] 2.4 Botões: mostrar só as ações que a pessoa pode fazer
- [x] 2.5 Lint, tipos, testes e build

## 3. PR 3 — API: remover o código antigo

- [ ] 3.1 Remover `role`, `rolepermission` e `GET /api/permissions`, com os testes
- [ ] 3.2 Remover do enum as 10 permissões de cargos e conjuntos
- [ ] 3.3 Tirar o claim `permissions` do `JwtTokenCustomizer`
- [ ] 3.4 Tirar o cargo de `RegistrationService`, `OAuthAccountService`, `UserModel` e `DataSeeder`
- [ ] 3.5 Constituição: trocar o exemplo `role_permission.name.duplicate` da regra 46

## 4. PR 4 — Banco

- [ ] 4.1 Migration que remove `users.role_id`, `roles` e `role_permissions`
- [ ] 4.2 Atualizar o `vanep-dbdiagram`

## Antes do deploy da PR 1

- [ ] Comparar `roles` e `role_permissions` de staging e de produção com o mapa. Cargo criado pelo painel ou permissão diferente precisa de decisão antes.

## Fora do escopo

- Policies de acesso por recurso: outra tarefa, depois desta
- Cargos novos ou permissões por usuário
