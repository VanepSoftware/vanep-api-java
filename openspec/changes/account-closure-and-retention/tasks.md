> **Encerramento de conta, suspensão pelo admin e retenção de dados (LGPD).** Esta change é dividida em 9 PRs pelas regras 36 a 43, **em sequência** sobre a branch `VAN-90/spec-account-closure-and-retention`, que só traz esta change do openspec: cada branch nasce da anterior e cada PR aponta a anterior como `--base`. A seção de cada PR tem o número dele. Ver o grafo no fim do `design.md`. A task no Genwork é a **VAN-90**: a chave vai no título e na branch de cada PR (regra 47).
>
> ```
> main ─ spec ─ PR 1 ─ PR 2 ─ PR 3 ─ PR 4 ─ PR 5 ─ PR 6 ─ PR 7 ─ PR 8 ─ PR 9
> ```

> [!IMPORTANT]
> **O PR 4 é BREAKING:** saem `DELETE /api/drivers/{token}`, `DELETE /api/clients/{token}`, `POST /api/drivers/{token}/restore` e o `active` do `PATCH /api/clients/{token}`. O merge dele fica pendente da versão do admin sem o excluir (R4).

> [!WARNING]
> **O job de retenção nasce desligado** (`vanep.retention.enabled=false`), e os prazos da tabela D11 são provisórios. Ligar em produção só depois da revisão jurídica (Q1, R1), e primeiro com `dry-run`.

> [!NOTE]
> **Rescisão por suspensão ou por documento vencido é da VAN-36, e o bloqueio por documento é da VAN-14.** Aqui a suspensão não muda o estado de nenhum contrato (D4).

## Preparação

- [x] Ler `constitution.md` inteiro antes de qualquer trabalho (`openspec/rules.md` regra 1)
- [ ] Revisar `proposal.md`, `design.md` e os quatro specs (`account-status`, `account-suspension`, `account-closure`, `data-retention`)
- [ ] Decidir Q2 (bloquear ou cancelar o `AWAITING_SIGNATURES`), Q3 (prazo de arrependimento), Q4 (hash do CPF por fraude) e Q5 (viagem do motorista suspenso), e registrar no `design.md`
- [ ] **Confirmar os números de Flyway** na `main` e em todas as branches remotas (`git ls-tree`) e com `make check-migrations`. Esta change usa `V92` a `V95`, com a `main` em `V89` e a pilha da VAN-32 em `V90` e `V91`. **Reconfirmar antes do merge de cada PR com migration** (R6)
- [ ] Contar em produção os `driver` e `client` com `deleted_at` e as colisões com outro perfil vivo do mesmo usuário (R3)
- [ ] Criar no Genwork a revisão jurídica da tabela de retenção (Q1), o bug do `rating` editável pelo próprio cliente no `PATCH /api/clients/{token}` e as changes do admin (VAN-27) e do mobile, e citar as chaves na VAN-90
- [x] Branch `VAN-90/spec-account-closure-and-retention` a partir da `main`, só com `openspec/changes/account-closure-and-retention/`. É a base da pilha

## 1. PR 1 — Riscos confirmados e base do estado da conta

> Goal: saber com teste o que quebra hoje com perfil soft-deletado, e ter o schema e os modelos de estado, suspensão e encerramento. Sem regra nova ainda.
> Depends on: `VAN-90/spec-account-closure-and-retention` | Parallel with: —
> Order: test → migration → model → repository

- [ ] 1.1 Criar branch `VAN-90/1-account-status-schema` a partir da `VAN-90/spec-account-closure-and-retention`
- [ ] 1.2 Testes de risco (repositório e slice): com o motorista soft-deletado, ler o vínculo, a lista de contratos do cliente e o assistente vinculado; com o cliente soft-deletado, a lista de vínculos do motorista. Registrar no PR o que quebra (esperado: `FetchNotFoundException` ou 500). Os testes ficam `@Disabled` com o motivo até o PR 4, que os liga
- [ ] 1.3 Testes dos modelos: `UserModel` nasce `ACTIVE`; a segunda suspensão aberta do mesmo usuário viola o índice; o segundo encerramento `PENDING` também
- [ ] 1.4 Migration `V92__account_status_suspension_and_closure.sql`: `users.account_status varchar(16) not null default 'ACTIVE'` com check; `user_suspension` (D3) com o índice único parcial `(user_id) where lifted_at is null`; `account_closure` (D6) com o índice único parcial `(user_id) where status = 'PENDING'`; FKs para `users`; comments. Conferir contra um PostgreSQL limpo
- [ ] 1.5 Enums em `br.com.vanep.account.enums`: `AccountStatus`, `SuspensionReasonCode`, `AccountClosureStatus`; campo `accountStatus` no `UserModel`
- [ ] 1.6 Modelos `UserSuspensionModel` e `AccountClosureModel` (sem `@SoftDelete`, D3) e os repositórios: suspensão aberta por usuário, histórico por usuário (mais nova primeiro), encerramento `PENDING` por usuário, encerramentos vencidos sem enfileirar
- [ ] 1.7 `make lint`, `make test-coverage`, QA da regra 55 (migration num PostgreSQL descartável, app sobe) e `qa.md`

