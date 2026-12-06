## Context

Como está na `main` (`bc0240ca`, 06/12/2026):

- **Rotas de exclusão:**
  - `DELETE /api/drivers/{token}` (`delete_driver` ou dono): o `DriverService.delete` só chama `driverRepository.delete(...)`;
  - `DELETE /api/clients/{token}` (só `delete_client`; o dono **não** pode): `clients.delete(client)`;
  - `POST /api/drivers/{token}/restore` (`restore_driver`): restaura sem conferir conflito. Se a pessoa refez o perfil, o `driver_user_id_active_key` quebra;
  - o admin tem todas as permissões porque o `DataSeeder` lhe dá o `PermissionRegistry.all()`.
- **Moderação improvisada:** o `PATCH /api/clients/{token}` aceita `active` (e `rating`) do admin **e do próprio cliente** (`@sec.isClientOwner`). O `client.is_active` só aparece na resposta e não bloqueia nada. O `driver.active` é ligado na aprovação e nunca desligado. É ele que, junto da aprovação, tira o motorista da busca (`DriverRepository`, `isSearchableDriver`).
- **Assistente:** não tem `DELETE`. O motorista pausa, retoma e revoga (`/api/assistants/{token}/pause|resume|revoke`), e o assistente sai por `/me/revoke`. As três rotas do motorista exigem `hasAuthority(...) and @assistantSecurity.isDriverOfAssistant(...)`, então **o admin, mesmo com todas as permissões, não consegue chamá-las**.
- **Usuário:** um `users` tem um só perfil (`UserType`: `CLIENT`, `DRIVER`, `ASSISTANT`, `ADMIN`). Não existe exclusão de conta. Depois da "exclusão" do perfil, o usuário continua logando.
- **Sessões e tokens:** o access token é um JWT de 15 minutos (`vanep.oauth.access-token-ttl-minutes`). Os refresh tokens (90 dias) e as sessões ficam em `oauth2_authorization`, com índice em `principal_name`. Os tokens de push ficam em `device_token`.
- **Referências EAGER aos perfis com `@SoftDelete`:**
  - `ClientDriverModel` → `ClientModel` e `DriverModel`, `@ManyToOne(EAGER, optional = false)`;
  - `AssistantModel` → `DriverModel` (`EAGER`);
  - `ContractModel` → `ClientDriverModel`.

  Com um perfil soft-deleted, o Hibernate filtra a linha alvo e a leitura do vínculo ou do contrato provavelmente quebra. É o risco 1 da task, e o PR 1 o confirma com teste.
- **Arquivos:** os `MediaSlot` com dado pessoal são `DRIVER_PHOTO`, `CLIENT_PHOTO`, `ASSISTANT_PHOTO`, `VEHICLE_PHOTO_*`, `DRIVER_CNH_FILE`, `DRIVER_DOCUMENT_FILE`, `VEHICLE_DOCUMENT_FILE` e `CONTRACT_PDF`. O `MediaDiscardedEvent` já apaga o objeto do storage depois do commit (`MediaStorageCleanupService`).
- **Jobs:**
  - o único agendado de negócio é o `ExpirySweepService` (`@Scheduled`, `Clock`, lote), **sem lock** entre instâncias;
  - a fila (`job`, `JobWorker`) já reivindica jobs com segurança em várias instâncias, com retry, `failed_jobs` e replay.
- **Erros:** a `ApiProblemException` dá o `code` estável (VAN-89), e `.withProperty("blockers", ...)` já é usado na aprovação do motorista.
- **Retenção:** não existe política nem anonimização. A `service-request-proposal` deixou pendente anonimizar as negociações que não viraram contrato.
- **Flyway:** a `main` está em `V89`, e a pilha da VAN-32 usa `V90` (`contract_document_signature`) e `V91` (`widen_notification_type`).

## Goals / Non-Goals

**Goals:**

