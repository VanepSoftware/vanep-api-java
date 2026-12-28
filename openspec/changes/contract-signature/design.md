## Context

Esta change é a **fase 4** do spike "Propostas e Contratos" (V2). A motivação está no `proposal.md`, e os requisitos nos specs. As decisões de produto e de integração (S1 a S26) estão no **Spike — Assinatura de Contratos**, seção "Integração com a Autentique (fase 4)", e este documento registra como elas são construídas.

O que existe hoje e importa aqui:

- **Contrato gerado (fase 3):** nasce `AWAITING_SIGNATURES` no aceite, com `contract_document` `PENDING`. O job `GENERATE_CONTRACT_PDF` o leva a `READY` e publica `ContractDocumentEvent.Ready(contractToken, recoveredFromFailure, late)` depois do commit.
- **Transição para `SIGNED`:** `ContractService.changeStatus` exige o documento `READY` (`ensureDocumentReady`), trava o vínculo e os dependentes e confere a colisão de horário (`ensureSlotsFree`, 409 `contract.item.slot_conflict`). Hoje só o `PATCH` do admin chega aqui. `AWAITING_SIGNATURES → SIGNED | CANCELLED`, pela `ContractTransitionPolicy`.
- **Vínculo:** a `LinkStatusPolicy` dá `PENDING` com contrato `AWAITING_SIGNATURES` e `ACTIVE` com `SIGNED`.
- **Fila de jobs (VAN-106/107):**
  - `JobService.enqueue` é `Propagation.MANDATORY`: o job entra no commit de quem o pede;
  - o worker roda cada handler num `TransactionTemplate`;
  - falha transitória volta à fila com backoff, e a permanente (`PermanentJobFailureException`) vai para `failed_jobs`;
  - `JobEvent.GaveUp` avisa quando a fila desiste;
  - cada `JobType` declara tentativas, backoff e calendário de replay.
- **Varredura de prazos:** `ExpirySweepService`, `@Scheduled` com `vanep.expiry-sweep.interval` e `batch-size`, ligada por `vanep.expiry-sweep.enabled`. Hoje expira propostas e solicitações.
- **Mídia:** `MediaSlot.CONTRACT_PDF` (`Kind.PDF`, privado); `MediaFileService.store(slot, ownerToken, bytes, nome)`; limpeza do objeto no rollback (`MediaStoredEvent`).
- **Avisos:** `NotificationEventListener` (`BEFORE_COMMIT`) enfileira push (`SEND_PUSH`) e e-mail (`SEND_EMAIL`). Título e texto vêm de `notification.<tipo>.title|body`.
- **Segurança:** cadeias `SecurityFilterChain` ordenadas; as públicas (convite da família, `/api/auth/**`) ficam antes da cadeia `/api/**` e sem resource server. `@sec.isContractParty(#token, authentication)` já existe.
- **Erros:** `ApiProblemException` com `code` igual à chave da mensagem (regra 57, VAN-89).
- **Cliente HTTP de terceiro:** `PlacesClient` sobre um `RestClient` configurado em `PlacesRestClientConfig`, com URL e chave do ambiente.

## Goals / Non-Goals

**Goals**

- As duas partes assinam o contrato gerado, na ordem certa, sem o admin, e o contrato chega a `SIGNED` pelo mesmo caminho de regras que já existe (documento `READY`, vaga dos dependentes).
- Um caminho só para saber o que aconteceu na Autentique: a reconciliação, chamada pelo webhook e pela varredura. Nada depende da ordem nem da entrega única dos eventos.
- O provedor é trocável: nada fora do pacote `signature` conhece GraphQL, nomes de campo nem URLs da Autentique.
- Nenhum teste chama a Autentique (regra 50); o QA da regra 55 usa o sandbox real.

**Non-Goals**

- Ativação na data de início e retirada dos concorrentes (fase 5).
- Arrependimento, rescisão, aditivo, renovação (fase 8).
- Lembretes e "prazo acabando" (fase 10).
- Assinatura com certificado ICP-Brasil (`qualified`): inviável para famílias (S3).
- Conta de produção da Autentique e storage externo (S8, S26, VAN-98).

## Decisions

### D1 — Gateway pelo que a Vanep precisa (S1)

```java
public interface ContractSignatureGateway {
  SignatureEnvelope create(SignatureRequest request);              // PDF + 2 signatários em ordem
  List<SignatureEnvelope> findByReference(String reference);       // documentos já criados para o contrato
  String createSignUrl(String providerDocumentId, String signatureId); // link de quem ainda não tem
  SignatureEnvelopeState find(String providerDocumentId);          // estado atual
  void cancel(String providerDocumentId);                          // documento pendente
  byte[] download(String providerDocumentId, SignedFileKind kind); // SIGNED_PDF | PADES
}
```

- `SignatureRequest`: `reference` (o token do contrato), nome do documento, mensagem, bytes do PDF, signatários em ordem (`Signer(email, name, cpf)`) e `deadlineAt`.
- `SignatureEnvelope`: `providerDocumentId`, `sandbox`, se ainda pode ser assinado, e por signatário, em ordem, o `email`, o `signatureId` e o `signUrl`, nulo enquanto o link não foi gerado.
- `SignatureEnvelopeState`: por signatário, `signedAt` e `rejectedAt` (anuláveis); `finished` quando todos assinaram; `deleted` quando o documento não existe mais.

Os records ficam no pacote `signature` e não citam a Autentique. A implementação `AutentiqueSignatureGateway` é o único lugar com GraphQL, multipart e nomes de campo do provedor.

**Rejeitado: métodos espelhando a API da Autentique** (`createDocumentMutation`, `documentQuery`). Prenderiam o resto do código ao provedor, contra o "trocar de provedor é trocar um adaptador" do spike.

### D2 — Adaptador da Autentique: `RestClient` + multipart, sem biblioteca GraphQL

O `createDocument` segue o padrão multipart do GraphQL:
- a parte `operations` leva a mutation e as variáveis, com `file: null`;
- a parte `map` diz `{"0": ["variables.file"]}`;
- a parte `0` leva o PDF.

As consultas e o cancelamento são POST JSON comuns. Um `AutentiqueRestClientConfig` monta o `RestClient` com `AUTENTIQUE_API_URL` e o cabeçalho `Authorization: Bearer <AUTENTIQUE_API_TOKEN>`, como o `PlacesRestClientConfig`.

O documento é criado com:

| Campo | Valor | Decisão |
|---|---|---|
| `sandbox` | `AUTENTIQUE_SANDBOX` | S7 |
| `document.name` | `Contrato nº <token do contrato> — <responsável> e <motorista>`, o mesmo número impresso no PDF | D4 |
| `document.message` | texto fixo em pt-BR, do arquivo de mensagens | — |
| `document.sortable` | `true` | S4 |
| `document.refusable` | `false` | S19 |
| `document.deadline_at` | envio + 2 × `VANEP_SIGNATURE_DEADLINE` (trava de segurança) | S20 |
| `document.scrolling_required` | `AUTENTIQUE_SCROLLING_REQUIRED` | S6 |
| `document.qualified` | `false` | S3 |
| `signers[i]` | `{ email, action: SIGN }`, responsável e depois motorista; sem `phone` e sem `delivery_method` de SMS ou WhatsApp | S5 |
| `signers[i].configs.cpf` | o CPF da foto dos termos, só com `AUTENTIQUE_REQUIRE_CPF` | S6 |

Os nomes exatos dos campos e da resposta são conferidos no schema (Altair) no PR 2, antes de escrever o adaptador, e os testes do adaptador fixam o JSON enviado (`MockRestServiceServer`).

