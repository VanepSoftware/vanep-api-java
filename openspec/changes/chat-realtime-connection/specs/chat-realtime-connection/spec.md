## ADDED Requirements

### Requirement: Each participant receives conversation events on their own queue

After a message is stored, the system MUST publish a conversation event to the user destination `/user/queue/conversation-events` of both the conversation's client user and driver user, including the sender. The event MUST carry the `conversationToken` and the message with the same shape the REST message response uses. The event MUST be published only after the transaction that stored the message commits. The STOMP session MUST be identified by the `uid` claim of the handshake JWT, so the event reaches every session opened with a token of that user.

#### Scenario: The other party receives the event

- **WHEN** the driver is subscribed to `/user/queue/conversation-events` and the client sends a message to their conversation
- **THEN** the driver receives an event with that conversation's token and the message

#### Scenario: The sender's other sessions receive the event

- **WHEN** the client has a session subscribed to `/user/queue/conversation-events` and sends a message through REST
- **THEN** that session receives the event of the message it sent

#### Scenario: One subscription covers every conversation

- **WHEN** a driver with conversations from two clients is subscribed once to `/user/queue/conversation-events` and both clients send a message
- **THEN** the driver receives both events, each with its own conversation token

#### Scenario: An outsider receives nothing

- **WHEN** an authenticated user who is not a party of a conversation is subscribed to `/user/queue/conversation-events` and a message is sent to that conversation
- **THEN** that user receives no event

#### Scenario: Nothing is published when storing fails

- **WHEN** sending a message fails validation or authorization
- **THEN** no conversation event is published

### Requirement: The legacy conversation topic keeps working during the transition

While app builds that subscribe to `/topic/conversations/{token}` are supported, the system MUST keep publishing each stored message to that topic, with the shape it has today, and MUST keep accepting the subscription only for parties of the conversation. Any subscription destination other than `/user/queue/conversation-events` and an authorized `/topic/conversations/{token}` MUST be rejected, and `SEND` frames MUST be rejected.

#### Scenario: A legacy subscriber still receives the message

- **WHEN** a party is subscribed to `/topic/conversations/{token}` and the other party sends a message
- **THEN** the subscriber receives the message on that topic

#### Scenario: Another destination is rejected

- **WHEN** an authenticated user subscribes to `/topic/conversations/{token}` of a conversation they are not part of, or to any other destination
- **THEN** the subscription is rejected with an ERROR frame

#### Scenario: Sending over the socket is rejected

- **WHEN** a client sends a `SEND` frame
- **THEN** the frame is rejected and nothing is published

### Requirement: The connection exchanges heartbeats

The STOMP broker MUST negotiate heartbeats of 10 seconds in both directions with clients that request them. A connection that stops sending heartbeats MUST be closed by the server.

#### Scenario: The server negotiates heartbeats

- **WHEN** a client connects asking for 10-second heartbeats in both directions
- **THEN** the CONNECTED frame carries `heart-beat:10000,10000`

#### Scenario: A silent connection is closed

- **WHEN** a client stops sending heartbeats and any other frame
- **THEN** the server closes the session

### Requirement: The history can be synced after a known message

`GET /api/conversations/{token}/messages?after={messageToken}` MUST return only the messages of that conversation sent after the given message, ordered from oldest to newest, at most 100 per call, as a JSON array. Messages sent at the same instant MUST keep a stable order, so repeated calls neither skip nor repeat a message. The same party rule as the paginated history MUST apply. When `after` is not the token of a message of that conversation, the system MUST return HTTP 404 `conversation.message.not_found`. Without `after`, the endpoint MUST keep its paginated behavior.

#### Scenario: Only the missed messages are returned

- **WHEN** a conversation has messages m1 to m5 and a party calls the endpoint with `after` = m3
- **THEN** the response is `[m4, m5]`

#### Scenario: Nothing was missed

- **WHEN** a party calls the endpoint with `after` = the latest message
- **THEN** the response is an empty array

#### Scenario: The result is capped

- **WHEN** 150 messages were sent after the given message
- **THEN** the response holds the 100 oldest of them, oldest first
- **AND** calling again with `after` = the last returned message returns the remaining 50

#### Scenario: An unknown anchor is rejected

- **WHEN** a party calls the endpoint with `after` = a token that does not exist or belongs to another conversation
- **THEN** the system returns HTTP 404 `conversation.message.not_found`

#### Scenario: An outsider cannot sync

- **WHEN** a user who is not a party calls the endpoint with any `after`
- **THEN** the system returns HTTP 403