- Separar moderação (suspensão), encerramento pelo titular e eliminação (job), cada um com o mecanismo certo.
- Um estado da conta no usuário, conferido em toda requisição, que nenhuma feature precise reimplementar.
- O encerramento recusado com obrigação em aberto, encerrando na hora o que é efêmero e deixando o resto para depois do prazo de arrependimento.
- Anonimizar sem quebrar contratos, viagens, avaliações e conversas, e apagar os arquivos de fato.
- Um catálogo de retenção que o build obriga a manter: nenhum modelo novo nasce sem categoria.
- Lock distribuído nos jobs agendados.

**Non-Goals:**

- Rescisão de contrato (VAN-36), bloqueio automático por documento vencido (VAN-14), telas do admin (VAN-27) e do mobile.
- Exportação dos dados do titular (portabilidade, art. 18, V): task própria, se pedida.
- Retenção dos logs de aplicação (infraestrutura, VAN-85).
- Revisão jurídica: os prazos são provisórios (R1) e o job nasce desligado.

## Decisions

### D1 — O estado é do usuário, não do perfil

`users.account_status` (`ACTIVE`, `SUSPENDED`, `CLOSING`, `CLOSED`), `not null default 'ACTIVE'`. Como um usuário tem um só perfil, suspender ou encerrar "o motorista" é suspender ou encerrar a pessoa. Isso resolve de uma vez o "usuário segue logando" da task.

O estado guardado é uma desnormalização: a verdade da suspensão está em `user_suspension` e a do encerramento em `account_closure`. As duas mudam o estado na mesma transação. O estado anterior ao encerramento fica em `account_closure.previous_status`, para o cancelamento voltar a `SUSPENDED` quando for o caso.

**Alternativa descartada:** um estado em cada perfil (`driver.active`, `client.is_active`). Duplica a regra em três modelos, não cobre o assistente, e o `driver.active` já tem outro sentido (ligado na aprovação).

### D2 — O estado é conferido em toda requisição, com cache

Um filtro depois da autenticação (`AccountStatusFilter`, em `br.com.vanep.account.security`) lê o estado do chamador em `/api/**`:

- `SUSPENDED`: deixa passar `GET`, `HEAD` e `OPTIONS`, as rotas `/api/user/me/closure/**` e `DELETE /api/devices/**`. O resto recebe 403 `account.suspended`;
- `CLOSING`: deixa passar só `GET /api/user/me`, `/api/user/me/closure/**` e `DELETE /api/devices/**`. O resto recebe 403 `account.closure_pending`;
- `CLOSED`: 401 `auth.unauthenticated`.

A resposta sai pelo `ApiProblemResponseWriter`, no mesmo formato dos outros erros de filtro.

O `AccountStatusService` lê o estado pelo token do usuário num cache Redis (`FailSafeCache`, VAN-120), apagado na mesma transação que muda o estado (`@TransactionalEventListener(AFTER_COMMIT)` + apagar antes de responder). Se o Redis cair, lê do banco: uma consulta por chave indexada (`users_token_active_key`).

O login também confere: o `VanepUserDetailsService`, o grant mobile, o grant Google e o refresh recusam `CLOSED`. `CLOSING` loga, para poder cancelar.

**Alternativas descartadas:**

- **Claim no JWT:** a suspensão só valeria quando o access token expirasse (até 15 min). Um cliente que acabou de pedir o encerramento ainda abriria solicitação nesse intervalo.
- **Revogar os tokens na suspensão:** o suspenso precisa entrar para ver o motivo e para pedir o encerramento.

### D3 — Suspensão em tabela própria, com histórico

`user_suspension`:

- `id`, `token`, `user_id`;
- `reason_code` (`FRAUD`, `DOCUMENT_EXPIRED`, `COMPLAINT`, `POLICY_VIOLATION`, `OTHER`, `LEGACY_DELETE`) e `reason` (texto, até 1000);
- `suspended_by` (nulo só no `LEGACY_DELETE`) e `suspended_at`;
- `lifted_by`, `lifted_at` e `lift_reason`;
- `created_at` e `updated_at`.