**Erros:**
- 401/403 da Autentique viram falha permanente com código `AUTH_FAILED`: a chave está errada e tentar de novo não resolve;
- 429 e 5xx viram falha transitória (`UNAVAILABLE`), que volta à fila;
- um erro GraphQL no corpo (`errors` com 200) é permanente (`REJECTED`), salvo os de limite de requisições e o `Internal server error`, que a Autentique manda com HTTP 200 e são passageiros (`UNAVAILABLE`);
- o adaptador preserva `extensions` (incluindo o mapa `validation` com campos e regras rejeitados) na mensagem da exceção, para diagnóstico em `failed_jobs` e log sem precisar de debug;
- quando `extensions.validation` aponta erro em `signers.<idx>.email` (por exemplo, `format_is_invalid` em e-mails com `+`, que a Autentique rejeita), o adaptador classifica a falha permanente como `INVALID_SIGNER_EMAIL` e carrega os índices rejeitados (`invalidSignerIndexes`, mantendo o gateway neutro de provedor e de papéis); o domínio de contratos traduz `{0}` → `INVALID_CLIENT_EMAIL`, `{1}` → `INVALID_DRIVER_EMAIL` e ambos/vazio → `INVALID_SIGNER_EMAIL`;
- `document_not_found` volta como um resultado próprio, "não existe", separado de erro e de "fora do ar" (D10).

**Rejeitado: cliente GraphQL (Spring GraphQL client, Apollo).** Três operações não pagam uma dependência, e o upload multipart não é padrão nesses clientes.

### D3 — Sandbox e conta por ambiente (S7, S8)

`AUTENTIQUE_SANDBOX` (padrão `true` no `application.properties`) vai em todo `createDocument` e fica gravado no documento (`contract_document.signature_sandbox`).

O `application-prod.properties` fixa `false`. Um `AutentiqueConfigGuard` derruba a subida com o profile `prod` ativo e o sandbox ligado, ou com o token vazio enquanto a assinatura está habilitada.

Por agora há uma conta só, a gratuita, para o desenvolvimento local (S8). A conta de produção entra com o Profissional Anual (S25), e só muda o `.env` de produção.

**Liga-desliga da assinatura: `VANEP_SIGNATURE_ENABLED`** (padrão `false`). Produção não tem conta da Autentique ainda, e esta change não pode deixar contratos presos lá.

**O interruptor controla só o envio de contratos novos** (decidido em 04/12/2026, na revisão da implementação). O que já foi enviado segue até o fim pelas regras normais, mesmo depois de a assinatura ser desligada: link, recusa, prazos, consulta de reserva, webhook e bloqueio do `PATCH` para `SIGNED`. Se o motivo de desligar for grave (um problema jurídico, por exemplo), o admin cancela os pendentes de forma explícita.

Com `false`:
- nenhum envio novo é enfileirado, nem pelo documento pronto nem pelo `retry` do admin;
- para um contrato cujo **envio nunca foi pedido**, vale a fase 3: a rota do link e a recusa respondem 409 `contract.signature.disabled`, o `PATCH` do admin para `SIGNED` continua liberado e o cancelamento do admin não grava desfecho nem avisa ninguém;
- para um contrato **enviado** antes (`signature_sent_at` preenchido), tudo continua como com `true`;
- para um contrato com o **envio pedido, mas não concluído** quando a assinatura foi desligada, só resta o cancelamento pelo admin. O documento pode já existir na Autentique, então o `PATCH` para `SIGNED` responde 409 `contract.signature.required`; o link e a recusa respondem 409 `contract.signature.disabled`. Teste: `SigningDisabledTest.aContractWhoseSendingNeverFinishedIsOnlyCancelled`;
- a varredura roda nos dois casos: a consulta só acha contratos enviados, então, sem nenhum, ela é uma consulta leve num índice parcial a cada rodada.

**Rejeitado: desligar congela tudo.** Os contratos enviados ficariam sem prazo e sem recusa, abertos para sempre, e o admin poderia marcar `SIGNED` com o documento ainda aberto na Autentique.

Com `true`, vale tudo desta change. O dev local e o QA ligam; produção liga quando tiver a conta, o Profissional e a VAN-98.

O guard exige o token com a assinatura ligada, e o segredo do webhook (`AUTENTIQUE_WEBHOOK_SECRETS`) só no profile `prod` (D6).

### D4 — Envio por job, a partir do documento pronto (S10)

Um `ContractSignatureDispatchListener` ouve `ContractDocumentEvent.Ready` com `@TransactionalEventListener(BEFORE_COMMIT)`, na mesma transação do `markReady`. Ele enfileira `SEND_CONTRACT_FOR_SIGNATURE` com `{contractToken}`, e só se o contrato ainda está `AWAITING_SIGNATURES` e o documento ainda não foi enviado. Assim, não existe documento pronto sem pedido de envio (padrão outbox, como na fase 3).

**O handler:**
1. Trava o documento.
2. Sai sem fazer nada se o documento já foi enviado (`signature_provider_document_id` preenchido) ou se o contrato não está mais `AWAITING_SIGNATURES`.
3. Lê o PDF do slot `CONTRACT_PDF` e monta o `SignatureRequest`. O nome e o CPF vêm da foto dos termos; os e-mails vêm da conta das duas partes na hora do envio (S5), porque a foto não guarda o e-mail do motorista.
4. Procura na Autentique um documento já criado para este contrato e só chama `gateway.create` se não houver nenhum (regras abaixo).
5. Grava, por escrita condicional (`where signature_provider_document_id is null`):
   - `signature_provider`, `signature_provider_document_id`, `signature_sandbox`;
   - os ids e os links das duas assinaturas;
   - `signature_sent_at`.

**De onde vem o link:** o `create` não devolve link para quem assina por e-mail (D13). Antes de gravar, o handler chama `gateway.createSignUrl` (`createLinkToSignature` na Autentique) para cada signatário sem link, no documento recém-criado ou no reaproveitado. Se essa chamada falhar, a nova tentativa acha o documento pela busca abaixo e gera só os links que faltam. A Autentique também gera link para quem já assinou, então os dois links são sempre gravados.

**Nunca dois documentos para o mesmo contrato.** Se a resposta do `create` se perder (timeout, ou o worker morrer antes do commit), o documento existe na Autentique e a Vanep não sabe. A Autentique já mandou o link por e-mail, então a família poderia assinar um documento que a API ignora. A Autentique não documenta chave de idempotência, id externo nem busca por nome. Por isso, antes de todo `create`, o handler chama `gateway.findByReference(contractToken)`, que lista os documentos e compara o token completo no nome:

| O que a busca achou | O que o handler faz |
|---|---|
| Nenhum documento | Cria |
| Um documento que confere em tudo | Usa esse: grava os ids e os links dele e enfileira `RECONCILE_CONTRACT_SIGNATURE`, porque alguém pode já ter assinado |
| Um documento que não confere, ou mais de um | Não cria nem escolhe: falha permanente, com log `ERROR contract_signature_duplicate_found`, para alguém olhar no painel da Autentique |
| A listagem falhou ou veio incompleta | Não cria: falha transitória, e a fila tenta de novo. Com a chave recusada (401/403), a falha é permanente |

**"Confere em tudo"** é: o token completo no nome, o mesmo `sandbox` do ambiente, os dois e-mails esperados na ordem certa, e o documento ainda pode ser assinado ou já foi. Nome de pessoa ou parte do token nunca bastam. A Autentique acrescenta o dono da conta às assinaturas, sem ação (`action` nulo), quando ele não é signatário: essa linha é ignorada na conferência e na leitura das assinaturas.

**Cuidados da listagem**, todos confirmados no E3 (D13) antes de escrever o adaptador:
- documentos de sandbox só aparecem com `showSandbox` ou `onlySandbox`;
- a busca pede a ordem `created_at` do mais novo para o mais antigo, 60 por página, e lê as páginas até passar do horário em que o PDF do contrato ficou pronto, com 1 h de folga. Antes disso não pode existir documento deste contrato;
- a busca não usa os filtros `name` e `search`, que não são documentados: um filtro que mudasse em silêncio faria a API criar um segundo documento;
- a primeira nova tentativa espera 30 s, e o documento novo leva até 4 s para aparecer na lista.

**Rejeitado:** criar de novo e deixar o primeiro órfão até vencer. O e-mail da Autentique leva o signatário ao documento órfão.

