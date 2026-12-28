## Entrega

Tudo numa branch só, `VAN-87/caller-uid-identity`, e num PR só. As fases organizam a ordem de implementação e os commits, e cada uma fecha com os próprios testes verdes (regra 43). A fase 1 vem primeiro porque corrige a tomada de conta no refresh, a parte mais grave. As fases 2 e 3 não dependem uma da outra.

```mermaid
flowchart LR
    F1["Fase 1: emissão do token pelo users.token"] --> F4["Fase 4: limpeza, QA e PR"]
    F2["Fase 2: rotas do motorista"] --> F4
    F3["Fase 3: rotas do cliente"] --> F4
```

| Fase | Conteúdo | Depende de | Em paralelo com |
|---|---|---|---|
| 1 | Principal com `users.token` em todos os logins, `PrincipalUserTokenResolver`, customizer por `users.token` com `invalid_grant` | — | 2, 3 |
| 2 | `DriverCnh`, `Vehicle`, `Assistant` (controllers e serviços) pelo `uid` | — | 1, 3 |
| 3 | `ClientRating`, `DriverRating`, `Dependent` pelo `uid` | — | 1, 2 |
| 4 | Remoção do `requireSubject`, QA real, evidências e PR | 1, 2, 3 | — |

## 1. Fase 1: emissão do token pelo users.token

- [x] 1.1 Teste: `PrincipalUserTokenResolverTest` cobre `VanepUserDetails` com token, `OidcUser` com e sem claim `uid`, principal `String` e `Authentication` nulo
- [x] 1.2 Implementar `PrincipalUserTokenResolver` (`br.com.vanep.auth.oauth`), puro, devolvendo `Optional<String>`
- [x] 1.3 Teste: `VanepUserDetails.authenticatedFor(UserModel)` devolve um `Authentication` autenticado com o e-mail como nome, o `users.token`, `ROLE_<tipo>` e sem senha, e a autorização com esse principal serializa e deserializa por `OAuth2AuthorizationJackson` sem perder o token
- [x] 1.4 Implementar `VanepUserDetails.authenticatedFor(UserModel)`
- [x] 1.5 `MobileGoogleGrantAuthenticationProvider.userPrincipalOf` passa a usar `VanepUserDetails.authenticatedFor`, com teste em `MobileGoogleGrantTest` de que a autorização gravada carrega o token
- [x] 1.6 `SignupController.reauthenticate` passa a usar `VanepUserDetails.authenticatedFor`, com teste de que a sessão após o cadastro tem o principal com o token
- [x] 1.7 `VanepOidcUserService` acrescenta o claim `uid` ao usuário registrado (e não ao `ROLE_PRE_REGISTER`), com teste
- [x] 1.8 Teste: `JwtTokenCustomizerTest` troca `skipsUnknownUser` por `refusesUnknownUserToken` e `refusesPrincipalWithoutUserToken` (`OAuth2AuthenticationException` com `invalid_grant`), resolve pelos três formatos de principal e nunca chama `findByEmail`
- [x] 1.9 `JwtTokenCustomizer` usa o `PrincipalUserTokenResolver` e `users.findByToken`, e lança `invalid_grant` quando não resolve
- [x] 1.10 Teste de fluxo (`MobileTokenFlowTest`): login por senha → troca do e-mail no banco → refresh → o `uid` do token novo é o do usuário
- [x] 1.11 Teste de fluxo: o mesmo de 1.10 com outra conta criada no e-mail antigo antes do refresh, e o `uid` continua o do primeiro usuário
- [x] 1.12 Teste de fluxo: refresh depois da troca de e-mail para o grant Google do app e para o código web (`MobileGoogleGrantTest`, `MobileTokenFlowTest`)
- [x] 1.13 Teste de fluxo: refresh de uma conta removida e de uma autorização com principal só de e-mail respondem 400 `invalid_grant`
- [x] 1.14 Conferir que os testes de autorização existentes (`JwtClaimsAuthorizationStoreTest`, `MobilePasswordGrantTest`, `GoogleIdTokenConfigTest`) continuam verdes, e `make lint`

## 2. Fase 2: rotas do motorista pelo uid

