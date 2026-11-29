## Why

O tempo real do chat foi desenhado com uma assinatura por conversa: o app abre um socket STOMP para cada conversa aberta, não tem heartbeat, e ao reconectar recarrega a primeira página inteira do histórico. Isso gerou o único crash fatal do app em produção (VAN-108, `StompBadStateException` ao perder a conexão). Também impede a lista de conversas de atualizar em tempo real e não detecta conexão meia-morta. Esta change dá à API o que o app precisa para manter **uma conexão por usuário**, detectar quedas e sincronizar só o que faltou.

## What Changes

- **Canal por usuário.** Ao salvar uma mensagem, a API a publica para os dois participantes na user destination `/user/queue/conversation-events`. O evento leva o `conversationToken` e a mensagem. Uma única assinatura serve todas as conversas do usuário, inclusive a lista.
- **A sessão STOMP é identificada pelo `uid`** do JWT, o mesmo claim que o `@sec` usa, e não pelo `sub`.
- **Heartbeat de 10s** nos dois sentidos, no broker em memória. Conexão morta é derrubada em segundos, e não fica pendurada.
- **Sincronização por delta.** `GET /api/conversations/{token}/messages?after={messageToken}` devolve só as mensagens enviadas depois da mensagem informada, da mais antiga para a mais nova, até 100 por chamada.
- **Transição compatível.** Os builds publicados (1.0.0 até o 16) assinam `/topic/conversations/{token}`. A API continua publicando lá e aceitando essa assinatura até o build mínimo suportado ser o que usa o canal novo.
- O envio continua por REST, e frames `SEND` continuam recusados.

**Fora de escopo:**

- Canal compartilhado entre instâncias (`LISTEN/NOTIFY` do Postgres ou broker externo). A API roda numa instância só. O `ConversationMessagePublisher` continua sendo o único ponto que publica, então a troca futura fica num lugar só.
- Push. O FCM de mensagem nova já existe (`NotificationEventListener.notifyMessageSent`) e não muda.
- Remover o tópico legado. Isso entra numa change própria quando o build mínimo subir.

## Capabilities

### New Capabilities
- `chat-realtime-connection`: entrega em tempo real por conexão de usuário (user destination com evento de conversa), heartbeat e sincronização por delta depois de uma reconexão.

### Modified Capabilities

Nenhuma em `openspec/specs/`. O requisito "Stored messages are delivered in real time" do change `client-driver-chat`, ainda não arquivado, continua valendo para o tópico legado durante a transição. Esta capability passa a ser o contrato do canal novo.

## Impact

- **Código:** `config.WebSocketConfig` (heartbeat, `/queue`, handshake pelo `uid`), novo `config.UidHandshakeHandler`, `ConversationMessagePublisher` (publica nos dois destinos), `ConversationSubscriptionInterceptor` (aceita a fila do usuário), novo `ConversationEventDTO`, `ConversationMessageRepository`, `ConversationService` e `ConversationController` (delta `after`), chaves novas em `messages*.properties`.
- **API:** novo parâmetro `after` no `GET /api/conversations/{token}/messages`, nova destination STOMP `/user/queue/conversation-events`. Nada existente quebra.
- **Banco:** nenhuma migration. O índice `(conversation_id, sent_at desc)` já atende o delta.
- **Dependências:** nenhuma.
- **Mobile:** consumida pela change `chat-realtime-connection` do `vanep-mobile`, que resolve a VAN-108.
