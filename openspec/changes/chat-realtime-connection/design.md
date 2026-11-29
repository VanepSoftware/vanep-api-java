## Context

O tempo real do chat (change `client-driver-chat`, fase B3) publica cada mensagem em `/topic/conversations/{token}`, e o `ConversationSubscriptionInterceptor` autoriza a assinatura com `@sec.isConversationParty`. O app abre um `StompClient` por conversa aberta e, ao reconectar, recarrega a primeira página do histórico.

Problemas que isso causa:

- **Um socket por conversa.** Cada conversa aberta paga handshake e JWT próprios, e a lista de conversas não recebe nada em tempo real.
- **Sem heartbeat.** O `enableSimpleBroker("/topic")` não tem `TaskScheduler`. Uma conexão meia-morta (rede móvel, Android matando o processo) só é notada quando o TCP desiste, e o callback de queda chega em estado inconsistente. É o contexto da VAN-108.
- **Ressincronização cara.** Cada reconexão baixa 30 mensagens, mesmo quando nada foi perdido.

Restrições:

- A API roda numa instância só: um container no VPS, via `docker compose`, pelo `cd.yml`.
- Os builds 1.0.0 (10 a 16) que estão na rua assinam o tópico por conversa.
- O push de mensagem nova já existe (`NotificationEventListener.notifyMessageSent`, pela fila de jobs) e cobre o app em background.

## Goals / Non-Goals

**Goals:**

- Uma assinatura por usuário entrega os eventos de todas as conversas dele.
- Detectar conexão morta em até ~30s, dos dois lados.
- Dar ao app um delta para sincronizar só o que faltou.
- Não quebrar os builds publicados.

**Non-Goals:**

- Escalar para mais de uma instância (canal compartilhado). Fica para quando houver uma segunda instância.
- Mudar o push, a cifragem ou o envio por REST.
- Contador de não lidas, "digitando..." ou confirmação de leitura.

## Decisions

### D1 — User destination em vez de tópico por conversa

O `ConversationMessagePublisher` chama `convertAndSendToUser(uid, "/queue/conversation-events", event)` para o usuário do cliente e o do motorista. O app assina uma vez `/user/queue/conversation-events`.

**Por quê:** o Spring resolve `/user/...` para a sessão do próprio usuário. Ninguém consegue assinar a fila de outro, então essa assinatura não precisa de checagem por conversa. A autorização fica implícita em quem o servidor escolhe como destinatário, e esses são exatamente as duas partes da conversa.

**Alternativa descartada:** manter o tópico por conversa e fazer o app assinar várias numa conexão só. Continua exigindo uma assinatura e uma checagem `@sec` por conversa, e a lista de conversas teria que assinar todas.

### D2 — O evento carrega a conversa e a mensagem

`ConversationEventDTO(String conversationToken, ConversationMessageResponseDTO message)`. É o mesmo conteúdo do `ConversationMessageSentEvent`, mas como DTO de resposta (regra 12). A mensagem mantém o formato da resposta REST, então o app reaproveita o parser que já tem.

O remetente também recebe o evento (D1 manda para os dois). Isso sincroniza outras sessões do mesmo usuário, e o app deduplica pelo token da mensagem.

### D3 — A sessão STOMP é nomeada pelo `uid`, não pelo `sub`

O `JwtAuthenticationToken` usa o claim `sub` como `getName()`, e é por esse nome que o Spring resolve `/user/...`. O resto da API identifica o usuário pelo claim `uid` (`SecurityHelper.getCallerUid`), e é o `uid` que o publisher conhece (`conversation.getClient().getUser().getToken()`).

Um `UidHandshakeHandler` (subclasse de `DefaultHandshakeHandler`, em `config`) devolve `new JwtAuthenticationToken(jwt, authorities, uid)`. O principal continua sendo uma `Authentication` com o mesmo JWT e as mesmas permissões. Só o nome muda, e o interceptor e o `@sec` seguem funcionando. Handshake sem `uid` é recusado.

**Alternativa descartada:** `JwtAuthenticationConverter.setPrincipalClaimName("uid")`. Mudaria o `getName()` de toda a API, não só do socket.

### D4 — Heartbeat de 10s no broker em memória

`enableSimpleBroker("/topic", "/queue").setHeartbeatValue(new long[] {10000, 10000}).setTaskScheduler(...)`, com um `ThreadPoolTaskScheduler` próprio do WebSocket. Sem o scheduler, o Spring ignora o heartbeat. O broker fecha a sessão que fica sem receber nada além da janela negociada.

**Por que 10s:** é o mesmo valor que o app pede. Rede móvel derruba conexões ociosas em 30–60s, e 10s fica bem abaixo disso sem custo relevante: um frame de 1 byte a cada 10s por sessão.

### D5 — Delta por token da mensagem âncora

`GET /api/conversations/{token}/messages?after={messageToken}`. O serviço resolve a âncora dentro da conversa e devolve as mensagens com `(sent_at, id) > (âncora.sent_at, âncora.id)`, em ordem crescente, `limit 100`.