Índice único parcial `(user_id) where lifted_at is null`: uma suspensão aberta por usuário. O registro não tem `deleted_at`, porque não é removível: é a trilha da moderação (regra 19 vale para modelos removíveis). O `LEGACY_DELETE` só é escrito pela migration (D9), e a rota o recusa com 400.

O `DOCUMENT_EXPIRED` já existe para a VAN-14 chamar o mesmo `AccountSuspensionService.suspend`, com um autor de sistema.

### D4 — A suspensão bloqueia o mercado, não o contrato

O filtro (D2) bloqueia as escritas do suspenso. As conferências que olham **o outro lado** são pontuais:

- as consultas de busca e recomendação do `DriverRepository` e o `existsSearchableByToken` ganham `user.accountStatus = ACTIVE`. Isso vale também para o `existsOfSearchableDriverByToken` da van;
- o aceite da proposta confere o estado do motorista: 409 `proposal.accept.driver_suspended`;
- o envio da proposta confere o estado do cliente: 409 `service_request.client_suspended`;
- abrir solicitação para um motorista suspenso responde 404, como para um motorista fora da busca.

Os contratos não mudam de estado. Tirar o motorista de um contrato `ACTIVE` é rescisão, e a rescisão com justa causa é da VAN-36. Aqui ficam só o aviso às famílias (D14) e o motivo registrado, que a VAN-36 vai consultar. O impacto (`GET .../suspension/impact`) existe para o admin decidir sabendo quem será afetado.

**Por que não usar o `driver.active`:** desligá-lo na suspensão perderia o valor anterior na reativação e misturaria a aprovação com a moderação.

### D5 — Pacote e rotas

Pacote novo `br.com.vanep.account`:

- `model`: `UserSuspensionModel`, `AccountClosureModel`;
- `enums`: `AccountStatus`, `SuspensionReasonCode`, `AccountClosureStatus`;
- `repository`, `service`: `AccountStatusService`, `AccountSuspensionService`, `AccountClosureService`, `AccountClosureEffectsService`, `AccountSuspensionImpactService`;
- `controller`: `UserSuspensionController`, `AccountClosureController`;
- `dto`, `mapper`;
- `security`: `AccountStatusFilter`.

O repositório não tem prefixo `/api/admin`: as rotas são recursos protegidos por permissão. A suspensão fica em `/api/users/{token}/suspension...` (o token é o do usuário), e o encerramento em `/api/user/me/closure...`, junto do `GET /api/user/me` que já existe. As permissões novas são `suspend_user`, `lift_user_suspension` e `show_user_suspension`, no `PermissionEnum`, e o `DataSeeder` as dá ao admin pelo `PermissionRegistry.all()`.

### D6 — Encerramento: prévia, código e pedido

São três passos para o app conduzir sem surpresa:

1. a prévia mostra os bloqueios e os efeitos;
2. o código vai por e-mail;
3. o pedido com o código.

O código reaproveita a infraestrutura dos códigos de e-mail (`AuthCodeIssuePolicy`, `SecureCodes`, rate limit): basta um `AuthCodePurpose.ACCOUNT_CLOSURE` novo. É código, e não senha, porque contas só-Google não têm senha. Um caminho só serve todo mundo.

O código só é consumido quando o pedido passa. Assim, uma recusa por bloqueio não obriga a pedir outro código depois de resolver o bloqueio, enquanto ele valer.

`account_closure`:

- `id`, `token`, `user_id`, `user_type`;
- `status` (`PENDING`, `CANCELLED`, `ANONYMIZED`) e `previous_status`;
- `requested_at` e `effective_at`;
- `cancelled_at`, `anonymized_at`, `files_purged_at` e `anonymization_enqueued_at`;
- `created_at` e `updated_at`.

Índice único parcial `(user_id) where status = 'PENDING'`. Sem nenhum outro dado pessoal: é o registro para a ANPD (D11).