**`JobType.SEND_CONTRACT_FOR_SIGNATURE`:**
- 5 tentativas na fila (backoff de 30 s até 2 min), o que respeita o limite de 10 requisições por minuto do plano gratuito;
- depois, replay em 15 min, 1 h e 6 h;
- quando a fila desiste (`JobEvent.GaveUp`), o listener grava `signature_send_failed_at` e `signature_send_failure_code` no documento (via savepoint JDBC na mesma transação do `failed_jobs`, com `UPDATE` condicional por `signature_provider_document_id is null` e `signature_send_job_token`), e o log `ERROR contract_signature_send_failed` registra contrato, código, permanência e motivo. O contrato continua `AWAITING_SIGNATURES`, e `signature.status` passa a `SEND_FAILED` para tirar o app do estado "Preparando";
- o prazo da família só começa no envio (S20), então ela não perde tempo por falha nossa;
- o admin cancela pelo `PATCH`, ou reenfileira pelo `POST /api/contracts/{token}/signature/retry` (D12), que limpa as colunas de falha; um replay automático bem-sucedido (`markSent`) também as limpa.

### D5 — Link no app e volta ao app (S2, S17, S18)

`GET /api/contracts/{token}/signature-link`, só com `@sec.isContractParty`, devolve `{ url, deadlineAt }` só para a parte da vez:
- o **responsável**, enquanto `signature_client_signed_at` é nulo;
- o **motorista**, depois que o responsável assinou e enquanto ele não assinou.

**Só as partes, nunca o admin** (decidido em 04/12/2026). O link sozinho não assina, porque a Autentique pede o código do e-mail ou a senha de quem assina, mas o suporte não repassa link de assinatura (S5): se a regra é "assinatura só pelo app ou pelo e-mail do serviço de assinatura", um link no WhatsApp é suspeito por definição. Para quem não consegue assinar, o caminho futuro é um "Reenviar e-mail de assinatura" no painel, pedido à Autentique; o link nunca passa pelo suporte.

**Erros (todos com `code`):**
- 403, quando o contrato não existe ou quem chama não é parte (`@PreAuthorize("@sec.isContractParty(...)")` roda antes do service, evitando enumeração de tokens);
- 409 `contract.signature.not_awaiting`, quando o contrato não está `AWAITING_SIGNATURES`;
- 409 `contract.signature.not_sent`, quando o documento ainda não foi enviado, `contract.signature.send_failed`, quando o envio falhou, ou `contract.signature.disabled`, se a assinatura está desligada (D3);
- 409 `contract.signature.not_your_turn`;
- 409 `contract.signature.already_signed`, quando as duas partes já assinaram e o contrato está finalizando (`FINISHING`, D12).

O app abre o `url` no navegador do sistema (Custom Tabs, `SFSafariViewController`). Não há redirecionamento de volta: ao voltar, o app lê o `GET /api/contracts/{token}` e mostra "Confirmando sua assinatura" até o bloco `signature` mudar. Nunca chama a Autentique.

O link é o `short_link` gerado no envio por `createSignUrl` (`createLinkToSignature`, D4/E3) e guardado em `contract_document`. Ler o link de novo na Autentique custaria uma consulta por abertura.

### D6 — Webhook: autenticar, gravar uma vez, enfileirar (S11, S12)

`POST /api/webhooks/autentique` tem uma `SecurityFilterChain` própria, pública, sem CSRF e sem resource server, ordenada antes da `/api/**` (regra 20, como o convite da família). O `AutentiqueWebhookController` é fino (regra 7) e delega ao `SignatureWebhookService`, que:

1. **Confere o HMAC** SHA-256 do corpo cru com cada segredo de `AUTENTIQUE_WEBHOOK_SECRETS` (lista separada por vírgula, um por endpoint cadastrado; vale se bater com qualquer um), comparado em tempo constante (`MessageDigest.isEqual`) com `x-autentique-signature`. Sem cabeçalho ou com HMAC errado: 401, sem gravar nada.

   **Sem segredo configurado, o webhook é aceito sem assinatura** (decidido em 03/12/2026). A tela de cadastro de endpoint da Autentique marca "Authentication" como recurso do plano Pro, então o plano gratuito pode mandar os webhooks sem o cabeçalho. Isso só é permitido fora de produção: com o profile `prod` e o segredo vazio, o webhook responde 401, e o guard derruba a subida se a assinatura estiver ligada (D3).

   O risco é pequeno porque o webhook não traz nada em que a API confie (D7): ele só dispara a reconciliação, que lê o estado do documento na Autentique com a nossa chave. Um webhook falso custa no máximo uma consulta (R$ 0,001) e não muda nenhum contrato. Com o segredo configurado, a assinatura volta a ser exigida. **Respondido em 03/12/2026:** o plano gratuito assina os webhooks, com um segredo por endpoint, e a Autentique exige dois endpoints (abaixo). Por isso a variável é uma lista. O caso sem segredo fica como reserva para quem rodar a API sem cadastrar endpoint.
2. **Lê só o necessário:** `event.id`, `event.type`, `event.data.object`, o id do documento (`data.id` quando o objeto é `document`, `data.document` quando é `signature`) e o `sandbox` do documento, quando vier.
3. **Ignora o que não é nosso**, respondendo 200, sem gravar:
   - tipos fora dos quatro escutados;
   - sandbox diferente do configurado.
4. **Grava** `signature_webhook_event` com `insert ... on conflict (provider, event_id) do nothing`. Se a linha já existia, responde 200 e para.
5. **Enfileira** `RECONCILE_CONTRACT_SIGNATURE` com `{providerDocumentId}` na mesma transação e responde 200.

O payload inteiro **não** é guardado: ele traz CPF, IP e geolocalização de quem assina (S24). A tabela guarda `provider`, `event_id`, `event_type`, `provider_document_id`, `received_at` e `processed_at`.

**Dois endpoints no painel, com a mesma URL:** a Autentique não deixa um endpoint misturar eventos de assinatura e de documento. Um fica com `signature.accepted`, `signature.rejected` e `signature.delivery_failed`; o outro, com `document.finished`. Para a API é uma rota só, e o `event.id` único cobre o resto. Cada endpoint tem o seu segredo de HMAC; os dois vão em `AUTENTIQUE_WEBHOOK_SECRETS`.

**Eventos escutados no painel (S12):** `signature.accepted`, `signature.rejected`, `document.finished` e `signature.delivery_failed`. Os três primeiros só disparam a reconciliação. O `delivery_failed` também loga `WARN contract_signature_delivery_failed`, e o job da reconciliação grava `signature_delivery_failed_at` no documento. A rota não escreve no documento, porque uma reconciliação em andamento o mantém travado enquanto consulta a Autentique. O app é o canal principal, e não há ação de produto nesta fase.

**Rejeitado: processar o payload direto na requisição.** A Autentique pede 2xx rápido, e um evento fora de ordem obrigaria a juntar estado de vários payloads. A reconciliação lê o estado inteiro de uma vez.

### D7 — Reconciliação: um caminho só (S13, S14, S15, S16)

`ContractSignatureReconciler.reconcile(providerDocumentId)`, chamado pelo job e pela varredura (D9).

**A trava só dura a gravação** (decidido em 04/12/2026, na revisão da implementação). A Autentique é consultada sem nenhuma trava; cada gravação acontece numa transação curta e própria (`REQUIRES_NEW`), que trava o documento, confere o estado de novo e grava. Antes, a trava do `contract_document` durava as chamadas à Autentique, até 30 s cada, e a recusa, o cancelamento e a exclusão do admin esperavam atrás dela sem limite. As escritas já eram condicionais, então a trava longa não protegia nada a mais.
- As transações são próprias porque cada gravação ocorre isolada do I/O com a Autentique; além disso, handlers de I/O externo (`ReconcileContractSignatureJobHandler`, `CancelSignatureDocumentJobHandler`) optam por não abrir transação externa no `JobWorker` (`JobHandler.transactional() == false`), evitando prender duas conexões do pool Hikari ou segurar conexão ociosa durante chamadas HTTP. Pelo mesmo motivo, a marca do `delivery_failed` (D6) também grava na sua transação curta.
- **Rejeitado: `lock_timeout` nas rotas que esperam.** Só trocaria a espera por um 503 depois de alguns segundos; a causa, uma trava presa durante uma chamada de rede, continuaria.
- **O envio (D4) continua com a trava longa:** ali ela impede dois documentos para o mesmo contrato, e a espera é desejada (um cancelamento durante o envio precisa saber qual documento bloquear). Isso acontece uma vez por contrato.

