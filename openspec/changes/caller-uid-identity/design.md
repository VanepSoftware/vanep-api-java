## Context

O access token da Vanep carrega dois identificadores do usuário:

| Claim | Valor | Estável? |
|---|---|---|
| `sub` | nome do principal no login, que é o **e-mail** nos fluxos de senha, Google (app e web) e cadastro | Não: muda com a troca de e-mail, e o e-mail antigo é liberado |
| `uid` | `users.token` | Sim: nunca muda nem é reaproveitado |

```mermaid
flowchart LR
    subgraph Hoje
        A["6 rotas"] -->|"requireSubject(jwt)"| B["findByEmail(sub)"]
        C["JwtTokenCustomizer"] -->|"principal.getName()"| D["findByEmail(e-mail do login)"]
    end
    subgraph Depois
        E["Todas as rotas"] -->|"requireCallerUid"| F["requireByToken(uid)"]
        G["JwtTokenCustomizer"] -->|"users.token do principal"| H["findByToken"]
    end
```

### Os seis pontos que ainda usam o `sub`

| Ponto | Chamada no controller | Busca no serviço |
|---|---|---|
| `DriverCnhController` (`POST`, `GET /api/driver-cnhs`) | `requireSubject(jwt)` | `DriverCnhService` linhas 75 e 107 |
| `VehicleController` (`POST`, `GET /api/vehicles`) | `requireSubject(jwt)` | `VehicleService` linhas 57 e 118 |
| `AssistantController` (6 rotas do motorista) | `requireSubject(jwt)` | `AssistantInviteService.resolveDriver`, `AssistantLinkService.resolveDriver` |
| `ClientRatingController` (`POST`) | `requireSubject(jwt)` | `ClientRatingService` linha 61 |
| `DriverRatingController` (`POST` e status) | `requireSubject(jwt)` | `DriverRatingService` linha 149 |
| `DependentController` (8 rotas) | repassa o `Jwt` | `DependentService.requireUser` e `isAdmin(jwt)` |

`AssistantController`, `DriverCnhController` e `VehicleController` já usam `requireCallerUid` em outras rotas, então a mesma classe mistura os dois jeitos hoje.

### O refresh

O `MobileGrantTokenIssuer` grava o principal do login na autorização (`Principal.class.getName()`), e o refresh do Spring Authorization Server reconstrói o contexto do token a partir dele. O `JwtTokenCustomizer` então faz `users.findByEmail(principal.getName())`:

```mermaid
sequenceDiagram
    participant App
    participant AS as Authorization Server
    participant DB as Banco
    App->>AS: login (old@vanep.com)
    AS->>DB: grava autorização (principal.name = old@vanep.com)
    App->>AS: troca de e-mail para new@vanep.com
    App->>AS: refresh
    AS->>DB: lê autorização
    AS->>DB: findByEmail("old@vanep.com")
    alt ninguém tem o e-mail
        AS-->>App: token sem uid/roles/permissions
    else outra conta tem o e-mail
        AS-->>App: token com o uid e as permissões da outra conta
    end
```

### Os principais guardados hoje

| Fluxo | Onde é montado | Principal | Tem `users.token`? |
|---|---|---|---|
| Senha (app) | `MobilePasswordGrantAuthenticationProvider` via `VanepUserDetailsService` | `VanepUserDetails` | Sim |
| Form login (web) | `VanepUserDetailsService` | `VanepUserDetails` | Sim |
| Google (app) | `MobileGoogleGrantAuthenticationProvider.userPrincipalOf` | `UsernamePasswordAuthenticationToken` com o e-mail (`String`) | Não |
| Google/Apple (web) | `VanepOidcUserService` | `DefaultOidcUser`, nome = claim `email` | Não |
| Login após o cadastro web | `SignupController.reauthenticate` | `UsernamePasswordAuthenticationToken` com o e-mail (`String`) | Não |

O `VanepUserDetails` aceita senha nula (o deserializer já cria com `eraseCredentials`), e a serialização da autorização (`OAuth2AuthorizationJackson`) já o conhece.

## Goals / Non-Goals

**Goals:**

- Nenhuma rota fora do servidor de autorização identifica o usuário pelo `sub`.
- Todo token emitido (login, código, refresh) tem os claims do usuário certo, resolvido pelo `users.token`.
- Nunca emitir token sem os claims do usuário: quando o usuário não pode ser resolvido, recusar com `invalid_grant`.
- Provar com testes e com QA real o cenário da troca de e-mail e do e-mail antigo reaproveitado.

**Non-Goals:**