### D7 — Contrato em andamento bloqueia, inclusive o não assinado

Os bloqueios são os contratos em `ContractStatus.IN_PROGRESS` (`AWAITING_SIGNATURES`, `SIGNED`, `ACTIVE`, `SUSPENDED`) em que o usuário é parte, pelo vínculo. O assistente não tem bloqueio.

**Alternativa descartada:** cancelar sozinho o `AWAITING_SIGNATURES`. Com a VAN-32, a assinatura pode estar em andamento na Autentique, e cancelar exige o fluxo de recusa dela. O contrato não assinado já tem caminho próprio, e o bloqueio só manda o titular para lá (Q2).

### D8 — O que encerra no pedido e o que espera o prazo

**No pedido**, encerra o que afeta outras pessoas ou o acesso:

- o mercado: a busca, as solicitações, as propostas e os vínculos sem contrato;
- os assistentes;
- as sessões e os tokens de push.

O mercado não pode ver alguém que está saindo, e a família não pode esperar resposta de quem saiu.

**Depois do prazo**, vai o dado pessoal guardado (cadastro, arquivos, endereços, dependentes), para que o cancelamento seja possível de verdade.

O `AccountClosureEffectsService` chama os serviços que já fazem cada coisa (a retirada da solicitação, a retirada da proposta, a recusa da solicitação, a revogação do assistente, o cancelamento do convite e a inativação do vínculo) por métodos em lote novos nesses serviços. Não usa `UPDATE` direto, para que propostas, eventos e avisos sigam as regras que já existem. Os métodos em lote precisam provar que não fazem N+1 (regra 17).

O cancelamento não desfaz nada disso (spec `account-closure`). O motorista religa a disponibilidade e as vans, e as negociações recomeçam do zero.

### D9 — Os perfis do `DELETE` antigo viram suspensão, não encerramento

O `DELETE` do cliente sempre foi só do admin, ou seja, moderação, não pedido do titular. O do motorista podia ser dos dois. Anonimizar essas contas seria apagar sem pedido e sem volta.

A `V93`:

1. para cada `driver` e `client` com `deleted_at`, se o usuário não tem outro perfil vivo do mesmo tipo, zera o `deleted_at`, abre uma `user_suspension` `LEGACY_DELETE` (sem autor, `suspended_at` = antigo `deleted_at`, `reason` padrão) e põe o usuário em `SUSPENDED`;
2. se houver colisão, deixa o perfil antigo como está e registra o token em `raise notice`. A colisão aparece no log da migration e no QA.

Isso também elimina, para os dados que já existem, o risco das associações EAGER (Context). O admin decide caso a caso: reativa, ou orienta o titular a pedir o encerramento.

### D10 — Anonimizar no lugar, sem soft delete das linhas com histórico

Soft-deletar `users`, `client`, `driver` ou `assistant` quebraria a leitura de vínculos, contratos e assistentes (Context). Por isso a anonimização sobrescreve e mantém a linha viva.

| Coluna | Valor neutro |
|---|---|
| `users.name` | `removed` |
| `users.email` | `removed+<token>@removed.invalid` (TLD reservado, RFC 2606) |
| `users.username` | `removed-<token>` |
| `users.document` | `removed-<token>` (cabe no `varchar(64)` e não passa no `CpfValidator`) |
| `users.phone`, `birth_date`, `gender`, `password`, `pending_email` | `null` |
| `driver.bio`, `driver.cnpj`, `photo_id` de cada perfil | `null` |

O `users.account_status` vai a `CLOSED`.

Onde a API mostra o nome de alguém (mappers de vínculo, contrato, avaliação, conversa, assistente, listagens), um `UserDisplayNameMapper` em `user.mapper` troca o nome do `CLOSED` pela mensagem `account.closed.display_name` ("Usuário removido", regra 46). O valor guardado fica em inglês e nunca é mostrado.

