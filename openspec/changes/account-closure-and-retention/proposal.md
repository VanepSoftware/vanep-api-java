## Why

Hoje "excluir" motorista ou cliente é um `DELETE` de CRUD que preenche `deleted_at` no perfil e mais nada. Ele mistura três necessidades e não atende nenhuma delas:

| Necessidade | Quem | Natureza | Mecanismo certo |
|---|---|---|---|
| **Moderação** (fraude, documento vencido, denúncia) | Admin | Operacional, reversível | **Suspensão** com motivo, autor e data |
| **Encerramento de conta** (LGPD art. 18, VI) | O próprio titular | Pedido formal, com consequências | Processo no nível do **usuário**, não do perfil |
| **Eliminação ou anonimização** | Sistema | Irreversível | **Job de retenção**, depois do prazo |

Hoje nada é verificado (contratos abertos, vínculos, assistentes), nada é encerrado (solicitações, propostas, sessões, arquivos) e o dado pessoal fica para sempre. Além disso, o `users` segue ativo e continua logando depois da "exclusão". Soft delete não é eliminação: guardar o dado completo sem prazo fere os arts. 6º, III, 15 e 16 da LGPD.

Esta change é a VAN-90 no Genwork. Ela troca o `DELETE` de perfil por três mecanismos separados, para motorista, cliente e assistente.

## What Changes

- **Estado da conta no usuário (`users.account_status`):** `ACTIVE`, `SUSPENDED`, `CLOSING` (prazo de arrependimento) ou `CLOSED` (anonimizada). Toda requisição em `/api/**` passa por esse estado:
  - a conta suspensa só lê, e toda escrita responde 403 `account.suspended`;
  - a conta em encerramento só acessa o próprio perfil e as rotas de encerramento (403 `account.closure_pending`);
  - a conta encerrada não loga.

  O `GET /api/user/me` passa a trazer o `accountStatus`, a suspensão aberta (motivo e data) e o encerramento pendente (data do pedido e prazo).
- **Moderação: suspender em vez de excluir:**
  - novas rotas do admin: `POST /api/users/{token}/suspension`, com `reasonCode` e `reason` obrigatórios, `POST /api/users/{token}/suspension/lift`, `GET /api/users/{token}/suspensions` (histórico) e `GET /api/users/{token}/suspension/impact` (contratos e clientes afetados, para mostrar antes de confirmar);
  - vale para motorista, cliente e assistente, nunca para admin;
  - quem suspendeu, quando e por quê ficam registrados em `user_suspension`, e a reativação também;
  - **motorista suspenso:** sai da busca e do perfil público. Não recebe solicitação. As propostas `SENT` dele não podem ser aceitas (409 `proposal.accept.driver_suspended`). Os contratos em andamento **não mudam de estado**: a rescisão sem multa por justa causa é da VAN-36;
  - **cliente suspenso:** não abre solicitação nem aceita proposta, e o motorista não responde solicitação dele (409 `service_request.client_suspended`);
  - **avisos:** o titular recebe push e e-mail da suspensão e da reativação. Os clientes com contrato em andamento com o motorista suspenso recebem push, e outro quando ele volta;
  - as listagens do admin (`GET /api/drivers`, `GET /api/clients`) ganham `accountStatus` e o filtro `accountStatus`.
- **BREAKING: o `DELETE` de perfil deixa de existir:**
  - saem `DELETE /api/drivers/{token}`, `DELETE /api/clients/{token}` e `POST /api/drivers/{token}/restore`, junto com as permissões `delete_driver`, `restore_driver` e `delete_client`;
  - o `PATCH /api/clients/{token}` deixa de aceitar `active`: suspender passa a ser só pela rota de suspensão, com motivo.
- **Perfis excluídos pelo `DELETE` antigo:** a migration troca o soft delete de cada um por uma suspensão com o motivo `LEGACY_DELETE`, de autoria do sistema. Nada é anonimizado sem pedido do titular, e o admin decide caso a caso (D9).
- **Encerramento de conta pelo titular**, com rotas em `/api/user/me/closure` para cliente, motorista e assistente:
  - `GET .../preview`: o que bloqueia e o que vai acontecer;
  - `POST .../code`: manda um código de 6 dígitos por e-mail;
  - `POST /api/user/me/closure` com o código: abre o encerramento e responde 202 com a data do pedido e o fim do prazo;
  - `GET /api/user/me/closure`: mostra o encerramento pendente;
  - `DELETE /api/user/me/closure`: cancela dentro do prazo.