Os passos:

1. Lê o documento e o contrato, sem trava. Se o documento não existir (órfão do D4, ou de outro ambiente) ou o contrato não estiver `AWAITING_SIGNATURES`, só marca os eventos processados, sem consultar a Autentique: assinatura tardia de contrato cancelado não muda nada e é logada (`INFO`).
2. Chama `gateway.find`, sem trava.
3. **Primeira transação curta:** trava o documento, marca os eventos processados e confere de novo o contrato. Então:
4. Grava `signature_client_signed_at` e `signature_driver_signed_at` que ainda estejam nulos (escrita condicional `where ... is null`). Quando o do responsável é gravado agora, publica `ContractSignatureEvent.ClientSigned` (aviso ao motorista, D11).
5. Se algum signatário recusou na Autentique, o que só aconteceria se o `refusable` fosse ligado no painel, trata como recusa sem motivo da lista: `cancel_reason = CLIENT_REFUSED | DRIVER_REFUSED`, `refusal_reason = OTHER`.
6. Se o documento terminou (`finished`) e a última assinatura tem menos de 1 min, enfileira um job para esse momento e para aqui. A primeira transação termina; as assinaturas já ficam gravadas, e o contrato aparece como `FINISHING` (D12).
7. Se já passou 1 min: baixa o `SIGNED_PDF` e o `PADES`, sem trava, os dois antes de guardar qualquer um.
8. **Segunda transação curta:** trava o documento e confere que o contrato ainda está `AWAITING_SIGNATURES` e sem `signature_finished_at` (outra reconciliação pode ter terminado enquanto os arquivos baixavam). Então:
   1. grava os arquivos nos slots `CONTRACT_SIGNED_PDF` e `CONTRACT_PADES_PDF`;
   2. grava `signature_finished_at`;
   3. chama `ContractService.markSignedBySignature(contract)`, a mesma `changeStatus(SIGNED)` sem a recusa do admin (D10);
   4. se a resposta for `SLOT_TAKEN`, cancela o contrato com `cancel_reason = SLOT_TAKEN` (S15), na mesma transação. Os arquivos assinados ficam gravados como registro;
   5. publica `ContractSignatureEvent.Signed` ou `Cancelled`.

Um download que falha não desfaz nada: as assinaturas já foram gravadas na primeira transação, e o job tenta de novo.

**Por que esperar 1 min:** a API da Autentique não diz quando os arquivos finais já trazem a última assinatura, e um arquivo incompleto guardado não teria volta. No teste real de 04/12/2026, eles já estavam completos segundos depois, mas uma amostra não prova que é sempre assim. As assinaturas são gravadas na hora; só o `SIGNED` leva cerca de 1 min.

**Arquivo final que não baixa:** o contrato continua `AWAITING_SIGNATURES` (`FINISHING` no bloco `signature`), porque um contrato assinado sem os arquivos guardados não teria prova. A varredura tenta de novo (D9). Quando as tentativas de um job de reconciliação ou de cancelamento no provedor acabam, o log `ERROR` avisa quem opera.

**Idempotência:**
- cada escrita é condicional;
- a transição de status só anda de `AWAITING_SIGNATURES`;
- rodar duas vezes não muda nada nem baixa os arquivos de novo: com o contrato fechado, nem consulta a Autentique;
- duas reconciliações ao mesmo tempo podem baixar os arquivos as duas, mas só a primeira que travar guarda e assina; a outra vê o contrato terminado e descarta o que baixou.

**`JobType.RECONCILE_CONTRACT_SIGNATURE`:**
- 5 tentativas (backoff de 10 s até 2 min);
- replay em 15 min, 1 h e 6 h;
- a consulta custa R$ 0,001.

**Arquivos (S16):** dois slots novos, `CONTRACT_SIGNED_PDF` (`contract/signed`) e `CONTRACT_PADES_PDF` (`contract/pades`), `Kind.PDF`, privados. O `SIGNED_PDF` vem do `assinado.pdf`. O `PADES` vem do `certificado.pdf`, que é o arquivo com a assinatura digital embutida: o `pades.pdf` dá 404 neste tipo de documento (D13).

**Quem abre o contrato assinado** (decidido em 04/12/2026): `GET /api/contracts/{token}/document/signed`, com a mesma regra do PDF de hoje (`show_contract` ou `@sec.isContractParty`), serve o `CONTRACT_SIGNED_PDF` pelo `MediaResponder`. É o arquivo que o app mostra em "Contrato assinado (PDF)", com as duas assinaturas e o registro de autenticidade.
- **Versão:** o bloco `signature` traz `signedPdfSha256`, nulo enquanto não há arquivo assinado. O app o manda em `?v=` e o usa como chave do cache, como faz com o `pdfSha256`.
- **Sem arquivo assinado:** 409 `contract.signature.not_signed`. Um contrato cancelado que tem o arquivo assinado continua servindo o PDF, inclusive em `SLOT_TAKEN` (mudou na VAN-158, ver `proposals-contracts-redesign`).
- **O contrato original** continua em `GET /api/contracts/{token}/document`, sem mudança.
- **O `PADES` não tem rota:** fica guardado como prova técnica, para a Vanep usar numa disputa.

**Rejeitado: confiar no payload do webhook.** Teria de tratar ordem trocada e eventos repetidos com regras por tipo. Ler o estado custa um centavo e elimina essa classe de erro.

### D8 — Recusa (S19, S21)

`POST /api/contracts/{token}/refuse` com `ContractRefusalRequestDTO(@NotNull ContractRefusalReason reason, @Size(max = 280) String note)`, autorizado por `@sec.isContractParty`.

| Quem | Motivos aceitos |
|---|---|
| Responsável | `FOUND_ANOTHER_TRANSPORT`, `NO_LONGER_NEEDED`, `DISAGREE_WITH_TERMS`, `WRONG_CONTRACT_DATA`, `OTHER` |
| Motorista | `NO_SEATS`, `CANNOT_SERVE_ROUTE`, `WRONG_CONTRACT_DATA`, `OTHER` |

**Regras e erros:**
- **Motivo do outro papel:** 422 `contract.refusal.reason_not_allowed`.
- **"Outro" sem texto:** 422 `contract.refusal.note_required`. Com outro motivo, o texto é ignorado.
- **Contrato que não está `AWAITING_SIGNATURES`:** 409 `contract.signature.not_awaiting`.
- **Quem já assinou não recusa:** 409 `contract.refusal.already_signed`.
- **O motorista recusa a qualquer momento antes de assinar,** mesmo antes do responsável.
- **O responsável recusa até assinar.**

**Consulta a Autentique antes.** Se o contrato já foi enviado, a API reconcilia (D7) antes de recusar, porque o aviso de uma assinatura pode estar atrasado:
- quem está recusando já assinou: 409 `contract.refusal.already_signed`;
- as duas partes já assinaram: a recusa responde 409 `contract.refusal.already_signed`, e o contrato vira `SIGNED` em até 1 min (D7);
- a Autentique não respondeu: 503 `contract.signature.provider_unavailable`, nada muda, e o app pede para tentar de novo.

**Envio sem resposta:** se o envio foi pedido e a Vanep ainda não sabe o id do documento, a API procura pelo token do contrato (`findByReference`, D4). Se as duas partes já assinaram um documento achado, a recusa responde o mesmo 409, e o reenvio adota esse documento. Se ninguém terminou de assinar, a recusa segue. O cancelamento do admin (D10) faz a mesma consulta.