Endereços pessoais e dependentes sem contrato são anonimizados e soft-deletados, porque nada EAGER aponta para eles. As áreas de atendimento são soft-deletadas.

### D11 — Tabela de retenção (provisória, R1)

| Categoria (`RetentionCategory`) | Dados | Base legal | Prazo | Destino |
|---|---|---|---|---|
| `ACCOUNT_IDENTITY` | `users`, perfis (nome, e-mail, CPF, telefone, nascimento, gênero, bio, CNPJ) | Execução de contrato (art. 7º, V) enquanto a conta existe | Fim do prazo de arrependimento | Anonimizar no lugar (D10) |
| `PROFILE_MEDIA` | Fotos de perfil, do assistente e da van | Consentimento e execução (art. 7º, I e V) | Fim do prazo | Apagar o arquivo; linha de mídia sem chave |
| `IDENTITY_DOCUMENTS` | CNH, documentos do motorista e da van (arquivos e números) | Obrigação legal e regulatória do transporte escolar (art. 7º, II), enquanto presta serviço | Fim do prazo; o número e a validade copiados para um contrato seguem o contrato | Apagar arquivo e números |
| `ADDRESS` | Endereço pessoal, área de atendimento (e coordenadas da VAN-96) | Execução de contrato | Fim do prazo | Anonimizar e soft-deletar |
| `CHILD_DATA` | Dependentes | Consentimento parental (art. 14) | Fim do prazo (sem contrato); com contrato, segue a foto do contrato | Apagar (sem contrato) |
| `CONTRACT_RECORD` | Contrato, itens, foto dos termos, PDF | Exercício regular de direitos (art. 7º, VI; art. 16, I); CDC art. 27 e CC art. 206 §5º, I (5 anos) | 5 anos depois do fim; 180 dias se cancelado sem assinar | Anonimizar fotos e apagar o PDF; manter estado, datas e valores |
| `TRIP_RECORD` | Viagens (e autoria do checklist, VAN-9) | Exercício regular de direitos; responsabilidade no transporte | 5 anos depois da viagem | Manter; autor anonimizado com a conta |
| `NEGOTIATION` | Solicitações e propostas que não viraram contrato (dados de criança copiados) | Procedimentos preliminares (art. 7º, V) | 180 dias depois de fechada | Anonimizar os dados da criança |
| `CONVERSATION` | Conversas e mensagens | Execução de contrato | Com contrato que chegou a `ACTIVE`: o prazo do contrato. Sem: fim do prazo | Apagar |
| `RATING` | Avaliações | Legítimo interesse (art. 7º, IX): reputação | Enquanto o avaliado existir | Manter; autor anonimizado |
| `NOTIFICATION` | Notificações | Execução | Fim do prazo | Apagar |
| `SESSION` | `oauth2_authorization`, `device_token`, códigos de e-mail | Execução | No pedido de encerramento | Apagar |
| `MODERATION_RECORD` | `user_suspension` | Exercício regular de direitos | 5 anos depois de levantada ou da anonimização | Apagar |
| `DSR_RECORD` | `account_closure` | Prestação de contas (art. 6º, X; art. 37) | 5 anos depois da anonimização ou do cancelamento | Apagar |
| `GEOCODING_LOG` | Log do Geocoding (VAN-96) | Legítimo interesse (custo) | 90 dias | Apagar (entra com a VAN-96) |

O enum guarda o prazo como `Duration` e a base legal como texto curto em inglês. O `design.md` é a referência legível. Os prazos que dependem de configuração (prazo de arrependimento, 180 dias, 5 anos) vêm de `application.properties` com padrão (regra 3).

`@PersonalData(RetentionCategory)` e `@NoPersonalData` ficam em `br.com.vanep.retention`. Um teste de arquitetura varre as `@Entity` do pacote `br.com.vanep` e falha se faltar uma das duas.

### D12 — Varredura com ShedLock, trabalho pela fila

A `RetentionSweepService` (`@Scheduled(cron = "${vanep.retention.cron}")`, `@SchedulerLock`, `Clock`, lote) só acha o que venceu e enfileira:

