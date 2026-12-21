## Why

O access token identifica o usuário de duas formas: `sub`, o e-mail que ele tinha **no login** (nos dois grants, senha e Google), e `uid`, o `users.token`, que nunca muda nem é reaproveitado. Quase toda a API resolve o chamador pelo `uid`, mas ainda há dois lugares que usam o e-mail, e os dois quebram depois de uma troca de e-mail (`EmailVerificationService.promotePendingEmail`):

- **Seis pontos da API fazem `findByEmail(jwt.getSubject())`** (`DriverCnhController`, `AssistantController`, `VehicleController`, `ClientRatingController`, `DriverRatingController` e `DependentService`). Com o token ainda válido, o usuário passa a receber 404 "Conta não encontrada". E, como a troca libera o e-mail antigo, se outra conta se cadastrar com ele, essas rotas passam a agir sobre essa outra conta.
- **O refresh monta o token novo pelo e-mail antigo.** O `JwtTokenCustomizer` faz `findByEmail(principal.getName())`, e no refresh esse nome é o que ficou guardado na autorização no dia do login. Se ninguém tem mais aquele e-mail, o token novo sai **sem `uid`, `roles` e `permissions`**. Se outra conta se cadastrou com ele, o token novo sai **com o `uid` e as permissões dessa outra conta**: tomada de conta via refresh, válida em toda a API.

É a dívida registrada no R4 da change `driver-credentials-review` (VAN-86), que corrigiu só os documentos. Ainda não há produção, então a correção pode ser direta, sem compatibilidade com autorizações já emitidas.

## What Changes

- **Todo login guarda o `users.token` no principal da autorização.** Senha e form login já usam `VanepUserDetails`. O grant Google do app e o login do cadastro web passam a usá-lo também, e o login Google/Apple da web passa a ter o claim `uid` no `OidcUser`.
- **O `JwtTokenCustomizer` resolve o usuário pelo `users.token`** tirado do principal, nunca pelo e-mail.
- **Sem usuário resolvido, não há token:** se o principal não tem `users.token`, ou se a conta não existe mais, a emissão (login, troca do código ou refresh) é recusada com `invalid_grant`, e o cliente precisa fazer login de novo. Hoje o customizer emite um token sem `uid`. **BREAKING** só para autorizações gravadas antes do deploy, que não existem em produção.
- **As seis rotas resolvem o chamador pelo `uid`:** os controllers trocam `@AuthenticationPrincipal Jwt` por `Authentication` e `SecurityHelper.requireCallerUid`, e os serviços trocam `findByEmail(callerEmail)` por `userService.requireByToken(callerUid)`. O `DependentService` deixa de receber o `Jwt`.
- **`SecurityHelper.requireSubject` é removido.** Sem ele, nenhum código de rota consegue identificar o usuário pelo `sub`.
- O `sub` continua sendo o e-mail do login. Mudá-lo está fora do escopo (ver `design.md`).
- **QA real (regra 55)** com troca de e-mail, token antigo, refresh e reaproveitamento do e-mail antigo por outra conta.

## Capabilities

### New Capabilities

- `caller-identity`: toda rota autenticada identifica o usuário da Vanep pelo `uid` do access token, nunca pelo `sub` (e-mail), e continua funcionando para o mesmo usuário depois de uma troca de e-mail.
- `access-token-issuance`: o servidor de autorização monta os claims do usuário a partir de um identificador estável guardado no principal, em todos os fluxos de login e no refresh, e recusa emitir um token quando não consegue resolver o usuário.

### Modified Capabilities

(nenhuma: não há spec principal para autenticação ou para as rotas afetadas em `openspec/specs/`)

## Impact

- **Servidor de autorização (`br.com.vanep.auth`):** `JwtTokenCustomizer`, `VanepUserDetails`, `MobileGoogleGrantAuthenticationProvider`, `VanepOidcUserService`, `SignupController` (login após o cadastro web) e `SecurityHelper`.
- **Rotas e serviços:** `drivercnh`, `vehicle`, `assistant` (`AssistantInviteService`, `AssistantLinkService`), `clientrating`, `driverrating`, `dependent`.
- **Contrato HTTP:** nenhuma rota muda de caminho, corpo ou status no caminho feliz. Muda o comportamento depois de uma troca de e-mail (as rotas passam a funcionar) e o refresh, que passa a devolver `invalid_grant` quando o usuário não pode ser resolvido.
- **Apps:** o mobile e o admin já tratam `invalid_grant` no refresh como sessão expirada (vão para o login). Nada a mudar neles.
- **Banco:** nenhuma migration.
- **Testes:** testes de slice de cada rota com o `sub` diferente do e-mail atual; testes do customizer e dos fluxos de token (senha, Google, código web, refresh) depois de uma troca de e-mail.
- **QA:** `scripts/qa/caller-uid-identity/qa.sh` e `openspec/changes/caller-uid-identity/qa.md`.