- [x] 2.1 Teste: `DriverCnhControllerTest` cria e lista CNHs com o `sub` diferente do e-mail atual, com o `sub` igual ao e-mail de outro motorista (age sobre o dono do `uid`) e sem `uid` (401). Os testes existentes passam a montar o JWT com `uid`
- [x] 2.2 `DriverCnhController` (`POST`, `GET`) usa `Authentication` + `requireCallerUid`, e `DriverCnhService.create`/`findAll` recebem `callerUid` e usam `userService.requireByToken`. Ajustar `DriverCnhServiceTest`
- [x] 2.3 Teste: `VehicleControllerTest` com os mesmos três casos para `POST` e `GET /api/vehicles`
- [x] 2.4 `VehicleController` e `VehicleService` pelo `uid`. Ajustar `VehicleServiceTest`
- [x] 2.5 Teste: `AssistantControllerTest` com os mesmos três casos para criar e cancelar convite, listar, pausar, retomar e revogar assistente
- [x] 2.6 `AssistantController` (6 rotas), `AssistantInviteService` (`createInvite`, `cancelInvite`, `resolveDriver`) e `AssistantLinkService` (`listForDriver`, `pause`, `resume`, `revokeByDriver`, `findAssistantForDriver`, `resolveDriver`) pelo `uid`, reaproveitando o `UserService` já injetado. Ajustar `AssistantInviteFlowTest` e os testes de serviço
- [x] 2.7 `make lint` e `make test` verdes

## 3. Fase 3: rotas do cliente pelo uid

- [x] 3.1 Teste: `ClientRatingControllerTest` cria avaliação com o `sub` diferente do e-mail atual, com o `sub` de outra conta e sem `uid`
- [x] 3.2 `ClientRatingController` e `ClientRatingService.create` pelo `uid`. Ajustar o teste de serviço
- [x] 3.3 Teste: `DriverRatingControllerTest` com os mesmos três casos para `POST` e o status da avaliação
- [x] 3.4 `DriverRatingController` e `DriverRatingService` (`create`, `findRatingStatus`) pelo `uid`. Ajustar o teste de serviço
- [x] 3.5 Confirmar no `SecurityConfig` como `roles` chega às authorities (`ROLE_ADMIN`) para substituir o `isAdmin(Jwt)` do `DependentService` (D4)
- [x] 3.6 Teste: `DependentControllerTest` cobre as 8 rotas com o `sub` diferente do e-mail atual, com o `sub` de outro cliente e sem `uid`, e o admin continua acessando dependentes de qualquer cliente
- [x] 3.7 `DependentController` passa `callerUid` e `admin` ao serviço, e `DependentService` deixa de receber `Jwt` (some `requireUser(Jwt)` e `isAdmin(Jwt)`, e entra `userService.requireByToken`). Ajustar `DependentServiceTest`
- [x] 3.8 `make lint` e `make test` verdes

## 4. Fase 4: limpeza, QA e PR

- [x] 4.1 Remover `SecurityHelper.requireSubject` e conferir que `grep -rn "getSubject()" src/main` só mostra `GoogleIdTokenValidator` e `VanepOidcUserService`/`SignupController` (o `sub` do Google)
- [x] 4.2 Conferir que nenhum `findByEmail` fora de `auth/` e de `seed/` sobrou para identificar o chamador
- [x] 4.3 Escrever `scripts/qa/caller-uid-identity/qa.sh` com os cenários do D7 (troca de e-mail com o token antigo, e-mail antigo reaproveitado por outra conta, refresh, conta removida, principal só de e-mail, sem token e token inválido), saindo com código diferente de zero na primeira divergência
- [x] 4.4 Rodar o QA contra um PostgreSQL descartável e registrar `openspec/changes/caller-uid-identity/qa.md` (como rodar e tabela cenário → requisição → esperado → observado)
- [ ] 4.5 Só se o autor achar necessário (regra 56): evidências (saída do terminal e gravação do QA, claims do token antes e depois do refresh) na descrição do PR
- [ ] 4.6 `make lint`, `./mvnw verify` (cobertura ≥ 75%), `make audit-n-plus-one-suite` e `openspec validate caller-uid-identity --strict`
- [ ] 4.7 Abrir o PR (com autorização) seguindo `.github/pull_request_template.md`: `[VAN-87] Bug — Identificar o chamador pelo uid, não pelo e-mail do token`