A reconciliação roda fora da transação da recusa, em transações curtas próprias (D7): assim, a recusa negada não desfaz uma assinatura que acabou de ser gravada.

**Efeito, numa transação:**
- trava o documento (`lockByContractToken`);
- reconfere o estado pós-trava (`signature_*_signed_at` da parte e contrato ainda em `AWAITING_SIGNATURES`), rejeitando com 409 se uma assinatura ou fechamento chegou nesse intervalo;
- grava `cancel_reason = CLIENT_REFUSED | DRIVER_REFUSED`, `refusal_reason`, `refusal_note` e `cancelled_at`;
- `changeStatus(CANCELLED)`;
- se o documento foi enviado (e ainda não foi concluído), enfileira `CANCEL_SIGNATURE_DOCUMENT`;
- publica `ContractSignatureEvent.Cancelled`.

A solicitação continua `CONVERTED`, e uma nova negociação começa com uma nova solicitação (S21).

**Quem vê o quê no bloco `signature`:**
- `refusalReason` sai para as duas partes e para o admin;
- `refusalNote` sai só para quem tem `show_contract`, que é o admin.

O rótulo de cada motivo vem do `MessageSource` (`contract.refusal.reason.<MOTIVO>`, regra 46); a API devolve o enum e o app traduz.

**`JobType.CANCEL_SIGNATURE_DOCUMENT`:** chama `gateway.cancel`, com 5 tentativas e replay em 15 min e 1 h.
- **Cancelar é bloquear a assinatura:** o adaptador muda o `deadline_at` do documento para o horário atual (`updateDocument`), no formato `2026-12-04T04:11:53.000Z`; sem os milésimos, a Autentique recusa a data. O `deleteDocument` não serve: segundo a documentação da Autentique, ele não bloqueia o documento, e a família ainda poderia assinar pelo e-mail.
- **Envio sem resposta:** se o envio foi pedido e a Vanep não sabe o id do documento, a resposta do `create` pode ter se perdido. O job espera 30 s, procura pelo token do contrato (`findByReference`, D4) e bloqueia todos os documentos que achar. Sem isso, a família poderia assinar pelo e-mail um documento de um contrato cancelado.
- **Documento já concluído:** não há o que bloquear, e conta como sucesso.
- **Assinatura que chegou antes do bloqueio:** cai no passo 2 do D7 e não muda o contrato cancelado.
- **Documento já excluído no provedor:** conta como sucesso.

### D9 — Prazo de 48 h e consulta de reserva na varredura (S13, S20)

**Agendamento próprio** (decidido em 04/12/2026, na revisão da implementação): o `SignatureSweepScheduler` chama `SignatureSweepService.sweepAwaiting(now, limit)` a cada `VANEP_SIGNATURE_SWEEP_INTERVAL` (padrão `PT1M`), com o mesmo interruptor da varredura de expiração (`vanep.expiry-sweep.enabled`), para rodar na mesma instância só. O `ExpirySweepService` volta a cuidar só de propostas e solicitações.
- **Por quê:** manter a varredura de assinatura separada da expiração de propostas e solicitações evita qualquer interferência entre agendamentos.
- **Pool do agendador de 2 para 4 threads:** cada tarefa `@Scheduled` (`JobWorker`, `FailedJobReplayer`, `ExpirySweepService` e `SignatureSweepScheduler`) tem thread dedicada quando todas rodam no mesmo processo.
- **Custo:** uma consulta por minuto num índice parcial (`contract_document_awaiting_signature_idx`); sem contrato enviado, ela não acha nada e não chama a Autentique.
- **Execução assíncrona via fila:** a varredura não chama a Autentique na thread do agendador — ela grava `signature_last_reconciled_at = now` e enfileira `RECONCILE_CONTRACT_SIGNATURE` (com `expireIfOverdue = true` para os vencidos) na mesma transação. O freio contra duplicatas usa a própria `signature_last_reconciled_at`: um contrato vencido só entra de novo na varredura se ainda não foi reconciliado depois do seu prazo (ou após `VANEP_SIGNATURE_RECONCILE_AFTER` como rede de segurança), deixando retries com backoff e `failed_jobs`/replay por conta da fila.

`sweepAwaiting` busca os contratos `AWAITING_SIGNATURES` enviados que venceram (ainda não reconciliados após o prazo) ou que estão há muito tempo sem notícia. A última notícia é o maior entre `signature_sent_at`, as assinaturas e `signature_last_reconciled_at`.

**Limite próprio:** cada contrato custa uma consulta à Autentique, que aceita 10 por minuto no plano gratuito. Por isso a chamada não usa o `batch-size` da varredura (200), e sim `VANEP_SIGNATURE_SWEEP_LIMIT` (padrão 5):
- o limite vale para a soma dos vencidos e dos sem notícia;
- a notícia mais antiga vai primeiro, e o que sobrar fica para a rodada seguinte;
- `signature_last_reconciled_at = now` é gravado na mesma transação do enfileiramento; falhas de rede contra a Autentique são tratadas pelo backoff e `failed_jobs` do job, sem martelar o provedor todo minuto.

**Prazo vencido:** enfileira `RECONCILE_CONTRACT_SIGNATURE` com `expireIfOverdue = true` para os contratos `AWAITING_SIGNATURES` cujo prazo da parte da vez passou:
- o responsável conta de `signature_sent_at + VANEP_SIGNATURE_DEADLINE`, enquanto não assinou;
- o motorista conta de `signature_client_signed_at + VANEP_SIGNATURE_DEADLINE`, enquanto não assinou.

No job, a reconciliação roda primeiro: uma assinatura que chegou sem webhook nunca é cancelada por prazo. Se o documento não sumiu na Autentique e, após reconciliar, o contrato continuar `AWAITING_SIGNATURES` e vencido, o job cancela com `cancel_reason = SIGNATURE_EXPIRED`, enfileira o cancelamento no provedor e avisa. Se a Autentique não responder, o job falha e segue o backoff exponencial + replay da fila sem cancelar o contrato.

**Sem notícia:** enfileira `RECONCILE_CONTRACT_SIGNATURE` para os contratos dentro do prazo cuja última notícia tem mais de `VANEP_SIGNATURE_RECONCILE_AFTER`. Isso dá no máximo uma consulta por contrato a cada 6 h.

**Para o dev local sem túnel:** com `VANEP_SIGNATURE_RECONCILE_AFTER=PT1M`, a reconciliação substitui o webhook. O QA roda nos dois modos.

**Documento apagado na Autentique:** o contrato vencido não é cancelado sozinho (D10) e deixa de ser consultado a cada rodada. A reconciliação grava `signature_document_missing_at`, e a próxima consulta só acontece depois de `VANEP_SIGNATURE_RECONCILE_AFTER` (6 h em produção). Se o documento voltar a aparecer, porque a chave errada foi corrigida, a marca é limpa e o prazo volta a valer (decidido em 04/12/2026).

**Contrato sem link:** o contrato que ainda não foi enviado (D4) não tem prazo correndo nem consulta de reserva.

**Rejeitado: `deadline_at` da Autentique como prazo de verdade.** Ele é um só por documento, e o prazo do motorista depende de quando o responsável assinou. O `deadline_at` fica como trava de segurança (2 × 48 h depois do envio).

### D10 — Admin e a transição para `SIGNED` (S22)