## 2. PR 2 — Estado da conta em toda requisição

> Goal: suspensão e encerramento valem na requisição seguinte, e o usuário vê o próprio estado.
> Depends on: PR 1 | Parallel with: PR 7
> Order: test → service → security → DTO

- [ ] 2.1 Criar branch `VAN-90/2-account-status-gate` a partir da `VAN-90/1-account-status-schema`
- [ ] 2.2 Testes do `AccountStatusService`: lê do cache; sem Redis, lê do banco numa consulta (`SqlStatementCounter`); a mudança de estado apaga o cache depois do commit
- [ ] 2.3 Testes do filtro (spec `account-status`): `SUSPENDED` com `GET` passa e com `POST` recebe 403 `account.suspended`; `/api/user/me/closure/**` e `DELETE /api/devices/**` passam; `CLOSING` só alcança `GET /api/user/me` e o encerramento (403 `account.closure_pending`); `CLOSED` recebe 401; o token emitido antes da suspensão já é barrado; resposta no formato do `ApiProblemResponseWriter`; nada muda numa requisição recusada
- [ ] 2.4 Testes do login: password grant, grant Google, refresh e login web recusam `CLOSED`; `CLOSING` loga
- [ ] 2.5 `AccountStatusService` (cache `FailSafeCache` + fallback) e `AccountStatusFilter` registrado no `SecurityConfig` depois da autenticação do resource server
- [ ] 2.6 Recusa do `CLOSED` no `VanepUserDetailsService`, no `MobileGrantTokenIssuer`, no grant Google e no refresh
- [ ] 2.7 `GET /api/user/me` com `accountStatus`, `suspension` (sem o admin) e `closure`; chaves `account.suspended` e `account.closure_pending` em `messages*.properties`
- [ ] 2.8 `make lint`, `make test-coverage`, QA da regra 55 (estado mudado direto no banco descartável, com tokens reais) e `qa.md`

## 3. PR 3 — Suspensão e reativação pelo admin

> Goal: o admin suspende e reativa com motivo, vê o impacto e o histórico; o suspenso sai do mercado; titular e famílias são avisados.
> Depends on: PR 2 | Parallel with: PR 5, PR 7
> Order: test → migration (se precisar) → repository → security → request DTO → service → controller → response DTO

- [ ] 3.1 Criar branch `VAN-90/3-admin-suspension` a partir da `VAN-90/2-account-status-gate`
- [ ] 3.2 Testes do serviço e do controller (spec `account-suspension`): suspender (201, histórico, estado); duplicada (409 `account.already_suspended`); admin como alvo (409 `account.suspension.admin_target`); `CLOSING` e `CLOSED` (409 `account.closed`); `reason` vazio, `reasonCode` desconhecido ou `LEGACY_DELETE` (400); token desconhecido (404); sem permissão, inclusive o próprio usuário (403); reativar (200), sem suspensão (409 `account.not_suspended`); histórico em ordem; impacto por perfil sem mudar nada
- [ ] 3.3 Testes dos efeitos (D4): motorista suspenso fora de busca, recomendados, perfil, foto e van públicos; solicitação para ele responde 404; aceite da proposta dele responde 409 `proposal.accept.driver_suspended` e a proposta continua `SENT`; proposta para solicitação de cliente suspenso responde 409 `service_request.client_suspended`; contrato `ACTIVE` continua `ACTIVE`; as consultas de busca alteradas sem N+1 (`SqlStatementCounter` com 1 e N motoristas, sonda no `NPlusOneRepositoryAuditTest`)
- [ ] 3.4 Testes dos avisos: `ACCOUNT_SUSPENDED` e `ACCOUNT_REACTIVATED` com e-mail ao titular; `DRIVER_SUSPENDED` e `DRIVER_REACTIVATED` uma vez por família com contrato em andamento, sem o motivo; enviados depois do commit; falha no envio não desfaz a suspensão
- [ ] 3.5 Conferir a largura de `notification.type` depois da `V91` da VAN-32; se não comportar os tipos novos, migration própria com o próximo número livre
- [ ] 3.6 Permissões `suspend_user`, `lift_user_suspension` e `show_user_suspension` no `PermissionEnum`; filtro de estado nas consultas do `DriverRepository` e da van; conferências no aceite e no envio da proposta e na abertura da solicitação
- [ ] 3.7 DTOs de pedido (`reasonCode`, `reason` com Bean Validation) e `AccountSuspensionService`, `AccountSuspensionImpactService` e `UserSuspensionController` (`POST /api/users/{token}/suspension`, `POST .../suspension/lift`, `GET .../suspensions`, `GET .../suspension/impact`)
- [ ] 3.8 `NotificationType` novos com textos; e-mails de suspensão e reativação; `accountStatus`, `closureRequestedAt` e `closureEffectiveAt` em `GET /api/drivers` e `GET /api/clients` com o filtro `accountStatus`
- [ ] 3.9 `make lint`, `make test-coverage`, `make audit-n-plus-one-suite`, QA da regra 55 (admin, motorista, cliente e assistente com tokens reais; caminho feliz e uso indevido) e `qa.md`

