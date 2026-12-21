## Purpose

Toda rota autenticada identifica o usuário da Vanep pelo claim `uid` do access token (o `users.token` imutável), nunca pelo `sub` (o e-mail usado no login), de modo que a rota continue atendendo a mesma pessoa após uma troca de e-mail e nunca atenda outra conta que tenha assumido o e-mail antigo.

## ADDED Requirements

### Requirement: Rotas resolvem o chamador pelo uid do token

Toda rota fora do servidor de autorização que precisa do usuário Vanep chamador DEVE resolvê-lo a partir do claim `uid` do access token (`SecurityHelper.requireCallerUid`) e buscar o usuário por `users.token` (`UserService.requireByToken` ou `requireByTokenAndType`). Nenhuma dessas rotas DEVE ler o `sub` (`jwt.getSubject()`) nem buscar o chamador por e-mail.

Isso cobre, no mínimo:

- `POST /api/driver-cnhs` e `GET /api/driver-cnhs` (`DriverCnhController`);
- `POST /api/vehicles` e `GET /api/vehicles` (`VehicleController`);
- as rotas do motorista em `AssistantController`: criar e cancelar convite, listar assistentes do motorista, pausar, retomar e revogar assistente;
- `POST /api/client-ratings` (`ClientRatingController`);
- `POST /api/driver-ratings` e o status de avaliação do motorista para o chamador (`DriverRatingController`);
- todas as rotas de dependente (`DependentController` e `DependentService`), incluindo a checagem de admin.

Um token sem `uid` DEVE ser rejeitado sem alterar estado: com HTTP 401 `auth.unauthenticated` quando o controller lê o chamador diretamente, ou com HTTP 403 quando uma checagem de dono em `@PreAuthorize` bloqueia o acesso antes de o controller executar (cancelar convite, pausar, retomar e revogar assistente). Um `uid` que não corresponda a nenhum usuário ativo DEVE responder HTTP 404 `user.account.not_found`, como a busca por e-mail fazia.

`SecurityHelper` NÃO DEVE oferecer método para ler o chamador a partir do `sub`.

#### Scenario: Motorista que trocou de e-mail continua criando van

- **DADO** um motorista cujo e-mail atual é `new@vanep.com`
- **QUANDO** ele chama `POST /api/vehicles` com um corpo válido e um token cujo `uid` é o seu `users.token` e cujo `sub` é `old@vanep.com`
- **ENTÃO** a resposta é HTTP 201 e a van pertence a esse motorista

#### Scenario: Motorista que trocou de e-mail continua listando CNHs, vans e assistentes

- **DADO** um motorista cujo token tem o seu `uid` e um `sub` diferente do seu e-mail atual
- **QUANDO** ele chama `GET /api/driver-cnhs`, `GET /api/vehicles` e a listagem de assistentes
- **ENTÃO** cada resposta é HTTP 200 com os registros desse motorista

#### Scenario: E-mail antigo passa a pertencer a outra conta

- **DADO** um motorista A com um token cujo `sub` é `old@vanep.com`, e um motorista B cujo e-mail atual é `old@vanep.com`
- **QUANDO** A chama `POST /api/vehicles` com esse token
- **ENTÃO** a van é criada para A, e as vans de B permanecem inalteradas

#### Scenario: Cliente que trocou de e-mail continua gerenciando dependentes e avaliações

- **DADO** um cliente cujo token tem o seu `uid` e um `sub` diferente do seu e-mail atual
- **QUANDO** ele lista, cria, atualiza, remove e restaura seus dependentes e avalia um motorista vinculado
- **ENTÃO** cada requisição tem sucesso sobre os registros desse cliente

#### Scenario: Motorista que trocou de e-mail continua avaliando cliente

- **DADO** um motorista cujo token tem o seu `uid` e um `sub` diferente do seu e-mail atual
- **QUANDO** ele chama `POST /api/client-ratings` para um cliente vinculado
- **ENTÃO** a resposta é HTTP 201 e o autor da avaliação é esse motorista

#### Scenario: Token sem uid é rejeitado nas rotas diretas

- **QUANDO** uma rota que lê o chamador diretamente é chamada com um token que tem `sub` mas não tem `uid`
- **ENTÃO** a resposta é HTTP 401 com `code = auth.unauthenticated` e nada muda

#### Scenario: Token sem uid é negado nas rotas de assistente com checagem de dono

- **QUANDO** cancelar convite, pausar, retomar ou revogar assistente é chamado com um token que tem `sub` e a permissão, mas não tem `uid`
- **ENTÃO** a resposta é HTTP 403 e nada muda

#### Scenario: uid de conta removida retorna 404

- **QUANDO** qualquer uma das rotas acima é chamada com um token cujo `uid` não corresponde a nenhum usuário ativo
- **ENTÃO** a resposta é HTTP 404 com `code = user.account.not_found` e nada muda