- **`PATCH /api/contracts/{token}` com `status: SIGNED`** passa a responder 409 `contract.signature.required` quando o contrato tem documento e a assinatura está ligada (`VANEP_SIGNATURE_ENABLED=true`), ou quando o envio daquele contrato já foi pedido, antes de qualquer outra conferência. A criação direta de contrato pelo admin foi removida na `V89`; eventuais contratos legados sem documento mantêm o comportamento defensivo, e com a assinatura desligada um contrato cujo envio nunca foi pedido também (D3).
- **Transição interna:** `ContractService.markSignedBySignature(ContractModel)` é pública em Java, porque a reconciliação fica em outro pacote, mas nenhum controller a chama. Ela segue as regras da `changeStatus(SIGNED)`: documento `READY`, vaga dos dependentes, recálculo do vínculo. A vaga é conferida antes de qualquer escrita, e o resultado volta como valor, `SIGNED` ou `SLOT_TAKEN`, em vez de exceção: não há escrita para desfazer nem savepoint.
- **Cancelamento pelo admin (`CANCELLED`)** continua liberado. Em contrato com documento, grava `cancel_reason = ADMIN_CANCELLED`, enfileira `CANCEL_SIGNATURE_DOCUMENT` se o documento foi enviado e avisa as partes (D11).
- **Exclusão pelo admin (`DELETE`):** um contrato `AWAITING_SIGNATURES` cujo envio já foi pedido responde 409 `contract.signature.cancel_first`. O admin cancela primeiro, o que consulta a Autentique, bloqueia o documento e avisa as partes, e depois exclui. Excluir direto deixaria o documento aberto, e só bloqueá-lo impediria a assinatura de um contrato restaurado. Vale também com a assinatura desligada. A conferência trava o documento, para não correr com um envio em andamento. Nos outros casos, a exclusão não muda (decidido em 04/12/2026).
- **Documento que não existe mais na Autentique:** o admin pode cancelar o contrato, porque não há assinatura a consultar, e o log `WARN contract_signature_document_missing` registra. É a mesma regra no sandbox e em produção. Só o admin: a varredura não cancela sozinha e a recusa pelo app responde 503, porque uma chave de outra conta faria todos os documentos parecerem apagados. Padrão escolhido em 04/12/2026; pode mudar.
  Com o documento enviado, a API também reconcilia antes, como na recusa (D8). Se as duas partes já assinaram, o `PATCH` responde 409 `contract.signature.already_signed`, sem cancelar, e o contrato vira `SIGNED` em até 1 min (D7). Se a Autentique não responder, 503 `contract.signature.provider_unavailable` e nada muda.
- **`POST /api/contracts/{token}/signature/retry`**, com `update_contract`, envia um contrato `AWAITING_SIGNATURES` com documento `READY` e ainda não enviado. Vale para dois casos:
  - **o envio falhou:** reenfileira o job pelo `FailedJobService.replayNow` da fase 3;
  - **o contrato nunca foi enviado**, porque o PDF ficou pronto com a assinatura desligada: enfileira um envio novo, como o `replayOrEnqueue` do documento. Ligar a assinatura **não** envia contratos antigos sozinha: o admin escolhe cada um, e manda assinar ou cancela (decidido em 04/12/2026).

  O token do último job de envio fica em `signature_send_job_token`, gravado por quem enfileira. É por ele que a rota acha a falha e sabe se o envio ainda está na fila. O prazo de 48 h começa no envio. Erros:
  - 409 `contract.signature.disabled`, com a assinatura desligada;
  - 409 `contract.signature.not_awaiting`;
  - 409 `contract.document.not_ready`;
  - 409 `contract.signature.already_sent`;
  - 409 `contract.signature.send_in_progress`, quando o job ainda está na fila.

### D11 — Avisos (S23)

`ContractSignatureEvent`, uma interface selada com `ClientSigned`, `Signed` e `Cancelled(reason, refusalReason)`. Os eventos são ouvidos no `NotificationEventListener` (`BEFORE_COMMIT`), como os da proposta.

| Evento | Quem recebe | Canal | Tipo | Título | Texto |
|---|---|---|---|---|---|
| `ClientSigned` | motorista | push | `CONTRACT_AWAITING_DRIVER_SIGNATURE` | Contrato aguardando sua assinatura | {Responsável} assinou o contrato de transporte de {alunos}. Revise e assine até {data e hora} para confirmar a vaga. |
| `Signed` | as duas partes | push e e-mail | `CONTRACT_SIGNED` | Contrato assinado | O contrato com {outra parte} foi assinado pelas duas partes. O transporte começa em {data de início}. |
| `Cancelled` | as duas partes; na recusa, só a outra parte | push e e-mail | `CONTRACT_CANCELLED` | Contrato cancelado | O contrato com {outra parte} foi cancelado. Motivo: {motivo}. |

**Como o texto é montado:**
- {alunos} são os primeiros nomes da foto, juntados como "Ana" ou "Ana e Pedro";
- {data e hora} é o prazo do motorista no fuso de São Paulo ("05/12 às 14:30");
- {motivo} vem do `MessageSource`:
  - recusa: o motivo da lista ("não há mais vaga na van");
  - prazo: "o prazo para assinar terminou";
  - vaga: "a vaga já foi preenchida por outro contrato";
  - admin: "decisão da equipe Vanep".

**Na recusa, quem recusou não recebe nada** (decidido em 04/12/2026): fez isso no app e já vê o contrato cancelado. Só a outra parte recebe, e o {outra parte} do texto é quem recusou: "O contrato com Carlos foi cancelado. Motivo: não há mais vaga na van." Antes, o texto era "cancelado: recusado por Carlos: …", com dois-pontos dobrados, e quem recusou lia o próprio nome.

**Recusa por "Outro":** "O contrato com {outra parte} foi cancelado.", sem motivo (`notification.contract_cancelled.body_without_reason`). O texto livre do "Outro" nunca entra no aviso, e "Motivo: outro motivo" não diria nada.

**Por que o motorista não recebe e-mail no `ClientSigned`:** a Autentique já manda o e-mail de assinatura a ele quando chega a vez (S5, `sortable`). Um e-mail nosso no mesmo minuto seria duplicado.

Cada tipo leva `contractToken` nos dados do push. O app ainda não navega pelo toque (VAN-100).

### D12 — Modelo de dados (`V90`)

**`contract_document` ganha** (todas anuláveis; o documento nasce na fase 3 sem elas):

| Coluna | Tipo | Quando é gravada |
|---|---|---|
| `signature_send_job_token` | `varchar(32)` | pedido de envio (listener ou admin) |
| `signature_send_failure_code` | `varchar(32)` (`INVALID_CLIENT_EMAIL`, `INVALID_DRIVER_EMAIL`, `INVALID_SIGNER_EMAIL`, `DUPLICATE_DOCUMENT`, `PROVIDER_AUTH_FAILED`, `PROVIDER_REJECTED`, `PROVIDER_UNAVAILABLE`, `UNKNOWN`) | falha de envio (`GaveUp`); limpo no retry ou no envio |
| `signature_send_failed_at` | `timestamptz` | falha de envio (`GaveUp`); limpo no retry ou no envio |
| `signature_provider` | `varchar(16)` (`AUTENTIQUE`) | envio |
| `signature_provider_document_id` | `varchar(64)` | envio |
| `signature_sandbox` | `boolean` | envio |
| `signature_client_signature_id`, `signature_driver_signature_id` | `varchar(64)` | envio |
| `signature_client_url`, `signature_driver_url` | `varchar(512)` | envio |
| `signature_sent_at` | `timestamptz` | envio |
| `signature_client_signed_at`, `signature_driver_signed_at` | `timestamptz` | reconciliação |
| `signature_finished_at` | `timestamptz` | reconciliação |
| `signed_pdf_media_id`, `pades_media_id` | `bigint` → `media_file` | reconciliação |
| `signed_pdf_sha256` | `varchar(64)` | reconciliação, junto do `signed_pdf_media_id` |
| `signature_delivery_failed_at` | `timestamptz` | reconciliação (disparada pelo webhook `delivery_failed`) |
| `signature_last_reconciled_at` | `timestamptz` | varredura |
| `signature_document_missing_at` | `timestamptz` | reconciliação, enquanto a Autentique responde que o documento não existe |
| `cancel_reason` | `varchar(24)` (`CLIENT_REFUSED`, `DRIVER_REFUSED`, `SIGNATURE_EXPIRED`, `SLOT_TAKEN`, `ADMIN_CANCELLED`) | cancelamento |
| `refusal_reason` | `varchar(32)` | recusa |
| `refusal_note` | `varchar(280)` | recusa com "Outro" |
| `cancelled_at` | `timestamptz` | cancelamento |

