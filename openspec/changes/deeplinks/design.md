## Context

- **API:** os dados do push já saem do `notification.data` (JSON), mas sem URL; os e-mails montam links só para páginas web da API (`vanep.app.base-url`); o convite da família usa `vanep.app.invite-base-url`.
- **App:** a navegação é imperativa (`app.dart`), sem `go_router`. O push já tem `PushMessageRouter`, `PushNavigationCubit` (destino pendente) e `PushNavigationListener`, mas escolhe a tela por `type` e não bate com a API.
- **Site:** Next.js na Vercel, sem `public/.well-known`. O `vanep.com.br` responde **308 para `www.vanep.com.br`**.

## Goals / Non-Goals

**Goals:** um link `https` só por destino, que funciona vindo de push, notificação in-app, e-mail, WhatsApp e navegador; cai numa página do site sem o app; Android verificado já; iOS pronto para ligar.

**Non-Goals:** `go_router` no app; deeplink que executa ação; link com dado pessoal.

## Decisions

### D1. Prefixo `/deeplink/` com rotas em pt-BR

O VAN-100 propunha rotas na raiz (`/convite/...`, `/propostas/...`). O prefixo único é melhor porque o `vanep.com.br` também serve o site e o admin: um `pathPrefix` só no Android, um `/deeplink/*` só no AASA e no `assetlinks.json`, uma página de reserva catch-all e nenhum risco de o app capturar `/admin` ou `/termos`. `/convite/*` fica como alias porque o app já compartilha esse link.

| Rota | Quem abre | Tela | Origem |
|---|---|---|---|
| `/deeplink/home` | todos | home do papel | reserva |
| `/deeplink/convite/{code}` | responsável | aceitar convite da família | VAN-57 (alias `/convite/{code}`) |
| `/deeplink/convite-assistente` | assistente | home do assistente, que já mostra o convite pendente (sem token: o aceite olha só a sessão) | e-mail `assistant-invite` (VAN-22) |
| `/deeplink/conversas/{conversationToken}` | as duas partes | chat | push `CHAT_MESSAGE` |
| `/deeplink/solicitacoes/{requestToken}` | as duas partes | detalhe da solicitação | e-mails `service-request-*` |
| `/deeplink/propostas/{proposalToken}` | as duas partes | detalhe da proposta | push e e-mails de proposta |
| `/deeplink/contratos/{contractToken}` | as duas partes | detalhe do contrato | push `PROPOSAL_ACCEPTED` e `CONTRACT_*`, e-mails de contrato |
| `/deeplink/motorista/cadastro` | motorista | situação do cadastro | `DRIVER_APPROVED`/`REJECTED`, e-mails |
| `/deeplink/motorista/documentos` | motorista | pendências de documento | e-mail `document-rejected` |

A tela certa para "as duas partes" sai do papel da sessão, não da URL: um link serve ao cliente e ao motorista. Uma rota sem tela no app ainda cai em `/deeplink/home`.

### D2. Campo `deeplink`, não `link`

O nome é o mesmo da propriedade e do prefixo da URL. Ele fica no `notification.data`, então o push e a lista usam o mesmo valor. A API continua mandando `type` e os tokens; o app usa `type` só quando não há `deeplink` (notificações antigas).

### D3. Host por ambiente

- API: `vanep.app.deeplink-base-url` (com esquema), default `http://localhost:3000`, prod `https://www.vanep.com.br`.
- **Host canônico `www.vanep.com.br`:** hoje `vanep.com.br` responde 308 para `www`, e a verificação de App Links e de Universal Links não segue redirect. Todo link sai com `www`, e os `.well-known` são servidos em `www`. Se um dia o domínio principal na Vercel virar o sem `www`, basta trocar a env e o `.env` do app.
- App: `DEEPLINK_HOST` (só host) no `.env`. O `build.gradle.kts` lê e injeta no manifest (o build falha sem ele), e o `Environment` expõe para o resolver, que recusa host diferente.
- Staging: o filtro do app aceita um host só por build. Se staging tiver site próprio (ex. `staging.vanep.com.br`), o build de staging usa esse host e o site de staging serve os mesmos `.well-known`. **Em aberto.**

### D4. Mobile sem `go_router`

O app navega de forma imperativa, pelo `app.dart`. O resolver devolve um `PushNavigationTarget`, cujo sealed class ganha alvos com token (`ProposalPushTarget(token)`, `ContractPushTarget(token)`, `ServiceRequestPushTarget(token)`, `InvitePushTarget(code)`, `AssistantInvitePushTarget(code)`, `DriverStatusPushTarget`, `DriverDocumentsPushTarget`, `HomePushTarget`), e o `PushNavigationCubit`/`PushNavigationListener`, que já existem, abrem a tela. O `PushMessageRouter` passa a ler `deeplink` antes de `type`. `FlutterDeepLinkingEnabled` = false no Android e no iOS, para o Flutter não navegar duas vezes.

### D5. iOS preparado, desligado

Ficam prontos `Runner.entitlements` com `applinks:$(DEEPLINK_HOST)`, o `CODE_SIGN_ENTITLEMENTS` no projeto e o AASA no site com `<TEAM_ID>` como pendente. Sem Team ID, a capability não é ligada no perfil de provisionamento. Ligar depois é configuração, sem mudar código (task no Genwork).

### D6. Segurança

O link só abre a tela: aceitar convite, aceitar proposta ou assinar pede confirmação, e a API confere de novo. A URL leva só tokens opacos e códigos de convite, nunca nome, e-mail ou CPF. Um recurso de outra pessoa (403/404) leva à home do papel com uma mensagem. A página de reserva não chama a API com o token.

## Risks / Trade-offs

- **Verificação do Android falha em silêncio** se o `assetlinks.json` vier com redirect (`www`), sem `application/json` ou sem o SHA-256 do Play App Signing. Mitigação: teste do arquivo no frontend e o `pm get-app-links` no QA.
- **Versões antigas do app** ignoram `deeplink`. Mitigação: `type` e tokens continuam, e o app novo também entende `type` com nome de enum.
- **Link aberto dentro de apps** (Gmail, WhatsApp) às vezes abre o navegador interno. A página de reserva tem um botão "Abrir no app".

## Open Questions

1. Host de staging (D3).
2. Team ID da Apple (D5).
3. Qual das duas chaves de assinatura do Play assina os aparelhos hoje (o `assetlinks.json` lista as duas).
4. URLs das lojas para a página de reserva.
