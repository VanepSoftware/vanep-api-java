> **Fase 4 do spike "Propostas e Contratos" (V2).** Esta change é dividida em 7 PRs pelas regras 36 a 43, **em sequência** sobre a branch `VAN-32/spec-contract-signature`, que só traz esta change do openspec: cada branch nasce da anterior e cada PR aponta a anterior como `--base`. Ver o grafo no fim do `design.md`. A task no Genwork é a **VAN-32**: a chave vai no título e na branch de cada PR (regra 47).
>
> ```
> main ─ spec ─ PR 1 ─ PR 2 ─ PR 3 ─ PR 4 ─ PR 5 ─ PR 6 ─ PR 7
> ```

> [!IMPORTANT]
> **As decisões S1 a S26 estão no Spike — Assinatura de Contratos**, seção "Integração com a Autentique (fase 4)", fechadas em 03/12/2026. **O PR 2 começa pelo experimento E3 (D13)** e para se uma resposta mudar uma decisão.

> [!WARNING]
> **Produção sobe com a flag `CONTRACT_SIGNATURE` desligada** (ela substituiu o `VANEP_SIGNATURE_ENABLED` na VAN-169) até ter a conta da Autentique, o Profissional Anual e a VAN-98 (D3). O PDF assinado fica no volume local da VPS até a VAN-98 (R5).

> [!NOTE]
> **Nenhum teste chama a Autentique (regra 50).** Os testes usam o `FakeContractSignatureGateway` ou o `MockRestServiceServer`; o QA da regra 55 usa o sandbox real com a chave do `.env`.

## Preparação