- closures `PENDING` com `effective_at <= now` e `anonymization_enqueued_at is null`: enfileira `ANONYMIZE_ACCOUNT` e grava `anonymization_enqueued_at` na mesma transação;
- contratos com `closed_at` vencido e `records_purged_at is null`: `PURGE_CONTRACT_RECORDS`;
- solicitações fechadas sem conversão com `closed_at` vencido e `personal_data_purged_at is null`: `PURGE_NEGOTIATION_RECORDS`;
- registros de `user_suspension` e `account_closure` vencidos (D11): apagados direto na varredura, que é o único trabalho dela sem job.

O trabalho pesado vai para a fila que já existe, que já resolve várias instâncias, retry, `failed_jobs` e replay. Cada handler confere o estado antes de agir, e por isso é idempotente.

**Lock:** ShedLock (`shedlock-spring`, `shedlock-provider-jdbc-template`, tabela `shedlock` na `V94`). Funciona em PostgreSQL e no H2 dos testes. O `ExpirySweepService` ganha o mesmo `@SchedulerLock`.

**Alternativa descartada:** advisory lock do PostgreSQL, que não existe no H2 (regra 25).

`contract.closed_at` e `service_request.closed_at` são gravados na transição para um estado final. A migration preenche os que já existem com `updated_at`.

**Segurança da operação:**

- `vanep.retention.enabled=false` por padrão;
- `vanep.retention.dry-run=true` loga o que faria sem mudar nada.

O job só liga em produção depois da revisão jurídica (R1, R2).

### D13 — Constitution

- **Regra 19, exceção nova:** "Exception — the retention job (`br.com.vanep.retention`) physically deletes rows of the categories whose fate is *delete* once their retention period ends (see `account-closure-and-retention`). No other application code may."
- **Regra nova 57:** "Every JPA entity declares its retention category with `@PersonalData(RetentionCategory.X)`, or `@NoPersonalData`; a model with personal data enters the retention job of its category. An architecture test enforces it." Numerada 57 pelo mesmo motivo da 50.

### D14 — Avisos

Push novos (`NotificationType`):

- `ACCOUNT_SUSPENDED` e `ACCOUNT_REACTIVATED`, ao titular;
- `DRIVER_SUSPENDED` e `DRIVER_REACTIVATED`, às famílias com contrato em andamento, sem o motivo;
- `ASSISTANT_LINK_ENDED`, ao assistente quando o motorista encerra e ao motorista quando o assistente encerra.

Os textos ficam nas mensagens (`notification.<type>.title|body`).

E-mails pelo `MailService` e pelo job `SEND_EMAIL`:

- suspensão (com o motivo) e reativação;
- código do encerramento, pedido (com a data efetiva e como cancelar) e cancelamento.

Tudo depois do commit, como o `NotificationEventListener` já faz. Se a coluna `notification.type` não comportar os tipos novos depois da `V91` da VAN-32, entra uma migration própria (R6).

### D15 — Assistente: o admin modera pela suspensão

A decisão pedida pela task é que o admin suspende o assistente pela mesma suspensão do usuário, com motivo, e não pelas rotas de pausa e revogação. Essas rotas continuam do motorista: já exigem `isDriverOfAssistant`, então o admin não as alcança mesmo tendo as permissões. O bundle do admin não muda (continua `PermissionRegistry.all()`, como o seeder define).

O assistente suspenso fica com o estado `SUSPENDED` e só lê. O vínculo com o motorista não muda, e o motorista o vê na lista com `accountStatus`.

## Desvios do texto da task