## 4. PR 4 — Fim do `DELETE` de perfil e conversão dos perfis antigos (BREAKING)

> Goal: nenhuma rota apaga perfil, o suspender substitui o `active`, e os perfis apagados antes viram suspensões legíveis.
> Depends on: PR 3 | Parallel with: PR 5, PR 7
> Order: test → migration → security → service → controller → seeder

- [ ] 4.1 Criar branch `VAN-90/4-remove-profile-delete` a partir da `VAN-90/3-admin-suspension`
- [ ] 4.2 Testes: as três rotas não existem mais (nada é soft-deletado); `PATCH /api/clients/{token}` com `active` responde 400 e não muda nada; ligar os testes de risco do PR 1, agora verdes depois da conversão; atualizar o `DriverControllerTest` e o `ClientControllerTest`
- [ ] 4.3 Migration `V93__legacy_profile_deletes_to_suspensions.sql` (D9): zera `deleted_at` dos perfis sem colisão, abre a suspensão `LEGACY_DELETE` sem autor com a data antiga e põe o usuário em `SUSPENDED`; colisões em `raise notice`. Testar contra um PostgreSQL com perfis apagados e uma colisão
- [ ] 4.4 Remover `delete_driver`, `restore_driver` e `delete_client` do `PermissionEnum`; remover as rotas, `DriverService.delete`/`restore`, `ClientService.delete` e o `active` do `ClientUpdateRequestDTO`; código morto junto (regra 34)
- [ ] 4.5 `DataSeeder`: exemplos de motorista suspenso com histórico e de cliente `LEGACY_DELETE`
- [ ] 4.6 `make lint`, `make test-coverage`, QA da regra 55 (conversão real da `V93`, rotas antigas, `PATCH` com `active`) e `qa.md`. Merge só junto com a versão do admin sem o excluir (R4)

## 5. PR 5 — Efeitos do encerramento por perfil (sem rota)

> Goal: um serviço que, numa transação, encerra o que é efêmero para cliente, motorista e assistente, com avisos. Ainda sem rota.
> Depends on: PR 2 | Parallel with: PR 3, PR 4, PR 7
> Order: test → repository → service

- [ ] 5.1 Criar branch `VAN-90/5-closure-effects` a partir da `VAN-90/4-remove-profile-delete`
- [ ] 5.2 Testes do `AccountClosureEffectsService` (spec `account-closure`): cliente (solicitações abertas `WITHDRAWN` com as propostas; vínculos sem contrato `INACTIVE`); motorista (propostas `SENT` `WITHDRAWN`; solicitações abertas `DECLINED`; vínculos sem contrato `INACTIVE`; disponibilidade desligada; vans desativadas; convites cancelados; assistentes revogados); assistente (vínculo revogado); todos (`oauth2_authorization` do usuário apagadas, `device_token` e códigos pendentes apagados); vínculo com contrato em andamento não muda
- [ ] 5.3 Testes dos avisos: `ASSISTANT_LINK_ENDED` a cada assistente revogado pelo encerramento do motorista, e ao motorista pelo do assistente, depois do commit
- [ ] 5.4 Métodos em lote nos serviços que já existem (retirada de solicitação, retirada e recusa, revogação de assistente, cancelamento de convite, inativação de vínculo, desativação de van), sem N+1 (`SqlStatementCounter` com 1 e N itens)
- [ ] 5.5 `AccountClosureEffectsService` e `AccountClosureBlockerService` (contratos em `IN_PROGRESS` em que o usuário é parte, com o nome da outra parte)
- [ ] 5.6 `make lint`, `make test-coverage`, `make audit-n-plus-one-suite`. Sem QA HTTP: nenhuma rota nova (registrar no PR)