- **O encerramento é recusado com contrato em andamento** (`AWAITING_SIGNATURES`, `SIGNED`, `ACTIVE`, `SUSPENDED`): 409 `account.closure.blocked`, com a lista em `blockers` (VAN-89). Nada muda.
- **No pedido, na mesma transação, o encerramento encerra o que é efêmero:**
  - cancela as solicitações e propostas abertas;
  - inativa os vínculos sem contrato;
  - tira o motorista da busca e desativa as vans dele;
  - revoga os convites e **os assistentes vinculados do motorista**, avisando cada um;
  - revoga o vínculo do **próprio assistente** com o motorista, avisando o motorista;
  - apaga as sessões e os refresh tokens (`oauth2_authorization`), os tokens de push e os códigos de e-mail pendentes.

  Um e-mail confirma o pedido e diz o fim do prazo de arrependimento.
- **Prazo de arrependimento** de 30 dias (configurável):
  - dentro dele, o titular entra de novo e cancela o encerramento;
  - o que já foi encerrado continua encerrado: a solicitação retirada não volta, e a van e a disponibilidade são religadas pelo motorista;
  - durante o prazo, um cadastro novo com o mesmo CPF ou e-mail é recusado (409 `signup.account_closure_pending`);
  - depois do prazo não há restauração: o dado já foi anonimizado. Por isso o conflito do `restore` com um cadastro refeito deixa de ser possível.
- **Política de retenção por categoria de dado:** a tabela do `design.md` (D11) diz, para cada categoria, a base legal, o prazo e o destino (anonimizar ou apagar). Os valores são provisórios até a revisão jurídica (R1). Todo modelo JPA declara a categoria dele (`@PersonalData`), ou que não tem dado pessoal, e um teste de arquitetura falha se faltar.
- **Job de retenção:** uma varredura diária (`@Scheduled`, `Clock`, em lote, com lock distribuído do ShedLock) acha o que venceu e enfileira um job por conta no worker que já existe. Os jobs são `ANONYMIZE_ACCOUNT`, `PURGE_CONTRACT_RECORDS` e `PURGE_NEGOTIATION_RECORDS`, todos idempotentes e com retry e replay da fila. Ele:
  - **anonimiza no lugar** a conta encerrada: nome, e-mail, CPF, telefone, nascimento, foto e endereço viram valores neutros, e a linha fica, para contratos, viagens e avaliações continuarem consistentes;
  - **apaga do storage** os arquivos: foto, CNH, documentos do motorista e da van, e fotos da van;
  - **apaga de fato** o que não tem base para ficar: notificações, dependentes sem contrato e conversas sem contrato;
  - no fim do prazo legal do contrato (5 anos depois do fim), anonimiza a foto dos termos e o item, e apaga o PDF;
  - anonimiza os dados de criança das negociações que não viraram contrato 180 dias depois de fechadas, o que fecha a pendência da `service-request-proposal`;
  - guarda o registro do pedido do titular (`account_closure`: pedido, prazo, cancelamento, anonimização e arquivos apagados) por 5 anos, para responder à ANPD.
- **ShedLock também no `ExpirySweepService`**, que hoje roda sem lock em várias instâncias.
- **Constitution:**
  - a regra 19 ganha a exceção do job de retenção: só ele apaga linhas de fato, e só nas categorias marcadas para apagar;
  - regra nova 57: todo modelo com dado pessoal declara a categoria de retenção e entra no job.

**Fora de escopo:**

- Rescisão do contrato por suspensão do motorista ou por documento vencido: VAN-36 (`[Contract e Proposal - 8]`). Aqui a suspensão só avisa e marca o motivo, que a VAN-36 vai usar
- Bloqueio automático por documento vencido: VAN-14. Ela vai chamar a suspensão desta change com o motivo `DOCUMENT_EXPIRED`
- Telas do admin (VAN-27) e do mobile: são changes próprias no `vanep-frontend` e no `vanep-mobile`. Esta change entrega as rotas e o que cada app precisa (seção "Apps" do `design.md`)
- Autoria do assistente nas viagens (checklist e baixa): VAN-9. A categoria de retenção já fica declarada, e a VAN-9 anonimiza o autor pelo mesmo job
- Log do Geocoding (90 dias) e coordenadas do endereço: VAN-96. A categoria fica declarada, e a VAN-96 entra no job
- Retenção dos logs de aplicação e de acesso (6 meses, Marco Civil art. 15): fica na infraestrutura de logs (VAN-85), não no banco
- O `rating` editável pelo próprio cliente no `PATCH /api/clients/{token}`: bug encontrado durante esta spec, com task própria

## Capabilities

### New Capabilities