**`CHECK`s:**
- as colunas do envio são todas nulas ou todas preenchidas (o `signature_send_job_token` fica fora da regra);
- `signature_send_failure_code` se e só se `signature_send_failed_at`;
- `signature_send_failed_at` só enquanto `signature_sent_at` é nulo;
- `signature_driver_signed_at` só com `signature_client_signed_at`;
- `signature_finished_at` só com as duas assinaturas;
- `refusal_reason` só com `cancel_reason` de recusa;
- `refusal_note` só com `refusal_reason = 'OTHER'`;
- `cancel_reason` se e só se `cancelled_at`;
- enums por `check (... in (...))`, como a fase 3 fez com o `status`.

**Índices:**
- único parcial `(signature_provider_document_id, signature_provider) where signature_provider_document_id is not null`, que é a busca de toda reconciliação;
- parcial `(signature_sent_at) where signature_sent_at is not null and cancel_reason is null and signature_finished_at is null`, para a varredura.

A varredura filtra também pelo status do contrato no `join`.

**Nova `signature_webhook_event`:**
- colunas: `id`, `provider`, `event_id varchar(64)`, `event_type varchar(48)`, `provider_document_id varchar(64)`, `received_at`, `processed_at`;
- único `(provider, event_id)`;
- índice `(provider_document_id) where processed_at is null`;
- sem soft delete: é registro de entrega.

**No código:**
- as colunas novas ficam fora de `updatable = false`;
- elas só mudam por escritas condicionais no `ContractDocumentRepository`: `markSent`, `markClientSigned`, `markDriverSigned`, `markFinished`, `markCancelled`, `markReconciled`, `markDeliveryFailed`, cada uma com o `where` do estado de origem e devolvendo as linhas mudadas.

**O resto da resposta e do mapeamento:**
- **O motivo da recusa fica no documento, não no contrato.** Recusa, prazo e vaga tomada são desfechos da assinatura, e só o contrato gerado tem documento. O `cancel_reason` do admin também vai para o documento quando ele existe.
- **Bloco `signature` na resposta**, lido junto do `document` na mesma consulta em lote (regra 17): `status` (`NOT_SENT`, `SEND_FAILED`, `AWAITING_CLIENT`, `AWAITING_DRIVER`, `FINISHING`, `SIGNED`, `CANCELLED`), `sentAt`, `clientSignedAt`, `driverSignedAt`, `deadlineAt` (da parte da vez), `signedPdfSha256`, `sendFailureCode` (nulo fora de `SEND_FAILED`; para as partes só saem os códigos de e-mail `INVALID_CLIENT_EMAIL`, `INVALID_DRIVER_EMAIL` e `INVALID_SIGNER_EMAIL`, para `show_contract` sai o código completo), `cancelReason`, `refusalReason` e `refusalNote` (só admin). Os links nunca saem nessa resposta, só pela rota do D5.
- **`FINISHING`** (decidido em 04/12/2026, na revisão da implementação): as duas partes assinaram, e a Vanep ainda guarda os arquivos finais e confere a vaga (D7). Vale enquanto o contrato está `AWAITING_SIGNATURES` com `signature_driver_signed_at` preenchido; dura cerca de 1 min, ou mais se a Autentique não entregar os arquivos. Sem `deadlineAt`. O app mostra "Assinaturas concluídas. Estamos finalizando o contrato.", sem botão, e o estado vira `SIGNED` (ou `CANCELLED` por vaga tomada) sozinho. Antes, esse intervalo aparecia como `AWAITING_DRIVER`, e o motorista que acabara de assinar via o botão "Assinar" de novo.
  **Rejeitado: mostrar `SIGNED` direto.** O PDF assinado ainda não existe, e a vaga pode ter sido tomada: o contrato iria de "assinado" para "cancelado".

**Rejeitado:**
- **Tabela `contract_signature` por signatário.** O spike prevê dois signatários fixos; colunas por parte bastam até existir um terceiro (os dois responsáveis, por exemplo).
- **Colunas de cancelamento no `contract`.** A fase 3 já abriu duas exceções na regra "o núcleo não ganha coluna"; o desfecho da assinatura pertence ao documento.

### D13 — O experimento (E3) dentro do PR 2

Antes de escrever o adaptador, contra o sandbox e com a chave do `.env`:

1. Criar pelo Altair um documento com dois signatários por e-mail, em ordem. Anotar a resposta: o link (`short_link`) vem para signatário por e-mail?
2. Cancelar um documento pendente com `updateDocument` e `deadline_at` no horário atual e confirmar que o link do e-mail não deixa mais assinar, antes e depois da assinatura do responsável.
3. Repetir com `configs.cpf` e `scrolling_required` e anotar se o plano gratuito aceita.
4. Cadastrar os dois endpoints do webhook (túnel local, D6) com os quatro eventos e confirmar se o sandbox dispara webhook. A autenticação já está respondida: o plano gratuito manda o `x-autentique-signature`, com um segredo por endpoint (D6).
5. Assinar os dois lados pelo navegador do sistema no celular, com login Google, e baixar `assinado.pdf`, `pades.pdf` e `certificado.pdf`, anotando como cada um é acessado (link aberto ou com token).
6. Validar o `pades.pdf` no validar.iti.gov.br (resultado esperado: não ICP-Brasil).
7. Provar a busca contra documento duplicado (D4): criar um documento, descartar a resposta e achá-lo pela listagem. Anotar a ordem da lista, o limite por página, as flags de sandbox, quanto tempo o documento leva para aparecer e se a lista traz os links e os e-mails (sem link, testar `createLinkToSignature`). **Se a busca não for confiável, parar e falar com o João antes do adaptador.**

As respostas entram neste documento, numa seção "Respostas do experimento", e no spike de assinatura, antes do PR 3. Se uma resposta mudar uma decisão:
- **sem link para signatário por e-mail:** volta-se ao `DELIVERY_METHOD_LINK` com o e-mail. O app continua abrindo o link, e o envio "fora do app" deixa de existir;
- **o `deadline_at` não bloqueia a assinatura:** parar e decidir outro jeito de bloquear;
- **CPF só no pago:** as flags continuam desligadas.

O PR para e o João decide antes de seguir.

#### Respostas do experimento

Respondido em 04/12/2026, no sandbox da conta gratuita:

| Pergunta | Resposta |
|---|---|
| O `create` traz o link para signatário por e-mail? | Não, vem nulo. `createLinkToSignature` gera o link, e o e-mail continua sendo enviado (D4) |
| O `deadline_at` no horário atual bloqueia a assinatura? | Sim, mesmo com a tela de assinar já aberta e depois de o responsável ter assinado |
| A busca contra duplicado funciona? | Sim. O documento novo apareceu na lista em menos de 4 s. `documents` aceita até 60 por página, exige `showSandbox` no sandbox, ordena por `created_at` e traz os e-mails e os links (D4) |
| O sandbox dispara webhook? | Sim, os três eventos da assinatura completa, com HMAC válido, um segredo por endpoint. O `document.finished` chegou antes do último `signature.accepted`. Os eventos de assinatura não trazem o `sandbox` (D6) |
| `configs.cpf` e `scrolling_required` no plano gratuito? | Aceitos sem erro e ignorados. As duas flags continuam desligadas |
| Como os arquivos são baixados? | `assinado.pdf` e `certificado.pdf` baixam pelo link, com ou sem a chave. O `pades.pdf` dá 404 |
| O arquivo é ICP-Brasil? | O `certificado.pdf` tem assinatura digital válida no padrão PAdES, com o certificado ICP-Brasil da Autentique, e não o das partes. O `assinado.pdf` não tem assinatura digital. Conferido com `openssl`, sem enviar o arquivo ao validar.iti.gov.br |
| O que volta para um documento apagado? | `document_not_found`, igual ao de um id que nunca existiu. Chave errada dá 401 |
| O que o signatário precisa fazer? | Na primeira vez, confirmar um código do e-mail e criar a conta com senha, CPF e nascimento. Depois, entrar com a senha. A tela de assinar não ofereceu login Google |
| Quais e-mails a Autentique aceita? | Rejeita endereços com `+` (plus addressing) devolvendo `errors[0].message = "validation"` com `extensions.validation["signers.<i>.email"] = ["format_is_invalid"]`. A Vanep bloqueia `+` na entrada (cadastro e troca/edição de e-mail via `@NoPlusEmail`) e mantém a classificação por signatário (`INVALID_CLIENT_EMAIL` para índice 0, `INVALID_DRIVER_EMAIL` para índice 1, `INVALID_SIGNER_EMAIL` para ambos ou indeterminado) como rede de segurança para contas legadas ou outras rejeições de e-mail do provedor (05/12/2026) |