## 6. PR 6 — Rotas do encerramento

> Goal: o titular prevê, confirma por código, pede, consulta e cancela o encerramento; o cadastro com o mesmo CPF ou e-mail é recusado no prazo.
> Depends on: PR 5 | Parallel with: PR 7
> Order: test → security → request DTO → service → controller → response DTO

- [ ] 6.1 Criar branch `VAN-90/6-closure-routes` a partir da `VAN-90/5-closure-effects`
- [ ] 6.2 Testes (spec `account-closure`): prévia por perfil sem mudar nada; admin recebe 403; código 202 (inclusive conta só-Google), rate limit, código novo invalida o anterior; pedido válido (202, `effectiveAt` = pedido + prazo, `CLOSING`, efeitos aplicados); bloqueado (409 `account.closure.blocked` com `blockers`, nada muda, código continua válido); código errado, usado ou vencido (400 `account.closure.invalid_code`); repetido (409 `account.closure_pending`); consulta (200 ou 404 `account.closure.not_pending`); cancelamento no prazo (204, estado anterior, inclusive `SUSPENDED`) e depois do prazo (409); e-mails de pedido e de cancelamento uma vez
- [ ] 6.3 Testes do cadastro: CPF ou e-mail de conta `CLOSING` recusados com 409 `signup.account_closure_pending` em todas as rotas de cadastro (inclusive Google), junto dos outros campos duplicados
- [ ] 6.4 `AuthCodePurpose.ACCOUNT_CLOSURE` e emissão pela `AuthCodeIssuePolicy`; `AccountClosureService` (pedido numa transação com os efeitos do PR 5, consulta e cancelamento); prazo em `vanep.account-closure.grace-period` (padrão `30d`)
- [ ] 6.5 `AccountClosureController` (`GET /api/user/me/closure/preview`, `POST .../code`, `POST /api/user/me/closure`, `GET` e `DELETE /api/user/me/closure`) e DTOs; checagem no cadastro (`SignupDuplicateException`)
- [ ] 6.6 E-mails do código, do pedido e do cancelamento; chaves de mensagem novas
- [ ] 6.7 `DataSeeder`: exemplo de conta `CLOSING`
- [ ] 6.8 `make lint`, `make test-coverage`, QA da regra 55 (cliente, motorista com assistentes e assistente com tokens reais; bloqueio por contrato; cancelamento com novo login; cadastro repetido) e `qa.md`

## 7. PR 7 — Catálogo de retenção, ShedLock e constitution

> Goal: todo modelo declara a categoria de retenção, os jobs agendados têm lock e a constitution tem as regras novas.
> Depends on: PR 1 | Parallel with: PR 2 a PR 6
> Order: test → migration → código → constitution

- [ ] 7.1 Criar branch `VAN-90/7-retention-catalog` a partir da `VAN-90/6-closure-routes`
- [ ] 7.2 Teste de arquitetura: toda `@Entity` de `br.com.vanep` tem `@PersonalData` ou `@NoPersonalData`; falha nomeando a entidade
- [ ] 7.3 Teste do lock: duas execuções simultâneas do `ExpirySweepService` rodam uma vez só (H2)
- [ ] 7.4 Migration `V94__create_shedlock.sql`; dependências `shedlock-spring` e `shedlock-provider-jdbc-template`; `@EnableSchedulerLock` e `LockProvider` (`JdbcTemplateLockProvider`) em `config`
- [ ] 7.5 `RetentionCategory` (prazo, base legal e destino, D11), `@PersonalData` e `@NoPersonalData` em `br.com.vanep.retention`; anotar todas as entidades
- [ ] 7.6 `@SchedulerLock` no `ExpirySweepService`
- [ ] 7.7 Constitution: exceção na regra 19 e regra 57 (D13)
- [ ] 7.8 `make lint`, `make test-coverage`, QA da regra 55 (duas instâncias contra o mesmo PostgreSQL descartável, a varredura roda uma vez) e `qa.md`

## 8. PR 8 — Varredura e anonimização da conta encerrada