- **Por que token e não data:** a regra 13 manda usar token público. Uma data também perderia mensagens com o mesmo `sent_at` da âncora. O desempate pelo `id` interno fica só dentro da query.
- **Por que lista e não `Page`:** o delta não tem página nem total. O app repete a chamada enquanto receber 100.
- **Âncora inválida (404 `conversation.message.not_found`):** quando o token não existe ou é de outra conversa, o app volta a carregar a primeira página. Não existe rota que apague mensagem, então isso não deve acontecer na prática.
- O índice `(conversation_id, sent_at desc)` atende a query. Não há migration.

A lista de conversas não precisa de delta. Ao reconectar, o app recarrega `GET /api/conversations/me`, que já é uma query só.

### D6 — Publicação dupla durante a transição

O publisher envia para a fila de cada usuário e também para `/topic/conversations/{token}`. O interceptor aceita `SUBSCRIBE` em `/user/queue/conversation-events` sem checagem extra (D1) e no tópico legado com a checagem `@sec` de hoje, e recusa qualquer outro destino e todo `SEND`.

O tópico legado sai numa change própria, quando o build mínimo suportado for o que usa o canal novo. Até lá, cada mensagem gera três envios em memória, o que é irrelevante numa instância só.

### D7 — Sem interface nova para o canal compartilhado

O `ConversationMessagePublisher` já é o único ponto que publica. Quando houver uma segunda instância, a troca será feita nele: publicar o token da mensagem por `LISTEN/NOTIFY` do Postgres, e cada instância entrega aos seus sockets. Criar agora uma interface com uma implementação só seria abstração sem uso.

### Fluxo

```
 app (1 conexão por usuário)                 API
     │ WS /api/ws  Bearer JWT ─────────────▶ resource server valida
     │                                        UidHandshakeHandler: principal = uid
     │ CONNECT heart-beat:10000,10000 ─────▶ CONNECTED heart-beat:10000,10000
     │ SUBSCRIBE /user/queue/conversation-events
     │
     │ POST /conversations/{t}/messages ───▶ salva ─ commit ─▶ ConversationMessagePublisher
     │◀── {conversationToken, message} ──────────────────────── fila do cliente e do motorista
     │                                                          + /topic/conversations/{t} (legado)
     │ (caiu, reconectou)
     │ GET /conversations/{t}/messages?after={última} ─▶ só o que faltou
     │ GET /conversations/me ─────────────────────────▶ lista atualizada
```

## Risks / Trade-offs

- **[A conexão vive mais e o JWT expira com ela aberta]** Agora o socket fica aberto o tempo todo com o app em foreground, não só com o chat aberto. → O handshake valida o token uma vez, como hoje. O envio é por REST, então nada é escrito com token vencido. O pior caso é continuar recebendo eventos das próprias conversas. O app reconecta com o token atual a cada volta do background.
- **[Reconexões sincronizadas sem jitter]** O app usa backoff fixo, por decisão de produto. Num restart da API, todos tentam reconectar nos mesmos instantes. → Aceito: uma instância e poucos usuários. O handshake não passa pelo `RateLimitingFilter`, que só limita `POST /api/auth/**`. Se a base crescer, reavaliar.
- **[Proxy na frente da API]** Se houver nginx ou outro proxy no VPS, um idle timeout menor que o heartbeat derruba conexões saudáveis. → Conferir no servidor durante o QA (tarefa 5.4).
- **[Evento perdido durante a queda]** O que for publicado com o socket caído não é reentregue. → O delta (D5) recupera ao reconectar, e o histórico REST continua sendo a fonte da verdade.

## Migration Plan

1. Deploy da API. É aditivo: o tópico legado continua igual, e os builds atuais não percebem nada.
2. Release do app com o canal novo.
3. Quando o build mínimo suportado for o novo, uma change separada remove o tópico legado e a checagem do interceptor.

**Rollback:** reverter o deploy. Antes do release do app, não há impacto. Depois dele, o app novo perde o tempo real, porque depende da fila do usuário, mas continua funcional: o histórico vem por REST, e o delta roda a cada volta do foreground. A API antiga recusa a assinatura da fila com ERROR, então o app fica reconectando no teto do backoff (30s) até a API voltar. Por isso o deploy da API vai antes do release do app.

## Open Questions

- Quando remover o tópico legado depende da política de build mínimo (forçar atualização). Não bloqueia esta change.

## Entrega em fase única

Por decisão do time, esta change sai numa **fase só**, um PR na API (e um no mobile, na change de mesmo nome), em vez do fatiamento por camada das regras 36–41. O escopo da API é pequeno (estimativa: ~250 linhas de produção, ~350 de teste, 2 arquivos novos de produção) e fica dentro do teto da regra 41.

| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| R1 | Handshake pelo `uid`, heartbeat, fila do usuário com publicação dupla, interceptor, delta `after` | — | Mobile `chat-realtime-connection` (o mobile vai para a loja depois do deploy da API) |