- **Mudar o `sub`** para o `users.token`. O `sub` vai para o ID token e para os logs do admin, e o front do admin lê o e-mail dele. Com nenhuma rota lendo o `sub`, ele deixa de ser um risco. Fica para uma change própria, se fizer sentido.
- **Revogar tokens na troca de e-mail.** Com as rotas e o refresh resolvidos pelo `uid`, o token antigo continua sendo da mesma pessoa e não precisa ser revogado.
- **Compatibilidade com autorizações gravadas antes do deploy.** Não há produção. Essas autorizações caem na regra geral: sem `users.token` no principal, o refresh é recusado.
- Mudar `GoogleIdTokenValidator` e `VanepOidcUserService` no uso do `sub` do Google: ali o `sub` é do token do Google, e está certo.

## Decisions

### D1. O principal guardado sempre carrega o `users.token`

Em vez de buscar o usuário de outro jeito no customizer, todo login passa a guardar o identificador estável no próprio principal, que é o que o refresh recupera.

- **Google (app) e login após o cadastro web:** passam a montar um `VanepUserDetails` sem senha, com o e-mail como `username`, o `users.token` e a authority `ROLE_<tipo>`, embrulhado num `UsernamePasswordAuthenticationToken.authenticated`. Para não repetir essa montagem, ela fica num único factory estático, `VanepUserDetails.authenticatedFor(UserModel user)`, que devolve o `Authentication`. O `VanepUserDetailsService` continua montando o seu com senha, porque o `DaoAuthenticationProvider` precisa dela.
- **Google/Apple (web):** o `VanepOidcUserService` acrescenta o claim `uid` (o `users.token`) ao `OidcUserInfo` do usuário registrado. O nome continua sendo o claim `email`. O usuário ainda não registrado (`ROLE_PRE_REGISTER`) não ganha `uid` e não chega a receber token.

Alternativas descartadas:

- **Guardar o id numa coluna ou atributo da autorização.** O fluxo de código web grava a autorização dentro do Spring Authorization Server (`OAuth2AuthorizationCodeRequestAuthenticationProvider`), fora do nosso `MobileGrantTokenIssuer`, então seria preciso interceptar dois lugares. O principal já é gravado e recuperado nos dois fluxos.
- **Trocar o `findByEmail` por uma busca que "lembra" o e-mail antigo.** É paliativo: o e-mail antigo pode ser de outra pessoa, que é justamente o problema.

### D2. Um resolvedor único do `users.token` do principal

Uma classe `PrincipalUserTokenResolver` (`br.com.vanep.auth.oauth`) recebe o `Authentication` do contexto e devolve `Optional<String>`:

- se o principal for `VanepUserDetails`, devolve `getUserToken()`;
- se for `OidcUser`, devolve o claim `uid`;
- caso contrário, vazio.

Ela é pura (sem repositório) e testável sem Spring. O `JwtTokenCustomizer` a usa e não conhece os formatos dos principais.

### D3. O customizer resolve por `users.token` e recusa quando não resolve

```java
String userToken = resolver.resolve(principal).orElseThrow(JwtTokenCustomizer::unresolvedUser);
UserModel user = users.findByToken(userToken).orElseThrow(JwtTokenCustomizer::unresolvedUser);
```

`unresolvedUser()` devolve `new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_GRANT))`. O Spring Authorization Server já traduz essa exceção em HTTP 400 `{"error":"invalid_grant"}` no endpoint de token, e o `MobileTokenErrorResponseHandler` já trata `OAuth2AuthenticationException`. Os apps já tratam `invalid_grant` no refresh mandando para o login.

- Só vale para `ACCESS_TOKEN`. O refresh token e o ID token continuam saindo como hoje.
- O `findByToken` respeita o `@SoftDelete` do `UserModel`: conta removida não ganha token novo, o que é uma melhoria de brinde.
- Hoje não há `client_credentials`, então todo access token tem um usuário. Se um dia houver, o customizer precisa pular o principal de cliente explicitamente, e essa decisão fica registrada aqui.

### D4. As rotas resolvem o chamador pelo `uid`, como na VAN-86

- **Controller:** `@AuthenticationPrincipal Jwt jwt` vira `Authentication authentication`, e o chamador é `SecurityHelper.requireCallerUid(authentication)`.
- **Serviço:** o parâmetro `callerEmail` vira `callerUid`, e o `userRepository.findByEmail(...)` vira `userService.requireByToken(callerUid)`. Onde o serviço já depende do `UserService` (os de assistente), reaproveita-se a injeção. Os erros seguintes (`user.driver_profile.not_found`, `client.profile.not_found` etc.) não mudam.
- **`DependentService`:** deixa de receber o `Jwt` (que vazava detalhe de framework para o serviço, regra 9). Os métodos públicos passam a receber `String callerUid` e `boolean admin`, e o controller calcula o `admin` com `SecurityHelper.hasAuthority(authentication, "ROLE_ADMIN")`. O `isAdmin(Jwt)` que lia o claim `roles` some, porque o `JwtAuthenticationConverter` já transforma `roles` em authorities. Antes de trocar, confirmar no `SecurityConfig` que `ROLE_ADMIN` chega como authority (se não chegar, usar a permissão que o `@PreAuthorize` da rota já usa).

