## 1. API — base (`vanep-api-java`) — PR 1, branch `VAN-100/deeplinks`

- [x] 1.1 `vanep.app.deeplink-base-url=${VANEP_DEEPLINK_BASE_URL:http://localhost:3000}` em `application.properties`; staging e prod pela env, sem default (`application-prod`/`application-staging`): sem a env a API não sobe
- [x] 1.2 `shared/deeplink/Deeplinks` com um método por rota da tabela D1 (tokens com `encode`, sem barra dupla)
- [x] 1.3 `FamilyInviteService.inviteUrlOf` passa a usar `Deeplinks.familyInvite`; `vanep.app.invite-base-url` sai
- [x] 1.4 Testes unitários do `Deeplinks` (cada rota, base com e sem barra final, token com caractere especial)

## 2. API — push e notificação in-app — PR 1

- [x] 2.1 `NotificationEventListener`: `deeplink` no `data` de cada tipo (chat → conversas, proposta recebida/recusada → propostas, proposta aceita e `CONTRACT_*` → contratos, `DRIVER_*` → motorista/cadastro)
- [x] 2.2 `counterpartName` no `data` do chat
- [x] 2.3 `ContractNoticeService`/`notifyContractSignature` com `deeplink`
- [x] 2.4 Testes: cada `NotificationType` sai com `deeplink` válido e sem dado pessoal na URL

## 3. API — e-mails — PR 2, branch `VAN-100/deeplinks-emails` (sobre a PR 1)

- [x] 3.1 Fragmento Thymeleaf de botão "Abrir no app Vanep" reaproveitado pelos templates
- [x] 3.2 `deeplink` nas variáveis e botão em: `proposal-sent`, `proposal-accepted`, `proposal-declined`, `proposal-adjustment-requested`, `service-request-sent`, `service-request-declined`, `contract-signed`, `contract-cancelled`, `assistant-invite` (VAN-22, com o token do convite: o assistente já tem conta e não há código), `driver-approved`, `driver-rejected`, `document-rejected`
- [x] 3.3 Testes dos serviços de e-mail com o link esperado

## 4. Mobile (`vanep-mobile`)

- [ ] 4.1 `app_links` no `pubspec.yaml`; `DEEPLINK_HOST` no `.env.example` e no `Environment`
- [ ] 4.2 Android: `intent-filter` `autoVerify` (`https`, `${deeplinkHost}`, `pathPrefix` `/deeplink` e `/convite`), placeholder lido do `.env` no `build.gradle.kts` (falha sem ele), `flutter_deeplinking_enabled` = false
- [ ] 4.3 iOS: `Runner.entitlements` com `applinks:$(DEEPLINK_HOST)`, `CODE_SIGN_ENTITLEMENTS`, `FlutterDeepLinkingEnabled` = false (sem ligar a capability, ver D5)
- [ ] 4.4 Resolver `Uri → PushNavigationTarget` (D1, D4) e novos alvos com token
- [ ] 4.5 `AppLinkHandler`: link a frio, stream de links, toque no push e item da lista; `deeplink` antes de `type`; `type` com nome de enum como reserva
- [ ] 4.6 Destino pendente sem sessão, aberto depois do login; papel errado ou 403/404 → home com mensagem
- [ ] 4.7 Telas por token: proposta, contrato e solicitação a partir do token (GETs `/api/{clients|drivers}/me/...` e `/api/contracts/{token}`)
- [ ] 4.8 Testes do resolver, do handler e do pendente

## 5. Site (`vanep-frontend`)

- [ ] 5.1 `public/.well-known/assetlinks.json` (`com.vanep.vanep_mobile`, `/deeplink/*` e `/convite/*`) com os SHA-256 das duas chaves de assinatura do Play (atual e anterior), e teste do arquivo
- [ ] 5.2 `public/.well-known/apple-app-site-association` com `<TEAM_ID>` pendente, `Content-Type: application/json` no `next.config.ts`
- [ ] 5.3 Página de reserva `/deeplink/[...path]` e `/convite/[code]`: botão "Abrir no app", código quando houver, lojas "em breve"; sem chamada à API
- [ ] 5.4 Conferir que `https://www.vanep.com.br/.well-known/*` responde 200 sem redirect

## 6. QA

- [ ] 6.1 Android: `adb shell pm get-app-links com.vanep.vanep_mobile` verificado; `am start -a VIEW -d` em cada rota, a frio e com o app aberto
- [ ] 6.2 Cada push tocado com o app fechado, em segundo plano e aberto
- [ ] 6.3 Cada e-mail aberto no Gmail do aparelho
- [ ] 6.4 Sem sessão, papel errado, token desconhecido, recurso de outra pessoa
- [ ] 6.5 Sem o app: página de reserva no navegador

## Pendências fora do código (Genwork)

- Team ID da Apple + Associated Domains (iOS)
- SHA-1/SHA-256 da chave de assinatura atual no Firebase (VAN-141)
- Host de staging
- Links das lojas na página de reserva
