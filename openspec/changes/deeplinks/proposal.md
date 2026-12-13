## Why

Nada abre o app numa tela específica a partir de fora dele (VAN-100):

- **Push:** o app escolhe a tela pelo `type` dos dados e espera `chat`, `proposal` e `contract`. A API manda o nome do enum (`CHAT_MESSAGE`, `PROPOSAL_ACCEPTED`, …), então **nenhum push redireciona hoje**. Mesmo alinhado, só abriria listas, nunca uma proposta ou um contrato específico. O app também espera `counterpartName`, que a API não manda.
- **Convite da família:** a API gera `https://vanep.com.br/convite/{code}`, mas não há App Links/Universal Links nem página no site: o link dá 404.
- **E-mails:** só verificação, troca de e-mail e senha têm link (páginas web da API). Proposta, contrato, convite de assistente (VAN-22), revisão de motorista e de documentos dizem "abra o aplicativo" sem link.

A solução é um padrão só, por URL: um host de deeplink por ambiente, uma classe que monta todas as URLs, o campo `deeplink` no push e na notificação salva, e no app um handler único (`app_links` + FCM) com um resolver `Uri → tela` e um destino pendente até o login. Vale para Android, **iOS** e **e-mails**.

## What Changes

- **Um formato de link:** `https://{host}/deeplink/{rota}`, só `https`, sem esquema próprio (`vanep://`). O prefixo único permite um filtro só no Android, um caminho só no iOS e uma página de reserva só no site, sem o app capturar páginas do site (`/admin`, `/termos`, `/privacidade`).
- **Host por ambiente:** `vanep.app.deeplink-base-url=${VANEP_DEEPLINK_BASE_URL:http://localhost:3000}` (default só para dev; `application-prod` e `application-staging` exigem a env, sem default), separado do `vanep.app.base-url` (API), porque a API e os links ficam em hosts diferentes. Produção: `https://www.vanep.com.br` (ver D3: o domínio sem `www` redireciona).
- **Classe central `Deeplinks`** (`shared/deeplink`), um método por rota, tokens com `encode`. Todo link de push, notificação e e-mail sai dela. O `invite-base-url` da família passa a sair dela (`/deeplink/convite/{code}`); `/convite/{code}` continua aceito como alias.
- **Push e notificação in-app:** cada notificação ganha `deeplink` em `notification.data` (já é JSON, sem migration). Como o push manda o `data` salvo, o app navega pelo mesmo campo no toque do push e na lista de notificações. `type` e os tokens continuam para compatibilidade. O chat ganha `counterpartName`.
- **E-mails:** botão "Abrir no app Vanep" com o deeplink nos templates de proposta, solicitação, contrato, convite de assistente e revisão de motorista/documento. Verificação de e-mail, troca de e-mail e senha **continuam** nas páginas web da API (fora de escopo, ver VAN-131).
- **App (`vanep-mobile`):** `app_links`, `AppLinkHandler` único (link a frio, link com app aberto, toque no push e item da lista), resolver `Uri → PushNavigationTarget` reaproveitando os `open*` que já existem no `app.dart`, e destino pendente até o login. Android com `autoVerify`. iOS com Associated Domains **preparado**, ligado quando houver Team ID.
- **Site (`vanep-frontend`):** `/.well-known/assetlinks.json`, `/.well-known/apple-app-site-association` e a página de reserva `/deeplink/[...path]` (e `/convite/[code]`).

**Fora de escopo:** migrar o app para `go_router`; links de senha e verificação abrindo o app; links das lojas na página de reserva enquanto o app não está publicado; Universal Links ativos no iOS (depende do Team ID da Apple).

## Capabilities

### New Capabilities

- `deeplink-routing`: formato das URLs, host por ambiente, classe `Deeplinks` e tabela de rotas.

### Modified Capabilities

- `fcm-push-sending`: o `data` do push e da notificação salva ganha `deeplink` (e `counterpartName` no chat).
- E-mails transacionais: os templates listados ganham o botão com o deeplink.

## Impact

- **API:** `shared/deeplink/Deeplinks`, `NotificationEventListener`, `ContractNoticeService`, `NegotiationEmailService`, `ContractSignatureEmailService`, `AssistantInviteService`, `DriverNotificationService`, `DocumentNotificationService`, `FamilyInviteService`, 11 templates em `templates/email/`, `application*.properties`.
- **Mobile:** `pubspec.yaml` (`app_links`), `AndroidManifest.xml`, `build.gradle.kts` (placeholder do host), `Info.plist`, `Runner.entitlements`, `lib/core/deeplink/*`, `lib/modules/push_notifications/*`, `.env`/`.env.example` (`DEEPLINK_HOST`).
- **Frontend:** `public/.well-known/*`, `next.config.ts` (`Content-Type` do AASA), `src/app/(routes)/deeplink/[...path]`, `src/app/(routes)/convite/[code]`.
- **Fora do código:** SHA-256 do Play App Signing (devops), Team ID da Apple (pendente), `VANEP_DEEPLINK_BASE_URL` em staging e prod, novo release do app.