- **`DELETE` do cliente:** a task diz "`delete_client` ou dono". Na `main`, é só `delete_client`. As duas rotas saem do mesmo jeito.
- **Admin e assistente:** a task supõe que o admin pausa e revoga por ter as permissões. Na prática, o `and isDriverOfAssistant` o impede. Nada muda no bundle (D15).
- **"O `restore` responde 409 se a pessoa refez o cadastro":** o `restore` do admin sai. No lugar, o titular cancela dentro do prazo. O conflito deixa de ser possível porque, durante o prazo, o cadastro novo com o mesmo CPF ou e-mail é recusado, e, depois do prazo, não há o que restaurar.
- **Rota do titular:** `/api/user/me/closure`, junto do prefixo `/api/user` que já existe, e não `/api/me`.
- **Confirmação forte:** só por código de e-mail, e não "senha ou código" (D6).
- **Contrato `AWAITING_SIGNATURES`:** bloqueia em vez de ser cancelado sozinho (D7, Q2).
- **Front e mobile:** são changes nos repositórios deles. Aqui fica o que cada app precisa (Apps).

## Apps

**Admin (`vanep-frontend`, VAN-27):**

- Tirar o excluir de motorista e cliente, e o `active` do formulário de cliente.
- Suspender com um modal de `reasonCode` e motivo, mostrando antes o impacto. Reativar com motivo.
- `accountStatus` nas listagens e no detalhe, com filtro, histórico das suspensões e as datas do encerramento.
- O nome anonimizado aparece como veio da API.
- Tratar os códigos novos pelo `code`.

**Mobile (`vanep-mobile`):**

- Tela de encerrar conta (prévia com bloqueios e efeitos → código → confirmação → aviso do prazo).
- Com a conta `CLOSING`, depois do login, só a tela de cancelar o encerramento.
- Banner de conta suspensa, só leitura, tratando o 403 `account.suspended`.
- Os push novos.
- O erro `signup.account_closure_pending` no cadastro.

## Risks / Trade-offs

- **R1 — Prazos e bases legais sem revisão jurídica** → a tabela D11 é provisória. O job nasce desligado (`vanep.retention.enabled=false`) e só liga em produção depois da revisão. As rotas e a suspensão não dependem disso.
- **R2 — Anonimização é irreversível** → há o `dry-run`. O job é idempotente e confere o estado antes de agir. O QA (regra 55) roda com o relógio adiantado contra um PostgreSQL descartável.
- **R3 — Quantos perfis soft-deletados existem em produção, e com colisão** → contar antes do merge do PR 4 (`select count(*) ... where deleted_at is not null`, por tipo, e as colisões). As colisões ficam no log da `V93`.
- **R4 — BREAKING** (saem os `DELETE`, o `restore` e o `active` do `PATCH`) → o PR 4 entra na `main` junto com a versão do admin sem o excluir. O mobile não usa essas rotas (conferir no PR).
- **R5 — Uma leitura de estado por requisição** → cache Redis com fallback ao banco por chave indexada. O PR 2 mede com `SqlStatementCounter` que o fallback é uma consulta.
- **R6 — Números do Flyway e coluna de notificação** → a pilha da VAN-32 usa `V90` e `V91`. Reconfirmar com `make check-migrations` e `git ls-tree` nas branches remotas antes de cada merge, e conferir a largura de `notification.type` depois da `V91`.
- **R7 — Arquivo apagado depois do commit pode falhar** → o descarte de mídia já tenta de novo. O handler do job confere se o objeto ainda existe e grava `files_purged_at` só quando todos saíram.
- **R8 — Busca e listagens espalhadas** → toda consulta que lista motoristas para outros usuários precisa do filtro de estado. O PR 3 lista e testa cada uma, e passa no `make audit-n-plus-one`.
- **R9 — Suspender motorista com contrato `ACTIVE` para o serviço da família** → o motorista não inicia viagem enquanto estiver suspenso. O impacto mostra as famílias antes da confirmação, e elas são avisadas (Q5).

## Migration Plan