- [ ] Ler `constitution.md` inteiro antes de qualquer trabalho (`openspec/rules.md` regra 1)
- [ ] Revisar `proposal.md`, `design.md` e os sete specs (`contract-signature-gateway`, `contract-signature-request`, `contract-signature-webhook`, `contract-signature-reconciliation`, `contract-refusal`, `contract-signature-deadline`, `contract-signature-notifications`)
- [ ] Atualizar a `main` local (`git pull`): ela precisa da VAN-89 (#358) e da `contract-generation` (#369)
- [ ] **Confirmar o número de Flyway** na `main` e nas branches remotas (`git ls-tree`) e com `make check-migrations`. Esta change usa `V90` e `V91`, com a `main` em `V89`. **Reconfirmar antes do merge do PR 1** (R10)
- [ ] Pôr no `.env` local `AUTENTIQUE_API_TOKEN` (a chave de sandbox de 03/12), `AUTENTIQUE_WEBHOOK_SECRETS` (os segredos dos dois endpoints, separados por vírgula), `AUTENTIQUE_SANDBOX=true` e `VANEP_SIGNATURE_RECONCILE_AFTER=PT1M`; nunca no Git (regra 4). Depois, ligar a flag `CONTRACT_SIGNATURE` no admin
- [ ] Atualizar a descrição da VAN-32 no Genwork com o escopo desta change, o liga-desliga e as decisões S1 a S26
- [ ] Branch `VAN-32/spec-contract-signature` a partir da `main`, só com `openspec/changes/contract-signature/`. É a base da pilha

## 1. PR 1 — Schema da assinatura e a interface do provedor

> Goal: o documento sabe guardar tudo da assinatura, os eventos do webhook têm onde ficar, e o resto do código conversa com uma interface que não cita a Autentique.
> Depends on: `VAN-32/spec-contract-signature` | Parallel with: —
> Order: test → migration → model → repository → interface → fake

- [x] 1.1 Criar branch `VAN-32/1-signature-schema-and-gateway` a partir da `VAN-32/spec-contract-signature`
- [x] 1.2 Testes do repositório do documento: cada escrita condicional (`markSent`, `markClientSigned`, `markDriverSigned`, `markFinished`, `markCancelled`, `markReconciled`, `markDeliveryFailed`) muda a linha só a partir do estado de origem e devolve 0 na segunda vez; `findBySignatureProviderDocumentId`; a busca da varredura (enviados, sem desfecho, contrato `AWAITING_SIGNATURES`, da notícia mais antiga para a mais nova) sem N+1
- [x] 1.3 Testes do `SignatureWebhookEventRepository`: `insertIfAbsent` devolve 1 e depois 0 para o mesmo `(provider, event_id)`; `markProcessedByProviderDocumentId`
- [x] 1.4 Migration `V90__contract_document_signature.sql`: colunas do D12 em `contract_document`, com os `CHECK`s e os índices; tabela `signature_webhook_event` com o único `(provider, event_id)` e o índice dos não processados; comments. Conferir que sobe contra um PostgreSQL limpo e sobre um banco com documentos da fase 3
- [x] 1.5 `ContractDocumentModel` com as colunas novas (fora de `updatable = false`, incluindo `signature_send_failure_code` e `signature_send_failed_at`); enums `SignatureProvider`, `SignatureProviderErrorCode`, `SignatureSendFailureCode`, `ContractCancelReason`, `ContractRefusalReason` (com o papel de cada motivo) e `SignatureStatus` (derivado: `NOT_SENT`, `SEND_FAILED`, `AWAITING_CLIENT`, `AWAITING_DRIVER`, `FINISHING` — este incluído no 7.2 — `SIGNED`, `CANCELLED`); `SignatureWebhookEventModel`
- [x] 1.6 `ContractDocumentRepository` com as escritas condicionais e `SignatureWebhookEventRepository`. Testes 1.2 e 1.3 verdes
- [x] 1.7 Pacote `signature`: `ContractSignatureGateway` e os records (`SignatureRequest`, `Signer`, `SignatureEnvelope`, `SignatureEnvelopeState`, `SignedFileKind`), `SignatureProviderException` (transitória ou permanente, com `SignatureProviderErrorCode`); `FakeContractSignatureGateway` em `src/test` com estado programável
- [x] 1.8 `MediaSlot.CONTRACT_SIGNED_PDF` (`contract/signed`) e `CONTRACT_PADES_PDF` (`contract/pades`), `Kind.PDF`, privados; teste do slot
- [x] 1.9 `make lint` + `./mvnw verify -B` + `make audit-n-plus-one-suite`
- [x] 1.10 QA da regra 55 (`scripts/qa/contract-signature/qa.sh`, resultado no `qa.md`): `V90` sobre um banco com contratos da fase 3; cada `CHECK` recusa a combinação proibida (envio pela metade, motorista assinado sem o responsável, nota sem `OTHER`, `cancel_reason` sem `cancelled_at`); o único do webhook recusa o evento repetido; regressão do QA da `contract-generation`

## 2. PR 2 — Experimento E3 e o adaptador da Autentique

> Goal: as perguntas abertas estão respondidas, e a Autentique está atrás da interface, com sandbox por ambiente e sem segredo no código.
> Depends on: PR 1 | Parallel with: —
> Order: experimento → test → config → adapter

- [x] 2.1 Criar branch `VAN-32/2-autentique-adapter` de dentro da branch do PR 1
- [x] 2.2 **Experimento E3 (D13)**, contra o sandbox, feito em 04/12/2026. Respostas na seção "Respostas do experimento" do `design.md`
- [x] 2.3 Testes do adaptador com `MockRestServiceServer`:
    - **`create`:** monta o multipart (`operations`, `map`, arquivo) com o responsável primeiro, o motorista depois, só e-mail, `sortable`, `refusable: false`, `qualified: false`, `sandbox` e `deadline_at`; `configs.cpf` e `scrolling_required` só com as flags; lê o id, os ids das assinaturas e os links;
    - **`findByReference`:** lê todas as páginas necessárias, inclui sandbox quando ligado, compara o token completo e falha como transitória se uma página falhar;
    - **`find`:** lê as assinaturas e o término;
    - **`cancel` e `download`:** pelo que o experimento mostrar;
    - **classificação dos erros:** 401/403 (`AUTH_FAILED`), erro de validação em `signers.*.email` (`INVALID_SIGNER_EMAIL`), demais erros GraphQL (`REJECTED`, preservando `extensions`), e 429/5xx/transitórios (`UNAVAILABLE`); `document_not_found` volta como "não existe";
    - **links:** `createLinkToSignature` para cada signatário, e só para os que faltam num documento reaproveitado; a assinatura sem ação do dono da conta é ignorada.
- [x] 2.4 Testes do `AutentiqueConfigGuard`: `prod` com sandbox ligado não sobe; assinatura ligada sem token não sobe; `prod` sem segredo do webhook não sobe; fora de `prod`, sem segredo, sobe; assinatura desligada sobe sem nada
- [x] 2.5 Propriedades `vanep.signature.*` e `vanep.signature.autentique.*` no `application.properties` (do ambiente, regra 1); `application-prod.properties` com `sandbox=false`; `.env.example` com as variáveis vazias e um comentário de onde achar cada uma
- [x] 2.6 `AutentiqueRestClientConfig`, `AutentiqueSignatureGateway` e `AutentiqueConfigGuard`. Testes 2.3 e 2.4 verdes
- [x] 2.7 `make lint` + `./mvnw verify -B`
- [x] 2.8 QA da regra 55: com a chave do `.env`, um teste manual guiado pelo `qa.sh` (`signature-smoke`) cria um documento real no sandbox pelo adaptador, lê o estado e cancela; o mesmo com a chave errada falha como permanente

## 3. PR 3 — Envio para assinatura e o link no app

> Goal: o documento pronto vai para a Autentique sozinho, e cada parte consegue o link na vez dela.
> Depends on: PR 2 | Parallel with: —
> Order: test → service → handler → controller → DTO

- [x] 3.1 Criar branch `VAN-32/3-send-and-link` de dentro da branch do PR 2
- [x] 3.2 Testes do envio (spec `contract-signature-request`):
    - o `Ready` do documento enfileira `SEND_CONTRACT_FOR_SIGNATURE` com a assinatura ligada, e não enfileira desligada nem com o contrato cancelado;
    - o handler cria pelo fake e grava tudo uma vez, e rodar duas vezes não cria outro;
    - os e-mails enviados são os das contas das duas partes;
    - **documento duplicado (D4):** a resposta do `create` se perde e a nova tentativa usa o documento existente, sem criar outro, gerando só os links que faltam; e-mail, ordem ou sandbox diferente, ou dois documentos, falham como permanentes sem criar; listagem com erro falha como transitória sem criar; documento de outro contrato nunca é usado;
    - falha permanente e transitória pela classificação do PR 2, marcando `signature_send_failed_at` e `signature_send_failure_code` no `GaveUp` (via savepoint) e limpando no retry/envio;
    - o retry do admin reenfileira o envio que falhou e cria um envio para o contrato nunca enviado; responde 409 `already_sent`, `send_in_progress`, `disabled`, `not_awaiting` e `contract.document.not_ready`;
    - ligar a assinatura não envia sozinha os contratos com PDF já pronto.
- [x] 3.3 Testes do link:
    - **a vez certa:** responsável antes de assinar; motorista só depois, com o prazo certo de cada um;
    - **erros 409:** `not_your_turn`, `not_sent`, `send_failed`, `not_awaiting` e `disabled`;
    - **acesso:** 403 para quem não é parte;
    - **na resposta do contrato:** nunca sai o link, e o bloco `signature` tem cada estado (incluindo `SEND_FAILED` e `sendFailureCode` filtrado por papel), com `refusalNote` só para o admin, lido em lote (`SqlStatementCounter`).
- [x] 3.4 `JobType.SEND_CONTRACT_FOR_SIGNATURE` (D4), `ContractSignatureDispatchListener`, `SendContractForSignatureJobHandler`, `ContractSignatureService.send`
- [x] 3.5 `ContractSignatureController`: `GET /api/contracts/{token}/signature-link` (`@sec.isContractParty`, ajustado de `show_contract` no 7.6) e `POST /api/contracts/{token}/signature/retry` (`update_contract`); `SignatureLinkResponseDTO`
- [x] 3.6 `ContractSignatureResponseDTO` no `ContractResponseDTO`, montado do documento já lido em lote; mensagens novas em `messages*.properties`. Testes 3.2 e 3.3 verdes
- [x] 3.7 `make lint` + `./mvnw verify -B` + `make audit-n-plus-one-suite`
- [x] 3.8 QA da regra 55, contra o sandbox real:
    - **envio:** o seed da Fernanda é enviado sozinho, e o link responde certo para cada parte e para estranhos;
    - **liga-desliga:** desligado, nada é enviado e o `PATCH` do admin continua funcionando;
    - **retry:** reenvio depois de derrubar a rede do worker. Sem prints, por decisão do João.

## 4. PR 4 — Webhook e reconciliação

> Goal: o que acontece na Autentique chega ao contrato por um caminho só, sem depender da ordem nem da entrega dos eventos, e as duas assinaturas levam o contrato a `SIGNED`.
> Depends on: PR 3 | Parallel with: —
> Order: test → security → service → handler → controller

- [x] 4.1 Criar branch `VAN-32/4-webhook-and-reconciliation` de dentro da branch do PR 3
- [x] 4.2 Testes do webhook (spec `contract-signature-webhook`):
    - **HMAC:** com dois segredos configurados, evento assinado com qualquer um passa; certo passa e errado ou ausente dá 401 sem gravar; sem segredo (fora de `prod`), o evento sem cabeçalho é aceito e só dispara a reconciliação;
    - **token:** um `Authorization` vencido não atrapalha;
    - **produção sem segredo:** 401 sem gravar, mesmo com a assinatura desligada;
    - **duplicado:** o mesmo evento duas vezes dá um registro e um job;
    - **ignorados:** tipo fora da lista e sandbox trocado;
    - **`delivery_failed`:** grava a data;
    - **LGPD:** o payload não é guardado.
- [x] 4.3 Testes da reconciliação (spec `contract-signature-reconciliation`):
    - **assinaturas:** a do responsável é gravada e avisa uma vez; a do motorista é gravada;
    - **conclusão:** término baixa os dois arquivos e leva a `SIGNED`, com o vínculo `ACTIVE`;
    - **vaga tomada:** dois contratos do mesmo dependente, o segundo a terminar cai com `SLOT_TAKEN` e guarda os arquivos;
    - **contrato fechado ou desconhecido:** não muda nada;
    - **ordem trocada:** `finished` antes do `accepted` dá o mesmo resultado;
    - **arquivo final que não baixa:** o contrato não vira `SIGNED`, as assinaturas ficam gravadas e o log `ERROR` avisa;
    - **documento reaproveitado no envio (D4):** enfileira a reconciliação, porque alguém pode já ter assinado;
    - **idempotência:** rodar duas vezes não baixa de novo;
    - **PDF assinado:** o responsável, o motorista e o admin abrem; outra pessoa recebe 403; antes das duas assinaturas, 409 `contract.signature.not_signed`; o PDF original continua igual; nenhuma rota entrega o PAdES.
- [x] 4.4 `SecurityConfig`: cadeia própria para `POST /api/webhooks/autentique` antes da `/api/**`, pública, sem CSRF e sem resource server; teste de segurança
- [x] 4.5 `SignatureWebhookService` (HMAC em tempo constante, leitura mínima, filtro, `insertIfAbsent`, enfileiramento) e `AutentiqueWebhookController` fino
- [x] 4.6 `JobType.RECONCILE_CONTRACT_SIGNATURE`, `ReconcileContractSignatureJobHandler`, `ContractSignatureReconciler`; `ContractService.markSignedBySignature` (pública, sem rota, com as regras da `changeStatus`, devolvendo `SIGNED` ou `SLOT_TAKEN`); cancelamento por vaga tomada na mesma transação; `ContractSignatureEvent` (`ClientSigned`, `Signed`, `Cancelled`) publicado, ainda sem ouvinte de aviso. Testes 4.2 e 4.3 verdes
- [x] 4.7 `GET /api/contracts/{token}/document/signed` e `signature.signedPdfSha256` (D7)
- [x] 4.8 `make lint` + `./mvnw verify -B` + `make audit-n-plus-one-suite`
- [x] 4.9 QA da regra 55, contra o sandbox real:
    - **com túnel e webhook cadastrado:** assinar os dois lados pelo navegador, e o contrato fica `SIGNED` com os arquivos no slot;
    - **webhook falso e repetido:** evento com HMAC errado dá 401; o mesmo evento reenviado não duplica;
    - **vaga tomada:** com dois contratos do mesmo filho;
    - **regressões:** QA da `contract-generation` e da `service-request-proposal`.

## 5. PR 5 — Recusa, prazos e admin

> Goal: qualquer parte recusa pelo app antes de assinar, o prazo de 48 h por parte é cumprido, e o admin não assina mais por ninguém.
> Depends on: PR 4 | Parallel with: —
> Order: test → request DTO → service → handler → controller

- [x] 5.1 Criar branch `VAN-32/5-refusal-deadline-admin` de dentro da branch do PR 4
- [x] 5.2 Testes da recusa (spec `contract-refusal`):
    - **cada papel:** cada motivo do papel passa, e motivo do outro papel dá 422;
    - **"Outro":** sem nota dá 422; nota acima de 280 dá 400;
    - **o motorista** recusa antes do responsável assinar;
    - **quem já assinou** recebe 409, mesmo quando o aviso da Autentique ainda não chegou, e a assinatura fica gravada;
    - **as duas partes já assinaram** sem o aviso chegar: a recusa dá 409 e o contrato vira `SIGNED`;
    - **Autentique fora do ar:** 503 e nada muda;
    - **envio sem resposta:** com o documento já assinado pelas duas partes na Autentique, a recusa e o cancelamento do admin dão 409;
    - **fora de `AWAITING_SIGNATURES`:** 409;
    - **com a assinatura desligada:** 409 `disabled`;
    - **efeito:** cancela, enfileira o cancelamento no provedor e publica `Cancelled`;
    - **depois:** a solicitação fica `CONVERTED` e uma nova solicitação ao mesmo motorista passa.
- [x] 5.3 Testes dos prazos (spec `contract-signature-deadline`):
    - o responsável vence 48 h depois do envio;
    - o motorista vence 48 h depois da assinatura do responsável, e não às 48 h do envio;
    - a reconciliação antes de cancelar salva a assinatura perdida;
    - com a Autentique fora do ar, o contrato vencido não é cancelado e a varredura seguinte tenta de novo;
    - contrato não enviado não vence;
    - contrato cancelado com o envio sem resposta: o documento que ficou na Autentique é achado e bloqueado (D8);
    - consulta de reserva no máximo uma por intervalo;
    - com mais contratos que `VANEP_SIGNATURE_SWEEP_LIMIT`, a rodada consulta só o limite, somando vencidos e sem notícia, da notícia mais antiga para a mais nova, e a seguinte pega os outros;
    - contratos que a Autentique não responde não travam os outros;
    - contrato vencido com o documento apagado na Autentique só é consultado de novo depois de `VANEP_SIGNATURE_RECONCILE_AFTER`, e volta a vencer se o documento reaparecer;
    - propostas e solicitações seguem com o `batch-size` de hoje.
- [x] 5.4 Testes do admin: `PATCH` para `SIGNED` com documento dá 409 `contract.signature.required` com a assinatura ligada e passa desligada; `CANCELLED` grava `ADMIN_CANCELLED`, enfileira o cancelamento e avisa; com as duas assinaturas já feitas, dá 409 e vira `SIGNED`; com a Autentique fora do ar, 503 e nada muda; com o documento apagado na Autentique, o admin cancela, a varredura não cancela e a recusa dá 503; contrato legado sem documento segue igual; `DELETE` de contrato enviado dá 409 `contract.signature.cancel_first` e passa depois do cancelamento
- [x] 5.5 `ContractRefusalRequestDTO`, `ContractSignatureService.refuse`, `POST /api/contracts/{token}/refuse`; rótulos dos motivos no `MessageSource`
- [x] 5.6 `JobType.CANCEL_SIGNATURE_DOCUMENT` e handler (bloqueia a assinatura pelo `deadline_at`; documento inexistente ou já concluído conta como sucesso)
- [x] 5.7 `SignatureSweepService.sweepAwaiting` (isolado em `SignatureSweepScheduler` no 7.4), enfileirando reconciliação/expiração com `VANEP_SIGNATURE_SWEEP_LIMIT` (na propriedade e no `.env.example`)
- [x] 5.8 `ContractService.changeStatus` recusa `SIGNED` de contrato com documento quando a assinatura está ligada, e o cancelamento do admin passa pelo desfecho da assinatura. Testes 5.2 a 5.4 verdes
- [x] 5.9 `make lint` + `./mvnw verify -B`
- [x] 5.10 QA da regra 55, contra o sandbox real:
    - **sem túnel, com `VANEP_SIGNATURE_RECONCILE_AFTER=PT1M`:** assinar os dois lados e chegar a `SIGNED` só pela varredura;
    - recusa pelo responsável e pelo motorista, com cada erro de uso;
    - prazo com `VANEP_SIGNATURE_DEADLINE=PT2M`;
    - assinatura feita depois do cancelamento não muda nada;
    - `PATCH` do admin com a assinatura ligada e desligada;
    - nova solicitação depois da recusa.

## 6. PR 6 — Avisos

> Goal: cada parte fica sabendo da vez de assinar, do contrato assinado e do contrato cancelado, com o motivo e sem o texto livre.
> Depends on: PR 5 | Parallel with: —
> Order: test → enums → listener → mensagens → e-mail

- [x] 6.1 Criar branch `VAN-32/6-notifications` de dentro da branch do PR 5
- [x] 6.2 Testes (spec `contract-signature-notifications`):
    - **`ClientSigned`:** um push ao motorista com o prazo no fuso de São Paulo e os primeiros nomes dos alunos ("Ana" e "Ana e Pedro"), e nenhum e-mail;
    - **`Signed`:** push e e-mail às duas partes, com a data de início;
    - **`Cancelled`:** push e e-mail às duas partes, com o texto de cada motivo; nunca a nota do "Outro";
    - **dados:** `contractToken` em todos.
- [x] 6.3 `NotificationType.CONTRACT_AWAITING_DRIVER_SIGNATURE`, `CONTRACT_SIGNED` e `CONTRACT_CANCELLED`; títulos e textos do D11 em `messages*.properties`; métodos no `NotificationEventListener`
- [x] 6.4 E-mails `contract-signed.html` e `contract-cancelled.html` no padrão dos e-mails da proposta. Testes 6.2 verdes
- [x] 6.5 `make lint` + `./mvnw verify -B`
- [x] 6.6 QA da regra 55: o fluxo inteiro no sandbox com o app de teste e o Mailpit, conferindo cada push e cada e-mail; regressão do QA da `fcm-push`

## 7. PR 7 — Ajustes da revisão da implementação

> Goal: o que a revisão de 04/12/2026 achou depois dos PRs 1 a 6. Nada muda no banco.
> Depends on: PR 6 | Parallel with: —
> Order: test → código → spec → QA

- [x] 7.1 Criar branch `VAN-32/7-signature-review-adjustments` de dentro da branch do PR 6
- [x] 7.2 **`FINISHING` (D12):** `SignatureStatus.FINISHING` quando o motorista já assinou e o contrato ainda está `AWAITING_SIGNATURES`; sem prazo no `SignatureDeadlinePolicy`; o link responde 409 `contract.signature.already_signed`. Testes no `SignatureStatusTest` e no `ContractSignatureControllerTest`
- [x] 7.3 **Trava curta na reconciliação (D7):** a Autentique é consultada sem trava; as assinaturas gravam numa transação própria, e os arquivos finais, a conclusão e a vaga em outra, que confere de novo o contrato; o `delivery_failed` grava na sua. Os testes da reconciliação continuam verdes, inclusive as duas reconciliações ao mesmo tempo
- [x] 7.4 **Varredura própria (D9):** `SignatureSweepScheduler` com `VANEP_SIGNATURE_SWEEP_INTERVAL` (propriedade e `.env.example`), ligado por `vanep.expiry-sweep.enabled`; o `ExpirySweepService` sem a assinatura; `SchedulingConfig.POOL_SIZE = 4`. Testes no `SchedulingConfigTest`, `ExpirySweepServiceTest` e `SignatureSweepSchedulerTest`
- [x] 7.5 **Aviso de recusa (D11):** só a outra parte recebe; "O contrato com {quem recusou} foi cancelado. Motivo: {motivo da lista}."; sem motivo no "Outro"; sai a chave `contract.cancel.reason.REFUSED`. Testes no `ContractNoticeServiceTest` e no `ContractSignatureNotificationTest`
- [x] 7.6 **Link só para as partes (D5):** sai o `show_contract` da rota do link
- [x] 7.7 **Interruptor só para envios novos (D3):** link e recusa de contrato já enviado funcionam com a assinatura desligada; a varredura roda sempre; o `PATCH` para `SIGNED` é recusado em contrato enviado. Testes no `SigningDisabledTest`
- [x] 7.8 Scripts de QA: `sending.sh` (U5 e U9), `signing.sh` (F0, `FINISHING`), `notifying.sh` (C1 a C3, E2, só a outra parte na recusa), `closing.sh` (bloco "signing off"); `VANEP_SIGNATURE_SWEEP_INTERVAL=PT15S` onde a varredura é acelerada
- [x] 7.9 Testes inteiros verdes e `spotless:check` (04/12/2026)
- [x] 7.10 QA da regra 55 no sandbox: `signing.sh` (F0), `notifying.sh cancelled`, `sending.sh` e `closing.sh` (04/12/2026; também `signing.sh sweep`, `refusing.sh` e `notifying.sh signed`, porque a reconciliação e os avisos mudaram)
- [x] 7.11 App (vanep-mobile): tratar `FINISHING` como no estudo "Finalizando" do canvas, tratar `SEND_FAILED` (+ `sendFailureCode` `INVALID_CLIENT_EMAIL` / `INVALID_DRIVER_EMAIL` / `INVALID_SIGNER_EMAIL`), e não pedir mais o link como admin

## Depois do merge

- [ ] Arquivar `contract-generation` e esta change no `openspec/specs` quando as duas estiverem na `main`
- [ ] Atualizar o spike de Propostas e Contratos (Andamento: fase 4 entregue) e o spike de assinatura (respostas do experimento)
- [ ] Antes do primeiro contrato real: conta de produção da Autentique e Profissional Anual (S8, S25), VAN-98 (S26), revisão jurídica, chave nova em produção (S9) e a flag `CONTRACT_SIGNATURE` ligada em produção
