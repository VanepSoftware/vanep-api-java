> **Fase única** (decisão do time, ver `design.md` → "Entrega em fase única"). Um branch e um PR: `feat/VAN-108-chat-realtime-connection` → `main`. A change de mesmo nome no `vanep-mobile` consome este contrato. **Deploy da API antes do release do app.**

## Plano

| Fase | Conteúdo | Depende de | Paralela com |
|---|---|---|---|
| R1 | Handshake pelo `uid`, heartbeat 10s, fila do usuário com publicação dupla, interceptor, delta `after` | — | Mobile `chat-realtime-connection` |

## 0. Preparação

- [x] 0.1 Ler `constitution.md` inteiro antes de qualquer trabalho (`openspec/rules.md` regra 1)
- [x] 0.2 Revisar `proposal.md`, `design.md` e o spec `chat-realtime-connection`, e o design do `client-driver-chat` (D3–D6), que esta change estende
- [x] 0.3 Criar o branch `feat/VAN-108-chat-realtime-connection` a partir da `main` atualizada

## 1. Testes primeiro (regra 26)

- [x] 1.1 `UidHandshakeHandlerTest`: o principal devolvido tem `getName()` igual ao claim `uid`, mantém o mesmo JWT e as mesmas authorities. Sem `uid` (ou sem JWT), a sessão fica anônima e o interceptor recusa toda assinatura
- [x] 1.2 `ConversationMessagePublisherTest`: um envio gera `convertAndSendToUser` para o `uid` do cliente e o do motorista em `/queue/conversation-events`, com `ConversationEventDTO(conversationToken, message)`, e mantém o envio para `/topic/conversations/{token}`
- [x] 1.3 `ConversationSubscriptionInterceptorTest`: aceita `SUBSCRIBE` em `/user/queue/conversation-events`, aceita o tópico legado só para parte da conversa, recusa outro destino (`/topic/x`, `/user/queue/outra`, `/queue/conversation-events` sem o prefixo `/user`) e todo `SEND`
- [x] 1.4 Teste de repository (H2): a query do delta devolve as mensagens depois da âncora em ordem crescente, desempata pelo `id` mensagens com o mesmo `sent_at` sem pular nem repetir, respeita o limite e não traz mensagem de outra conversa
- [x] 1.5 `ConversationServiceTest`: o delta resolve a âncora dentro da conversa. Âncora inexistente ou de outra conversa gera 404 `conversation.message.not_found`
- [x] 1.6 Slice (`MockMvc` + segurança) do `GET /api/conversations/{token}/messages?after=`: 200 com lista crescente, lista vazia depois da última, teto de 100, 404 da âncora inválida, 403 de terceiro. Sem `after`, a resposta continua sendo a `Page` atual (regressão)
- [x] 1.7 Teste de integração STOMP (`@SpringBootTest` com porta aleatória e `WebSocketStompClient`), seguindo o que já existir em `src/test/java/br/com/vanep/conversation/realtime`. Cenários: a parte assinada na fila recebe o evento; o remetente também recebe; uma assinatura recebe eventos de duas conversas; um terceiro assinado na própria fila não recebe nada; envio recusado não publica; CONNECTED negocia `heart-beat:10000,10000`

## 2. WebSocket

- [x] 2.1 `config.UidHandshakeHandler` (D3): estende `DefaultHandshakeHandler` e, em `determineUser`, troca o principal por `new JwtAuthenticationToken(jwt, authorities, uid)`. Registrar em `registry.addEndpoint("/api/ws").setHandshakeHandler(...)`
- [x] 2.2 `WebSocketConfig` (D4): `enableSimpleBroker("/topic", "/queue")` com `setHeartbeatValue(new long[] {10000, 10000})` e um `ThreadPoolTaskScheduler` próprio (`setTaskScheduler`). Prefixo de user destination padrão (`/user`)
- [x] 2.3 `ConversationSubscriptionInterceptor` (D6): aceitar `/user/queue/conversation-events` e manter a regra do tópico legado. Atualizar o comentário do `SEND` só se ficar desatualizado (regra 51)