- `account-status`: estado da conta no usuário (`ACTIVE`, `SUSPENDED`, `CLOSING`, `CLOSED`), conferido em toda requisição da API e no login, e mostrado no `GET /api/user/me`.
- `account-suspension`: suspensão e reativação de motorista, cliente e assistente pelo admin, com motivo, autor, histórico, efeitos por perfil, impacto e avisos. Inclui o fim do `DELETE` de perfil e a conversão dos perfis excluídos pelo `DELETE` antigo.
- `account-closure`: encerramento de conta pelo titular, com prévia, confirmação por código, bloqueio por contrato em andamento, encerramento do que é efêmero, avisos, prazo de arrependimento e cancelamento.
- `data-retention`: política de retenção por categoria, declaração da categoria em todo modelo, job diário com lock, anonimização da conta encerrada, purga dos arquivos, prazo do contrato e das negociações, e registro do pedido do titular.

### Modified Capabilities

Nenhuma em `openspec/specs/`. `driver-crud`, `client-crud`, `assistant-api-feature` e `service-request-proposal` ainda não foram arquivadas, então não há spec base para delta delas. Ao arquivar:

- a `account-suspension` remove o `DELETE` e o `restore` da `driver-crud` e o `DELETE` e o `active` do `PATCH` da `client-crud`;
- a `account-suspension` acrescenta pré-condições ao aceite e à resposta da `service-request-proposal`;
- a `data-retention` fecha a pendência de anonimização das negociações da `service-request-proposal`.

## Impact

- **Schema (a `main` está em `V89`; a pilha da VAN-32 usa `V90` e `V91`):**
  - `V92`: `users.account_status`, `user_suspension` e `account_closure`;
  - `V93`: os perfis excluídos pelo `DELETE` antigo viram suspensões `LEGACY_DELETE`;
  - `V94`: tabela `shedlock`;
  - `V95`: `closed_at` e marcas de purga em `contract` e `service_request`;
  - uma migration própria para os tipos de notificação novos, se a coluna não os comportar depois da `V91` da VAN-32.

  Reconfirmar os números antes de cada merge (R6)
- **Pacotes novos:**
  - `br.com.vanep.account`: estado, suspensão e encerramento (modelos, repositórios, serviços, controllers, DTOs e o filtro do estado);
  - `br.com.vanep.retention`: catálogo (`@PersonalData`, `RetentionCategory`), varredura e jobs de anonimização e purga
- **Pacotes alterados:**
  - `driver` e `client`: sem `DELETE` nem `restore`, `accountStatus` nas listagens e o `PATCH` do cliente sem `active`;
  - `auth`: o login recusa `CLOSED`, a permissão nova vai para o `PermissionEnum`, e há o código `ACCOUNT_CLOSURE` e o cadastro recusado durante o prazo;
  - `user`: o `GET /api/user/me` traz o estado;
  - `assistant`: revogação pelo encerramento, com aviso;
  - `servicerequest` e `proposal`: retirada em lote no encerramento, pré-condições de suspensão e anonimização das negociações;
  - `clientdriver`, `vehicle` e `notification`: encerramento em lote, tokens de push e tipos novos;
  - `job`: tipos novos;
  - `shared`: ShedLock no `ExpirySweepService`;
  - `seed`: permissões e exemplos de conta suspensa, em encerramento e anonimizada
- **Dependência nova:** `net.javacrumbs.shedlock` (`shedlock-spring` e `shedlock-provider-jdbc-template`)
- **API:**
  - **BREAKING:** saem `DELETE /api/drivers/{token}`, `DELETE /api/clients/{token}` e `POST /api/drivers/{token}/restore`, e o `active` do `PATCH /api/clients/{token}`;
  - novas rotas do admin para a suspensão; novas rotas do titular em `/api/user/me/closure`;
  - `GET /api/user/me`, `GET /api/drivers` e `GET /api/clients` ganham `accountStatus`;
  - erros novos com `code` estável (VAN-89): `account.suspended`, `account.closure_pending`, `account.closure.blocked` (com `blockers`), `account.already_suspended`, `account.not_suspended`, `account.suspension.admin_target`, `account.closed`, `account.closure.invalid_code`, `account.closure.not_pending`, `signup.account_closure_pending`, `proposal.accept.driver_suspended` e `service_request.client_suspended`
- **Permissões novas:** `suspend_user`, `lift_user_suspension` e `show_user_suspension`, no bundle do admin pelo `DataSeeder`
- **Constitution:** exceção na regra 19 e regra nova 57
- **Apps:** o admin (VAN-27) troca o excluir por suspender e reativar com motivo. O mobile ganha a tela de encerrar conta e o aviso de conta suspensa. Os PRs com **BREAKING** entram na `main` junto com essas versões (R4)
- **Task:** VAN-90 no Genwork (`[Conta] Encerramento de conta, suspensão pelo admin e retenção de dados (LGPD)`). Relacionadas: VAN-14, VAN-27, VAN-36, VAN-89, VAN-9 e VAN-96