Não testado: a assinatura num celular de verdade e o evento `signature.delivery_failed`.

## Desvios do texto do spike

| Spike | Esta change | Por quê |
|---|---|---|
| Fase 4 acrescenta ao documento `provider`, `provider_document_id`, `signed_pdf_media_id`, `client_signed_at`, `driver_signed_at` | Essas mais links, ids das assinaturas, sandbox, conclusão, PAdES, desfecho e marcas de reconciliação | Os links, o sandbox e o desfecho vieram das decisões S5, S7, S16, S19 e S20 |
| "O webhook baixa o PDF e move para `SIGNED`" | O webhook só grava e enfileira; a reconciliação lê o estado e decide | A Autentique pede 2xx rápido e não garante ordem nem entrega única (D6, D7) |
| Prazo de 48 h "por parte" sem dizer de quando | Responsável a partir do envio; motorista a partir da assinatura do responsável | S20 |
| Expirado: "a proposta volta a poder ser reenviada" | Nova negociação com nova solicitação | S21 |

## Risks / Trade-offs

| # | Risco | Mitigação |
|---|---|---|
| **R1** | O schema real da Autentique difere do que a documentação mostra (campos, link para signatário por e-mail, cancelamento) | Experimento no PR 2 antes do adaptador (D13); o adaptador é o único lugar afetado |
| **R2** | O webhook não chega no dev local (sem URL pública) ou no sandbox | A reconciliação pela varredura substitui o webhook (`VANEP_SIGNATURE_RECONCILE_AFTER=PT1M` no dev); QA nos dois modos |
| **R3** | A resposta do `create` se perde e a nova tentativa duplica o documento | Busca pelo token do contrato antes de todo `create`; na dúvida, não cria (D4), com prova no E3 (D13) |
| **R4** | Assinatura tardia num contrato já cancelado (corrida entre a assinatura e o bloqueio no provedor) | A reconciliação ignora contrato fora de `AWAITING_SIGNATURES` e loga (D7) |
| **R5** | O PDF assinado e o PAdES ficam no volume da VPS, sem réplica | VAN-98 antes do primeiro contrato real (S26) |
| **R6** | O texto do contrato v1 e a força da assinatura sem CPF exigido não passaram por advogado | Revisão jurídica em standby; S6 liga por configuração; nada disso trava o código, trava o primeiro contrato real |
| **R7** | Limite de 10 requisições por minuto no plano gratuito | Backoff da fila, consulta de reserva espaçada e limite próprio por rodada (D4, D9); no pico de matrícula, o Profissional (60/min) |
| **R8** | Dois contratos do mesmo dependente aguardando assinatura até a fase 5 | O primeiro a concluir leva a vaga; o outro cai por vaga tomada na conclusão ou por prazo (S15, R10 da fase 3) |
| **R9** | A chave de API gerada em 03/12 apareceu numa conversa | Serve só ao sandbox; produção recebe uma chave nova (S9) |
| **R10** | O número da migration colide com outra branch | `make check-migrations` e conferência nas branches remotas antes de cada merge com migration (R6 da fase 3) |

## Migration Plan

| Migration | PR | Conteúdo |
|---|---|---|
| **V90** | 1 | Colunas da assinatura e do desfecho em `contract_document`, com os `CHECK`s e índices do D12; tabela `signature_webhook_event`; comments |
| **V91** | 6 | Amplia `notification.type` para `varchar(64)` (comporta `CONTRACT_AWAITING_DRIVER_SIGNATURE`) |

A `main` está em `V89`. A migration só acrescenta colunas anuláveis e uma tabela: nenhum documento existente muda.

**Rollback:** voltar o código antes do PR 3 mantém o contrato em `AWAITING_SIGNATURES`, movido pelo admin, como na fase 3. Depois do PR 5, voltar o código deixaria o `PATCH` do admin liberado de novo para `SIGNED`.

**Seed:** com a assinatura ligada, o contrato da Fernanda (fase 3) é enviado ao sandbox pelo mesmo ouvinte assim que o PDF fica pronto. Com ela desligada (o padrão), nada é enviado.

**Deploy:** produção sobe com `VANEP_SIGNATURE_ENABLED=false` até ter a conta da Autentique, o Profissional Anual e a VAN-98. Nada muda para quem usa produção hoje.

## Rollout — grafo de dependência e plano de PRs

```
main
 └─ VAN-32/spec-contract-signature           (só a change do openspec)
      └─ VAN-32/1-signature-schema-and-gateway
           └─ VAN-32/2-autentique-adapter    (+ experimento E3)
                └─ VAN-32/3-send-and-link
                     └─ VAN-32/4-webhook-and-reconciliation
                          └─ VAN-32/5-refusal-deadline-admin
                               └─ VAN-32/6-notifications
                                    └─ VAN-32/7-signature-review-adjustments
```

| PR | Conteúdo | Depends on | Parallel with |
|---|---|---|---|
| 0 | `VAN-32/spec-contract-signature`: só `openspec/changes/contract-signature/` | — | — |
| 1 | `V90`; colunas e escritas condicionais em `ContractDocumentModel`/`Repository`; `SignatureWebhookEventModel`/`Repository`; interface `ContractSignatureGateway` e records; enums (`ContractCancelReason`, `ContractRefusalReason`, `SignatureStatus`); `FakeContractSignatureGateway` de teste; slots `CONTRACT_SIGNED_PDF` e `CONTRACT_PADES_PDF` | 0 | — |
| 2 | Experimento E3 (D13) e as respostas no `design.md`; `AutentiqueRestClientConfig`, `AutentiqueSignatureGateway` (create, find, cancel, download) com `MockRestServiceServer`; `AutentiqueConfigGuard`; propriedades e `.env.example` | 1 | — |
| 3 | `ContractSignatureDispatchListener`; `JobType.SEND_CONTRACT_FOR_SIGNATURE` e handler; `GET /signature-link`; bloco `signature` na resposta do contrato; retry do admin | 2 | — |
| 4 | Cadeia de segurança do webhook; `AutentiqueWebhookController` e `SignatureWebhookService` (HMAC, dedupe, filtro de sandbox); `JobType.RECONCILE_CONTRACT_SIGNATURE`; `ContractSignatureReconciler`; `markSignedBySignature`; vaga tomada; arquivos finais e a rota do PDF assinado | 3 | — |
| 5 | `POST /refuse` e motivos; `JobType.CANCEL_SIGNATURE_DOCUMENT`; prazos e consulta de reserva no `ExpirySweepService`; `PATCH` do admin para `SIGNED` recusado e cancelamento com motivo | 4 | — |
| 6 | `ContractSignatureEvent` nos avisos: tipos, mensagens, push e e-mails | 5 | — |
| 7 | Ajustes da revisão de 04/12/2026: status `FINISHING` (D12); reconciliação com a trava só na gravação (D7); `SignatureSweepScheduler` e pool de 3 (D9); aviso de recusa só à outra parte (D11); link só para as partes (D5); interruptor só para envios novos (D3) | 6 | — |

**Pilha linear**, como nas fases 2 e 3. **Tamanho:** teto de ~600 linhas produtivas e 10 arquivos novos por PR (regra 41). O PR 4 é o maior; se passar, os arquivos finais (download e slots) saem para um PR próprio entre o 4 e o 5.