## 3. Publicação

- [x] 3.1 `ConversationEventDTO(String conversationToken, ConversationMessageResponseDTO message)` em `conversation.dto` (D2)
- [x] 3.2 O `ConversationMessageSentEvent` precisa levar os `uid`s das duas partes, para o publisher não consultar o banco depois do commit. Incluir `clientUid` e `driverUid` no record, preenchidos pelo `ConversationService.sendMessage` a partir da conversa já carregada. Ajustar o `NotificationEventListener` só se ele puder reaproveitar esses campos sem mudar de comportamento
- [x] 3.3 `ConversationMessagePublisher` (D1, D6): `convertAndSendToUser` para os dois `uid`s e o `convertAndSend` legado, ainda em `AFTER_COMMIT`

## 4. Delta `after`

- [x] 4.1 `ConversationMessageRepository`: query das mensagens da conversa com `(sent_at, id) > (:anchorSentAt, :anchorId)`, `order by sent_at asc, id asc`, limitada a 100. Resolver a âncora por token **e** conversa
- [x] 4.2 Chave `conversation.message.not_found` em `messages.properties` e `messages_pt_BR.properties` (regra 46)
- [x] 4.3 `ConversationService.listMessagesAfter(token, afterToken)` devolvendo `List<ConversationMessageResponseDTO>`
- [x] 4.4 `ConversationController`: o mesmo `GET /{token}/messages` com `@RequestParam(required = false) String after`. Com `after`, delega ao delta. Sem ele, mantém a página. Mesmo `@PreAuthorize` (`@sec.isConversationParty`). Se a assinatura dupla ficar confusa no controller, separar em dois métodos com `params = "after"` e `params = "!after"`
- [x] 4.5 Rodar `make audit-n-plus-one` se a query do delta ler associações no mapper (regra 17)

## 5. QA contra a API rodando (regra 55)

- [x] 5.1 Subir a API do branch contra um Postgres descartável, com tokens reais do password grant mobile para cliente, motorista e um terceiro
- [x] 5.2 `scripts/qa/chat-realtime-connection/qa.sh` + `realtime.mjs` (Node, STOMP 1.2 sobre o WebSocket nativo, reaproveitando o formato de `scripts/qa/client-driver-chat`). Caminho feliz: cada cenário do spec, para cliente e motorista, incluindo a publicação dupla (um assinante legado e um da fila recebem a mesma mensagem) e o heartbeat negociado
- [x] 5.3 Uso indevido: handshake sem token e com token inválido (401); `SUBSCRIBE` na fila com destino forjado (`/user/{outro-uid}/queue/...`, `/queue/conversation-events` cru); tópico legado de conversa alheia; `SEND`; `after` vazio, inexistente, de outra conversa e de conversa alheia; envio recusado não gera evento; cliente que para de mandar heartbeat é desconectado
- [ ] 5.4 Conferir a cadeia de produção (Cloudflare → `cloudflared` → Nginx da VAN-113, se já estiver no ar → API): upgrade do WebSocket repassado e idle timeout maior que 10s em cada salto. O checklist está na VAN-113. Registrar o resultado no `qa.md`
- [x] 5.5 `openspec/changes/chat-realtime-connection/qa.md`: como rodar e a tabela cenário → requisição → esperado → observado

## 6. Fechamento

- [x] 6.1 `make lint` e `./mvnw verify` (regras 44 e 52)
- [ ] 6.2 Evidência na descrição do PR, só se o autor achar necessário (regra 56): saída e gravação do QA, mais o app do branch do mobile rodando no emulador contra esta API
- [ ] 6.3 PR em pt-BR, título com `VAN-108`, link para o `qa.md` com a contagem de cenários aprovados, status de testes e lint (regra 47)