> Goal: depois do prazo, a conta é anonimizada no lugar, os arquivos saem do storage e o que não tem base é apagado, sem quebrar o histórico.
> Depends on: PR 6, PR 7 | Parallel with: —
> Order: test → repository → service (handler) → mapper

- [ ] 8.1 Criar branch `VAN-90/8-account-anonymization` a partir da `VAN-90/7-retention-catalog`
- [ ] 8.2 Testes da varredura (spec `data-retention`): acha os encerramentos vencidos e enfileira um `ANONYMIZE_ACCOUNT` por conta (marca `anonymization_enqueued_at`); duas execuções não duplicam; desligada por padrão; `dry-run` só loga; apaga `user_suspension` e `account_closure` vencidos
- [ ] 8.3 Testes do handler: valores neutros de D10 (únicos por linha, documento recusado pelo `CpfValidator`); perfil, bio, CNPJ e foto limpos; endereço e dependentes sem contrato anonimizados e soft-deletados; áreas de atendimento removidas; notificações apagadas; conversas sem contrato `ACTIVE` apagadas e com contrato mantidas; `CLOSED` e `anonymized_at`; rodar de novo não muda nada
- [ ] 8.4 Testes do histórico: contrato `ENDED`, vínculo, avaliação, assistente e conversa da conta anonimizada continuam legíveis (200) com "Usuário removido" e sem CPF, e-mail ou telefone; média da avaliação inalterada; motorista `CLOSED` nunca volta à busca
- [ ] 8.5 Testes dos arquivos: foto, CNH, documentos e fotos da van apagados do storage depois do commit pelo descarte de mídia; o PDF do contrato não; falha do storage tenta de novo e não desfaz; `files_purged_at` só quando todos saíram
- [ ] 8.6 `JobType` `ANONYMIZE_ACCOUNT` e handler; `RetentionSweepService` com `@Scheduled(cron)`, `@SchedulerLock`, `Clock` e lote; propriedades `vanep.retention.enabled`, `dry-run`, `cron` e `batch-size` (regra 3)
- [ ] 8.7 `UserDisplayNameMapper` e a troca do nome nos mappers de vínculo, contrato, avaliação, conversa, assistente e listagens; mensagem `account.closed.display_name`
- [ ] 8.8 `DataSeeder`: exemplo de conta anonimizada com contrato `ENDED`
- [ ] 8.9 `make lint`, `make test-coverage`, `make audit-n-plus-one-suite`, QA da regra 55 (relógio adiantado no PostgreSQL descartável, storage local verificado, histórico lido pela outra parte) e `qa.md`

## 9. PR 9 — Prazo do contrato e das negociações

> Goal: no fim do prazo legal, o contrato perde a identificação e o PDF, e as negociações que não viraram contrato perdem os dados da criança.
> Depends on: PR 8 | Parallel with: —
> Order: test → migration → model → service (handlers)

- [ ] 9.1 Criar branch `VAN-90/9-contract-and-negotiation-retention` a partir da `VAN-90/8-account-anonymization`
- [ ] 9.2 Testes: a transição para estado final grava `closed_at` no contrato e na solicitação; `PURGE_CONTRACT_RECORDS` só para contratos 5 anos depois de `ENDED`, `TERMINATED` ou `SUPERSEDED`, ou 180 dias depois de `CANCELLED` sem assinatura; anonimiza a foto dos termos e dos itens, apaga o PDF, mantém estado, datas e valores; nunca toca contrato em andamento; idempotente
- [ ] 9.3 Testes: `PURGE_NEGOTIATION_RECORDS` 180 dias depois de `DECLINED`, `EXPIRED` ou `WITHDRAWN` sem conversão, para qualquer conta; anonimiza os dados da criança copiados na solicitação e nas propostas; idempotente
- [ ] 9.4 Migration `V95__retention_markers.sql`: `contract.closed_at`, `contract.records_purged_at`, `service_request.closed_at` e `service_request.personal_data_purged_at`, preenchidos com `updated_at` nos estados finais; índices parciais para a varredura
- [ ] 9.5 `closed_at` nas transições (`ContractTransitionPolicy`/`ContractService`, `ServiceRequestService`, `ExpirySweepService`); handlers e varredura dos dois jobs novos; prazos configuráveis
- [ ] 9.6 `make lint`, `make test-coverage`, QA da regra 55 (relógio adiantado, PDF apagado do storage, resposta do admin sem identificação) e `qa.md`
- [ ] 9.7 Atualizar a VAN-90 no Genwork com o que entrou e o que ficou para a VAN-36, a VAN-14, a VAN-9, a VAN-96 e a revisão jurídica