### D5. `SecurityHelper.requireSubject` é apagado

Sem o método, qualquer volta ao `sub` precisa ser escrita de propósito e aparece na revisão. Não vale criar um teste de arquitetura só para isso: o projeto não tem ArchUnit, e a remoção já resolve.

### D6. Testes com o `sub` diferente do e-mail atual

- **Rotas:** cada controller afetado ganha um teste de slice no estilo de `DriverDocumentControllerTest.aDriverWhoseEmailChangedStillListsTheirDocuments`, com `jwt().jwt(t -> t.claim("uid", uid).subject("old.address@vanep.com"))`. Também ganha um com o `sub` igual ao e-mail de **outra** conta, que precisa agir sobre o dono do `uid`, e um sem `uid` (401). Os testes existentes que montam o JWT só com `subject(...)` passam a montar com `uid`.
- **Customizer:** `JwtTokenCustomizerTest` troca o `skipsUnknownUser` por `refusesUnknownUser` e `refusesPrincipalWithoutUserToken`, e cobre os três formatos de principal.
- **Resolvedor:** teste unitário puro dos formatos (`VanepUserDetails`, `OidcUser` com e sem `uid`, `String`).
- **Fluxo:** em `MobileTokenFlowTest`, login por senha → troca de e-mail no banco → refresh, conferindo o `uid` do token novo. Depois, o mesmo com outra conta cadastrada no e-mail antigo. Repetir para o grant Google (`MobileGoogleGrantTest`) e o código web.

### D7. QA real (regra 55)

O script `scripts/qa/caller-uid-identity/qa.sh` sobe a API num PostgreSQL descartável e usa `scripts/qa/lib.sh`:

1. Login por senha do motorista A (`old@…`) e guarda do access e do refresh token.
2. `POST /api/user/me/email-change` para `new@…`, confirmação pelo link de verificação lido no Mailpit e conferência de que `users.email` mudou.
3. Com o access token antigo: `GET`/`POST /api/vehicles`, `GET`/`POST /api/driver-cnhs` e a lista de assistentes respondem 200/201 para A.
4. Cadastro de B com `old@…`. Com o token antigo de A, `POST /api/vehicles` cria a van em A, e B continua sem vans.
5. Refresh de A: o `uid` do token novo é o de A, e as `permissions` são as de A.
6. Mau uso: sem token (401), token inválido (401), refresh de uma autorização cujo usuário foi removido (`invalid_grant`), refresh de uma autorização com principal só de e-mail, plantada via SQL (`invalid_grant`).
7. O mesmo do passo 3 para um cliente (dependentes e avaliação do motorista vinculado).

O resultado vai para `qa.md`, com a tabela cenário → requisição → esperado → observado.

## Risks / Trade-offs

- **[Autorizações antigas deixam de renovar]** → Toda autorização gravada antes do deploy com Google ou cadastro web perde o refresh e exige novo login. Aceito: não há produção (decisão do dono da task).
- **[O `sub` continua sendo o e-mail do login]** → Um cliente que leia o `sub` como "e-mail atual" mostra o e-mail velho até o próximo login. Hoje o admin lê o e-mail do `/api/user/me`, não do token. Registrado como Non-Goal.
- **[O claim `uid` dentro do `OidcUser`]** → Ele também aparece em `oidcUser.getClaims()` na sessão web. É um identificador opaco e já sai no access token, então não expõe nada novo.
- **[Mexer em seis features numa branch só]** → O PR fica grande. Mitigação: as fases de `tasks.md` são independentes depois da fase 1, cada uma com os próprios testes, e podem ser revisadas commit a commit.
- **[Mudança de assinatura do `DependentService`]** → Os testes atuais passam um `Jwt` mockado. Eles são ajustados na mesma fase.

## Migration Plan

Sem migration de banco e sem backfill. O deploy é atômico: depois dele, sessões antigas que não carregam o `users.token` são mandadas para o login no próximo refresh. Para reverter, basta voltar o commit.

## Open Questions

- Nenhuma bloqueante. A troca do `sub` para o `users.token` fica para avaliar depois desta change.