1. `V92`: `users.account_status`, `user_suspension`, `account_closure` (PR 1).
2. `V93`: perfis do `DELETE` antigo viram suspensão `LEGACY_DELETE` (PR 4). Para reverter, as suspensões `LEGACY_DELETE` dizem quais perfis voltar a soft-deletar.
3. `V94`: `shedlock` (PR 7).
4. `V95`: `contract.closed_at`, `contract.records_purged_at`, `service_request.closed_at` e `service_request.personal_data_purged_at`, preenchidos com `updated_at` nos estados finais (PR 9).
5. Migration de `notification.type`, se necessária (PR 3, R6).

Todas são aditivas, exceto a `V93`, que zera `deleted_at`. O job fica desligado até a revisão jurídica. Ligá-lo é configuração (`VANEP_RETENTION_ENABLED`), primeiro com `dry-run`.

## Open Questions

- **Q1 — Revisão jurídica da tabela D11** e do texto dos e-mails. Bloqueia ligar o job em produção, não o merge.
- **Q2 — `AWAITING_SIGNATURES`:** bloquear (decisão atual) ou cancelar sozinho no encerramento?
- **Q3 — Prazo de arrependimento:** 30 dias (decisão atual)?
- **Q4 — Fraude e recadastro:** guardar um hash com pepper do CPF de quem foi suspenso por `FRAUD`, para recusar um cadastro novo depois da anonimização? Hoje não. Precisa de base legal (legítimo interesse, art. 7º, IX).
- **Q5 — Motorista suspenso com contrato `ACTIVE`:** bloquear todas as escritas, inclusive iniciar viagem (decisão atual), ou deixar a operação da viagem até a VAN-36?

## Rollout — grafo de dependência e plano de PRs

```
main ─ spec ─ PR 1 ─ PR 2 ─ PR 3 ─ PR 4 ─ PR 5 ─ PR 6 ─ PR 7 ─ PR 8 ─ PR 9
```

A pilha é linear, como nas changes anteriores: cada branch nasce da anterior e aponta a anterior como `--base`. A coluna "Parallel with" diz o que poderia ser revisado ao mesmo tempo, se a pilha for quebrada.

| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| spec | Esta change do openspec | — | — |
| PR 1 | Testes que confirmam os riscos das associações EAGER com perfil soft-deletado; `V92`; enums, modelos e repositórios de estado, suspensão e encerramento | spec | — |
| PR 2 | `AccountStatusService` com cache, `AccountStatusFilter`, login recusando `CLOSED`, estado no `GET /api/user/me` | PR 1 | PR 7 |
| PR 3 | Suspensão e reativação pelo admin: rotas, permissões, histórico, impacto, efeitos na busca, no aceite e no envio, avisos, filtro nas listagens | PR 2 | PR 5, PR 7 |
| PR 4 | **BREAKING:** saem os `DELETE`, o `restore` e o `active` do `PATCH`; `V93` (perfis antigos → `LEGACY_DELETE`); seeder | PR 3 | PR 5, PR 7 |
| PR 5 | Efeitos do encerramento em lote por perfil (sem rota): solicitações, propostas, vínculos, vans, convites, assistentes, sessões e tokens de push, avisos | PR 2 | PR 3, PR 4, PR 7 |
| PR 6 | Rotas do encerramento: prévia, código (`ACCOUNT_CLOSURE`), pedido com `blockers`, consulta, cancelamento, e-mails, cadastro recusado no prazo | PR 5 | PR 7 |
| PR 7 | Catálogo: `RetentionCategory`, `@PersonalData` e `@NoPersonalData` em todas as entidades, teste de arquitetura; ShedLock (`V94`) também no `ExpirySweepService`; constitution (regra 19 e regra 57) | PR 1 | PR 2 a PR 6 |
| PR 8 | Varredura e `ANONYMIZE_ACCOUNT`: anonimização no lugar, nome mostrado, purga dos arquivos, apagamento do que não fica, registros vencidos | PR 6, PR 7 | — |
| PR 9 | `V95`, `closed_at` nas transições, `PURGE_CONTRACT_RECORDS` e `PURGE_NEGOTIATION_RECORDS` | PR 8 | — |
