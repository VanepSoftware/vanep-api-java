## Context

Esta change é a **fase 3** do spike "Propostas e Contratos" (V2). A motivação está no `proposal.md`, e os requisitos nos specs. Este documento registra como a fase é construída e onde ela se afasta do texto do spike.

O que existe hoje e importa aqui:

- **Aceite (fase 2):** `ProposalService.accept` trava os dependentes (`lockByIdIn`) e a van (`lockById`), reconfere o cadastro pela `ProposalAcceptancePolicy` (409 `proposal.accept.stale`), faz as escritas condicionais na solicitação (`ANSWERED → CONVERTED`) e na proposta (`SENT → ACCEPTED`), e publica `ProposalEvent.Accepted`, que manda e-mail ao motorista depois do commit. O endpoint não tem corpo. `proposal.resulting_contract_id` existe (`V65`, índice único parcial) e nunca é gravado.
- **Contrato (fase 1):** `ContractService.create` (só admin) trava o vínculo (`lockByToken`), confere o motorista aprovado e o vínculo não bloqueado, os termos (`ContractTermsPolicy`), um `ACTIVE` por par e a colisão de horário contra `SIGNED_AND_NOT_ENDED`. Cria o contrato `ACTIVE` e recalcula o vínculo (`LinkStatusPolicy`).
  - `createItem` trava o dependente, copia a escola e o endereço do cadastro e cria a agenda pelo `ScheduleService`.
  - O `PATCH` do admin muda só o `status`, pela `ContractTransitionPolicy` (`AWAITING_SIGNATURES → SIGNED | CANCELLED`). Essa transição **não** confere colisão.
- **Item do contrato:** `ContractItemModel` tem `@ManyToOne` `EAGER` para `DependentModel`, `SchoolModel` e `CityModel`, todos com soft delete.
  - Quem lê o item por essas associações: `ContractMapper`, `ContractItemRepository` (`findByContractIdIn`, `findSlotsByDependentIdAndContractStatusIn`, `findRoutePassengers`, `countActivePassengersByShift`, `countActiveDependents`), `RoutePassengerQueryService` e `DriverOccupancyService`.
  - A trava do dependente (`DependentRepository.existsInOpenContract`) é SQL nativo e não depende delas.
- **Proposta:** guarda a foto do veículo oferecido (`snapshot.vehicle`: placa, marca, modelo, ano, cor, capacidade), `enrollment_fee`, `adjustment_policy` e `cancellation_policy`. O contrato não tem nenhum desses campos.
- **Mídia:**
  - `MediaFileService.store` tem duas formas: a do upload (`MultipartFile`) e a de conteúdo que não vem de requisição (`byte[]` e nome original, usada pelos seeders). As duas detectam o tipo pelo conteúdo, conferem o slot, gravam o arquivo no `StorageService` e depois a linha em `media_file`. Um rollback deixa o arquivo órfão.
  - O `discard` já apaga o objeto só depois do commit (`MediaDiscardedEvent` + `MediaStorageCleanupService`, `AFTER_COMMIT`), desde a VAN-86.
  - O `LocalStorageService` grava em `MEDIA_STORAGE_ROOT`, um volume persistente da VPS fora do container (change `media-file-upload`).
  - `MediaSlot` define a pasta, o tipo (`IMAGE` ou `DOCUMENT`, que aceita imagem e PDF) e a visibilidade, e o `MediaResponder` entrega o arquivo.
- **Templates:** Thymeleaf (`SpringTemplateEngine`) já renderiza os e-mails, com o texto pt-BR no próprio HTML (`templates/email/*.html`). Não há renderizador de PDF.
- **Credenciais (VAN-86, `driver-credentials-review`, na `main`):** documentos da van em `vehicle_document`, da pessoa em `driver_document` e a CNH revisada em `driver_cnh`. O `SchoolTransportCredentialService.findCredentials(driverId, vehicleId, date)` responde quais credenciais valem numa data. Esta change só consome (D5).
- **Alunos por van (VAN-57, `driver-students-family`, na `main`):** a lista de alunos do motorista e a ocupação aceitam `vehicleToken`, mas o aluno de contrato conta como "sem van" e aparece em todas, porque `contract.vehicle_id` ficou para esta change (D7 dela). Ela também acrescentou leituras do item pelo `item.dependent`: `findActiveStudentsOfDriver`, `countActiveForDriverAndDependent` (usada pelo `FamilyMatchService`), as subconsultas do `UnlinkedPassengerRepository` e o `ContractService.retireMergedPassengers`.
- **Push (VAN-18, `fcm-push`, na `main`):** o `ContractService.create` publica o `ContractCreatedEvent`, e o `NotificationEventListener` manda `CONTRACT_CREATED` às duas partes depois do commit. O `ProposalEvent.Accepted` já vira `PROPOSAL_ACCEPTED` para o motorista. No app (vanep-mobile), o toque no push só navega para o chat (`conversationToken`); os outros tipos abrem o app sem tela de destino, e ainda não há tela de contrato (VAN-45, VAN-46 e VAN-63).
- **Erros com `code` (VAN-89):** a `ApiProblemException` (VAN-86) põe a chave da mensagem em `code` e aceita propriedades extras (`withProperty`). O `ProposalService` e o `ContractService` ainda lançam `ResponseStatusException`.
- **Fila de jobs (VAN-106 e VAN-107, `V80`/`V81`, na `main`):**
  - `JobService.enqueue` é `Propagation.MANDATORY`: o job entra no commit de quem o pediu, ou não entra.
  - O `JobWorker` roda no container `vanep-worker`, com a mesma imagem e o mesmo volume de mídia da API e 25% da RAM. Ele consulta a fila a cada 1 s (`vanep.worker.poll-interval`) e executa cada handler dentro de um `TransactionTemplate`.
  - Uma exceção desfaz a transação do handler. Depois, numa transação nova, o job volta para a fila com backoff (`registerFailedAttempt`) ou vai para `failed_jobs` (`failPermanently`, ou tentativas esgotadas, ou job preso recuperado pelo `recoverStuckJobs`).
  - O `FailedJobReplayer` devolve à fila, uma tentativa por vez, as linhas com `retry_at` vencido, no calendário de replay do `JobType`. Linha `permanent` fica com `retry_at` nulo e só sai por análise manual: não existe rota nem ferramenta para isso.
  - Sucesso apaga o job e a linha do `failed_jobs` com o mesmo token (`clearFailure`). O replay mantém o token.
- **Observabilidade:** não há Sentry nem outro canal de alerta (VAN-85 não feita), só o log dos containers e o actuator.

## Goals / Non-Goals

**Goals**

- O aceite é o único caminho de negócio até o contrato, e o contrato gerado se basta: termos, itens, van, PDF e hash não dependem do cadastro vivo depois do aceite
- A prova do acordo (termos, partes, itens, consentimento e versão do template) nasce no commit do aceite. Uma falha na impressão do PDF não desfaz o aceite nem bloqueia os próximos (D3, D16)
- O documento nunca fica num estado de que ninguém sabe: ele termina pronto ou marcado como falha, e a falha tem caminho de volta (D16)
- A fase 4 só acrescenta a assinatura sobre o `contract_document` pronto, sem mexer na geração
- O texto do contrato é auditável: cada contrato diz de qual versão saiu, e essa versão não muda

**Non-Goals**

- Qualquer caminho de assinatura pelas partes, inclusive "cancelar antes de assinar": até a fase 4 é o admin (D11)
- Publicar versão de template pela API do admin (D2)
- Regenerar o PDF de um documento pronto: `READY` é final. Gerar de novo só existe para o documento que nunca ficou pronto (D16)
- Alerta automático da falha: até existir observabilidade, só log (VAN-126)
- Tela do admin para contratos: VAN-125. Esta change entrega só as rotas

## Decisions

### D1 — O aceite chama a geração; o contrato não conhece a proposta

`ProposalService.accept` continua dono do aceite. Depois das escritas condicionais, ele monta um `ContractGenerationRequestDTO` (DTO interno, sem Bean Validation) e chama `ContractGenerationService.generate`, na mesma transação.

**O que vai no DTO:**
- o vínculo;
- os termos (período, total, parcelas, vencimento, taxa de reserva, menus de reajuste e rescisão);
- o `vehicleId` e a foto do veículo da proposta;
- os itens (`dependentId` e os slots da agenda da proposta);
- a referência da proposta (token, versão, `acceptedAt`);
- o momento do consentimento.

Assim o pacote `contract` não depende de `proposal`: a seta continua `proposal → contract`, como já é com a `ContractTermsPolicy`.

**O `ContractGenerationService.generate`:**
1. **Trava** o vínculo (`lockByToken`, como a criação do admin). O aceite já travou o vínculo e depois os dependentes no `ensureStillHolds`, na mesma ordem da criação pelo admin, para não haver deadlock; a geração trava de novo porque não confia em quem a chama.
2. **Confere:**
   - motorista aprovado e vínculo não bloqueado, com as mesmas regras do `create`;
   - os termos, pela `ContractTermsPolicy`. A proposta já passou por ela, mas o contrato não confia em quem chama.
3. **Colisão (D4):** recusa com 409 `proposal.accept.slot_taken`.
4. **Cria o contrato:** `AWAITING_SIGNATURES`, com `vehicle_id`. Cada item copia a escola e o endereço exato do dependente (o `copyPickupAddress` que já existe), grava a foto (D6) e ganha uma agenda nova, criada pelo `ScheduleService` a partir dos slots da proposta. O `proposal_item.schedule_id` é único, e cada dono tem a sua agenda.
5. **Recalcula o vínculo:** fica `PENDING`, porque `AWAITING_SIGNATURES` não ativa. A `LinkStatusPolicy` passa a dar `PENDING` a todo vínculo sem contrato assinado em vigor e com um contrato aguardando assinatura, inclusive numa renovação (vínculo com um contrato encerrado e outro novo).
6. **Cria o documento:** chama `ContractDocumentService.createPending` (D3), que grava a foto e a versão do template, deixa o documento `PENDING` e enfileira a impressão do PDF na mesma transação.
7. **Devolve o contrato**, sem publicar o `ContractCreatedEvent` (D13).

`ensureNoActiveContract` e `retireMergedPassengers` não se aplicam: o contrato nasce `AWAITING_SIGNATURES`, o índice de um `ACTIVE` por par não é tocado, e o aluno juntado só é aposentado quando o contrato fica `ACTIVE` (VAN-57).

O `ProposalService` grava `resulting_contract_id` por escrita condicional (`update proposal set resulting_contract_id = :c where id = :id and status = 'ACCEPTED' and resulting_contract_id is null`) e publica o evento. O e-mail do motorista ganha a linha "o contrato foi gerado e aguarda as assinaturas".

**Rejeitado:**
- **Ouvinte do `ProposalEvent.Accepted` gerando o contrato depois do commit.** Quebra o "mesma transação" do D3 do spike: uma falha deixaria proposta aceita sem contrato, o estado que a fase 2 aceitou só como provisório (R2 dela). O contrato e a foto continuam no commit do aceite; só a impressão do PDF sai dele (D3).
- **`ContractGenerationService` recebendo o `ProposalModel`.** Criaria o ciclo `contract ↔ proposal`.

### D2 — O texto do template vive no repositório, a versão no banco

O texto de cada versão é um arquivo Thymeleaf no classpath: `templates/contract/contract-v1.html`, em XHTML bem formado, porque o renderizador exige. O banco guarda o registro em `contract_template`:
- `contract_type` (`CONTRACT`, `AMENDMENT`, `RENEWAL`);
- `version`;
- `status` (`PUBLISHED`, `ARCHIVED`);
- `resource_path`;
- `body_sha256`;
- `published_at`.

Índice único parcial `(contract_type) where status = 'PUBLISHED'` e único `(contract_type, version)`. Sem soft delete: uma versão é arquivada, nunca removida.

**Publicar uma versão nova** é um PR com o arquivo novo mais uma migration que arquiva a anterior e insere a nova com o hash. O arquivo publicado nunca é editado. Se for, o hash não bate, e o `ContractTemplateService` recusa: no aceite, 500 e nada gravado; na impressão, o documento vira `FAILED` com `TEMPLATE_CHANGED` (D3, D16). Nos dois casos, log com tipo e versão. Um teste unitário calcula o SHA-256 de cada arquivo em `templates/contract/` e compara com uma tabela no próprio teste. Assim, editar o arquivo quebra a build antes de quebrar o aceite, já que o H2 dos testes não roda a migration (R1).

**O template é autocontido:**
- os rótulos (dias da semana, trechos, menus) e o texto jurídico ficam no HTML;
- ele não usa `#{...}` do `MessageSource`, porque uma mensagem mudada depois mudaria o texto de uma versão publicada sem mudar o hash;
- é o mesmo padrão dos e-mails, que já trazem o pt-BR no HTML;
- o renderizador usa um `SpringTemplateEngine` próprio, com resolver do classpath restrito a `templates/contract/`, e só recebe a foto dos termos (D3).

**Cláusulas** em três tipos, como no spike:
- **fixas:** texto jurídico;
- **parametrizadas:** valores da foto;
- **opcionais:** `th:if`; hoje só a taxa de reserva.

O conteúdo mínimo do v1 está no spec `contract-template`, com o texto das recomendações provisórias de "Pontos jurídicos" e as decisões do D15. O documento começa com a observação "Modelo provisório, pendente de revisão jurídica" no rodapé, enquanto o D10 do spike estiver em aberto (R5).

**Rejeitado:**
- **Corpo no banco com publicação pelo admin (texto do spike).** Seria preciso renderizar a partir de string vinda de fora do código, abrindo injeção de template, já que o Thymeleaf avalia SpEL, mais um CRUD de admin. A troca do texto é rara (revisão jurídica), e passar por PR dá revisão e histórico.
- **Corpo no banco, só por migration.** HTML escapado dentro de SQL é ruim de revisar.

### D3 — Documento: a prova no aceite, o PDF por job logo depois

O documento tem duas partes de natureza diferente:
- **A prova:** a foto dos termos e a versão do template. É o que foi aceito, e nasce no commit do aceite, como o contrato.
- **A impressão:** o PDF, o SHA-256 dele e o arquivo. É uma função determinística da prova: o `JobWorker` gera logo depois do commit, em geral em 1 a 2 s.

É o padrão *transactional outbox*: o pedido da impressão entra no mesmo commit do aceite (`JobService.enqueue` é `MANDATORY`). Não existe aceite sem pedido de impressão, nem pedido de impressão sem aceite.

`contract_document` (1:1 com o contrato) tem:
- `contract_id` (único), `contract_template_id`, `terms_snapshot jsonb`, `created_at`: escritos uma vez, no aceite, `updatable = false`;
- o ciclo de vida da impressão (D16): `status` (`PENDING`, `READY`, `FAILED`), `pdf_media_id` (FK `media_file`) e `pdf_sha256 char(64)`, preenchidos uma vez só, no `READY`; `rendered_at`; `render_job_token`; `failure_code` e `failed_at`.

Sem soft delete: é prova, e o contrato que o admin remove continua com o documento para quando for restaurado. A fase 4 acrescenta as colunas da assinatura.

**A foto dos termos** é um `record` aninhado no model (`ContractDocumentModel.TermsSnapshot`, com `version`), gravado pelo `HibernateJsonFormatMapper` da fase 2 com `@JsonIgnoreProperties(ignoreUnknown = true)`, como as fotos da solicitação e da proposta. Ela contém:

| Parte | Conteúdo | Origem |
|---|---|---|
| `contractToken` | o número do contrato | contrato |
| `client` | nome, CPF, e-mail, telefone, endereço pessoal (D14) | `users` + `address` |
| `driver` | nome, CPF, CNPJ (se houver), endereço pessoal (D14), categoria da CNH | `users`, `driver`, `driver_cnh` não substituída e `APPROVED` (o número e a validade da CNH vêm da credencial `DRIVER_LICENSE`) |
| `vehicle` | placa, marca, modelo, ano, cor, capacidade | foto da proposta (o aceite já conferiu que é a mesma van) |
| `credentials` | cada credencial: tipo, número, validade | serviço de credenciais (D9) |
| `items` | nome e nascimento do dependente, escola (nome), endereço de embarque completo, slots (dia, trecho, turno, horário); o PDF imprime o horário como previsto (D15) | dependente travado + endereço + agenda da proposta |
| `terms` | período, total, parcelas, valor da parcela e da última, vencimento, taxa de reserva, menus | proposta (+ `InstallmentMapper`) |
| `proposal` | token, versão, `acceptedAt` | proposta |
| `consent` | `childDataConsentAt` | aceite (D8) |
| `generatedAt` | o momento do aceite | o `Clock` da aplicação, no aceite |

**No aceite** (`ContractDocumentService.createPending`, `Propagation.MANDATORY`):
1. monta a foto (`ContractTermsSnapshotMapper`), com os dois endereços pessoais numa consulta só (D14);
2. pega o template publicado do tipo `CONTRACT` e **confere o hash dele**. É uma leitura do arquivo no classpath e um SHA-256: barato. Um texto adulterado nunca gera contrato (500, nada gravado, como no D2). A impressão confere de novo, porque um deploy pode acontecer no meio;
3. grava o documento `PENDING`, com a foto e o `contract_template_id` desse template;
4. enfileira `GENERATE_CONTRACT_PDF` com `{contractToken}` e guarda o token do job em `render_job_token`.

Nada de HTML, PDF, hash dos bytes nem arquivo dentro do aceite.

**A impressão** (`GenerateContractPdfJobHandler`, no worker, numa transação do `TransactionTemplate`):
1. trava o documento (`lockByContractToken`, `PESSIMISTIC_WRITE`). Sem documento → falha permanente;
2. se já está `READY`, sai sem fazer nada. Isso cobre o job que roda duas vezes: o `completeJob` falhou depois do commit, ou o worker reiniciou no meio;
3. usa o template **gravado no documento** (`contract_template_id`), nunca o publicado agora. Se um v2 for publicado entre o aceite e a impressão, o contrato continua saindo no texto que a família aceitou;
4. confere o hash desse template e renderiza: `ContractTemplateService.renderHtml(template, snapshot)` → `ContractPdfService.render(html, snapshot.generatedAt())` → bytes → SHA-256 → `MediaFileService.store(CONTRACT_PDF, contractToken, bytes, "contrato-<token>.pdf")`, a forma `byte[]` que já existe;
5. `markReady` condicional (`where status <> 'READY'`): `pdf_media_id`, `pdf_sha256`, `rendered_at` e `status = READY`, limpando `failure_code` e `failed_at`;
6. publica `ContractDocumentEvent.Ready(contractToken, recoveredFromFailure, late)`, ouvido depois do commit (D13 e o gancho da fase 4).

A data de criação, o produtor e o `/ID` do PDF vêm do `generatedAt` da foto e do HTML (PR 2), então a mesma foto e a mesma versão dão os mesmos bytes, seja qual for a hora da impressão. O hash só é gravado no `READY`, e um documento `READY` nunca é impresso de novo. Por isso uma atualização do renderizador entre o aceite e uma nova tentativa não cria divergência: o único hash que existe é o do arquivo gravado.

O arquivo é a única escrita fora do banco. O `store` publica um `MediaStoredEvent(objectKey)` depois de gravar, e o `MediaStorageCleanupService` apaga o objeto num ouvinte `@TransactionalEventListener(phase = AFTER_ROLLBACK)`, no mesmo padrão do `MediaDiscardedEvent`. Vale para as duas formas do `store`, então o upload deixa de ter o mesmo órfão (regra do escoteiro). Na impressão, o rollback da transação do handler apaga o arquivo, e a próxima tentativa grava outro.

**Rejeitado:**
- **PDF na transação do aceite (o desenho anterior desta change).** O aceite medido no QA levou 242 ms, com 166 ms de render a quente, então o motivo não é desempenho. Os motivos são outros:
  - um bug no renderizador ou num dado inesperado fazia **todo** aceite responder 500;
  - o render a frio do primeiro aceite depois do deploy caía no tempo de resposta e segurava as travas do vínculo, dos dependentes e da van;
  - a fase 4 manda o PDF para a Autentique, uma API externa que já precisa de fila, nova tentativa e estado do documento;
  - o app (vanep-mobile) ainda não tem a tela do contrato publicada. O `status` do documento entra agora no contrato da API, antes de existir app que suponha "documento presente = PDF pronto". Acrescentar depois quebraria versões em produção.
- **Ouvinte `AFTER_COMMIT` gerando o PDF, sem fila.** Um reinício entre o commit e a impressão perderia o pedido para sempre, e não haveria nova tentativa.
- **Conferir o hash só na impressão.** Um template adulterado faria todo aceite passar e todo documento falhar. A conferência no aceite custa um SHA-256 de um arquivo pequeno e falha fechado.

### D4 — A vaga do dependente é reservada pela assinatura, e conferida no aceite

**No aceite**, a colisão confere os contratos `SIGNED_AND_NOT_ENDED` (`SIGNED`, `ACTIVE`, `SUSPENDED`), pela mesma `findSlotsByDependentIdAndContractStatusIn`. Se colidir, 409 `proposal.accept.slot_taken`, com mensagem própria porque é o cliente que lê ("um dos dependentes já tem contrato assinado nesse horário"). `AWAITING_SIGNATURES` não reserva: o cliente pode aceitar duas propostas de motoristas diferentes para o mesmo filho, e a primeira assinatura leva a vaga. É o D7 do spike ("o motorista assina por último e confirma a vaga"), e a fase 5 retira as concorrentes.

**Na transição para `SIGNED`** (spec `contract-signed-slot-conflict`), `ContractService.update` passa a travar os dependentes do contrato (`DependentRepository.lockByIdIn`, em ordem de id para não haver deadlock) e conferir a mesma colisão, com 409 `contract.item.slot_conflict`.

Hoje só o admin faz essa transição (D11). Na fase 4, o webhook da assinatura reaproveita o mesmo método. Sem essa conferência, dois contratos gerados para o mesmo dependente poderiam chegar os dois a `SIGNED`. A restauração de um contrato assinado, que já conferia a colisão, passa a tomar a mesma trava antes de conferir, para não correr com uma assinatura do mesmo dependente.

### D5 — Credenciais: chamadas ao serviço da `driver-credentials-review`

Esta change não modela documentos. Ela usa o serviço da `driver-credentials-review` (VAN-86, na `main`), que responde a pergunta "este motorista e esta van podem fazer transporte escolar na data D, e com quais documentos". As mudanças nele são o `inReview` e a leitura em lote:

```
SchoolTransportCredentialService.findCredentials(Long driverId, Long vehicleId, LocalDate date)
SchoolTransportCredentialService.findCredentials(Collection<DriverVehicleDTO> pairs, LocalDate date)
  → Map<DriverVehicleDTO, SchoolTransportCredentialsDTO>, cada um:
    SchoolTransportCredentialsDTO(List<CredentialDTO> credentials,
                                  Set<CredentialRequirement> failed,
                                  Set<CredentialRequirement> inReview)
    awaitingDriver() = failed − inReview
CredentialDTO(CredentialRequirement requirement, String number, LocalDate validUntil)
CredentialRequirement: DRIVER_LICENSE, SCHOOL_DRIVER_COURSE, CRIMINAL_RECORD,
                       VEHICLE_REGISTRATION, VEHICLE_INSPECTION, SCHOOL_VEHICLE_AUTHORIZATION,
                       MUNICIPAL_AUTHORIZATION (opcional: nunca entra em failed)
```

Quais documentos compõem as credenciais e por quê é decisão daquela change. Um requisito de `failed` está em `inReview` quando há uma submissão `PENDING` com arquivo que, aprovada, o cumpriria: não vencida (a validade em branco é o revisor quem preenche) e, na CNH, sem categoria que não seja D ou E. É a mesma submissão que a fila de revisão do admin mostra (`reviewableSubmissions`). Sem arquivo, recusada, vencida ou ausente é a vez do motorista.

- **No envio** (`ProposalService.send`): `awaitingDriver()` não vazio → `ApiProblemException.unprocessable("proposal.credentials.invalid").withProperty("failedCredentials", …)`, só com esses requisitos, em ordem do enum, antes de qualquer escrita. Com tudo em `inReview`, a proposta sai.
- **Nas visões da proposta:** `awaitingCredentials` em todas, `true` quando a proposta está `SENT` e `failed` não está vazio. O motorista recebe também `pendingCredentials` (`requirement`, `inReview`). O cliente recebe `null`, porque o motivo é dado do motorista. As duas coisas são calculadas a cada leitura, só para a proposta `SENT`, então a aprovação ou a recusa na revisão aparece sem mexer na proposta. O resumo da proposta atual nas listas de solicitações das duas partes leva os mesmos campos, com a mesma regra para o cliente. A lista lê as credenciais de todas as propostas `SENT` da página juntas: `findCredentials(Collection<DriverVehicleDTO>, date)` faz as mesmas três leituras para o lote inteiro, e a consulta de um par só passa por ela, com a regra de a van estar ativa e ser do motorista num lugar só.
- **No aceite**: depois da `ProposalAcceptancePolicy` (uma mudança desde o envio continua sendo o 409 `proposal.accept.stale`), `failed` não vazio → `ApiProblemException.conflict("proposal.accept.driver_pending")`. A proposta fica `SENT`: o cliente aceita a mesma proposta quando as credenciais voltarem a valer, dentro da validade. A validade não para durante a revisão: se acabar, a proposta expira e o pedido reabre, como sempre.
- **Na foto**: a lista `credentials` vai inteira.

A data é sempre `SchoolTransportCredentialService.today()` (a zona do serviço, `TripService.SERVICE_ZONE`), a mesma que o onboarding e a revisão já usam.

**Erros novos com `code`:** os erros que esta change cria (`proposal.credentials.invalid`, `proposal.driver_address_required`, `proposal.accept.driver_pending`, `proposal.accept.consent_required`, `proposal.accept.client_address_required`, `proposal.accept.slot_taken`, `contract.document.not_found`) saem pela `ApiProblemException`. A colisão na transição para `SIGNED` reaproveita a conferência da criação, com o `contract.item.slot_conflict` que já existe.

**Os dois erros antigos do aceite também ganham `code`:** `proposal.expired` e `proposal.accept.stale` passam para a `ApiProblemException` no PR 5, com a mesma chave e o mesmo `detail`. O app decide por eles junto com os três novos do aceite (`slot_taken`, `client_address_required`, `driver_pending`), e o `stale` cobre também o motorista sem endereço (D14). Sem o `code`, o app cairia no tratamento genérico. Os outros erros que já existem no `ProposalService` e no `ContractService` ficam como estão: trocá-los é da VAN-89 (#355). Quando a #355 for rebaseada sobre esta pilha, as duas linhas do `accept` já estarão migradas, e o conflito se resolve ficando com a versão desta change.

### D6 — O item do contrato com ids simples e foto (R14 da fase 2)

`contract_item` passa a seguir o D19 da fase 2:
- `dependent_id`, `school_id` e `pickup_city_id` viram `Long` no model, sem associação JPA. As colunas e as FKs do banco não mudam;
- o item ganha `snapshot jsonb` com `version`, `dependent` (nome, nascimento), `school` (nome) e `pickup` (cidade, UF).

O endereço de embarque já é texto copiado (fase 1). O bairro é o `pickup_neighborhood` (D20 da fase 2).

**Leitura:**
- **Contrato** (`ContractMapper`): nome do dependente, da escola e da cidade vêm da foto. Os tokens vêm de consultas nativas por id que acham também a linha removida, no padrão do `VehicleRepository.findTokensByIdIn` da fase 2. São uma consulta por tipo e por lote de contratos (regra 17).
- **Rota, ocupação, alunos e colisão** (`ContractItemRepository`): as consultas JPQL passam a `join` por id (`join DependentModel dependent on dependent.id = item.dependentId`) ou a comparar `item.dependentId`. Para contrato `ACTIVE` o resultado é o mesmo, porque o dependente está travado (D17 da fase 2), e a escola e a cidade só o admin remove (R2).
- **Consultas da VAN-57:** `findActiveStudentsOfDriver`, `countActiveForDriverAndDependent`, as subconsultas `exists` do `UnlinkedPassengerRepository` (`item.dependent.id = passenger.dependentId` vira `item.dependentId = passenger.dependentId`) e o `retireMergedPassengers` (`item.getDependentId()`).

**Migration (`V87`):** acrescenta `snapshot` anulável, preenche a foto de todos os itens a partir do cadastro (inclusive linhas removidas, sem filtrar `deleted_at`), aplica `NOT NULL` e o `CHECK` das chaves, como na `service_request_item`.

O `ContractService.createItem` (admin) e o `ContractSeeder` gravam a foto do cadastro.

**Rejeitado:** a foto só no `terms_snapshot` do documento. O contrato do admin não tem documento, e a rota e o contrato precisam ler o item do mesmo jeito para qualquer contrato.

### D7 — `contract.vehicle_id`

Coluna anulável com FK para `vehicle` e índice parcial `(vehicle_id) where vehicle_id is not null`. É gravada pela geração e nula no contrato do admin. A resposta do contrato ganha `vehicleToken`, resolvido por id também para a van removida (`findTokensByIdIn`). O que o contrato mostra da van vem da foto do documento, nunca do cadastro.

**Alunos e ocupação por van (VAN-57):** `findActiveStudentsOfDriver`, `countActivePassengersByShift` e `countActiveDependents` recebem o `vehicleId` e aplicam ao contrato a mesma regra que o `UnlinkedPassengerRepository.findStudentsOfDriver` aplica ao aluno sem vínculo: sem filtro, tudo; com filtro, os contratos daquela van mais os sem van e os de van desativada ou removida. O filtro só aceita van ativa do motorista (`OwnVehicleService`), então o aluno de um contrato cuja van saiu de uso apareceria em lugar nenhum; ele passa a contar como sem van, em todas. O `ContractStudentRowDTO` ganha o `vehicleId`, e o aluno de contrato passa a responder o `vehicleToken` da van do contrato (nulo no contrato do admin), mesmo de van removida.

O spike diz que "as tabelas do núcleo nunca ganham coluna nova". Esta change acrescenta duas, `contract.vehicle_id` e `contract_item.snapshot` (ver "Desvios do texto do spike").

### D8 — Consentimento parental no corpo do aceite

`ProposalAcceptRequestDTO(@NotNull @AssertTrue Boolean childDataConsent)`, com `@Valid @RequestBody(required = false)`. Com corpo, o campo ausente ou `false` cai na Bean Validation: 400 com a mensagem de `proposal.accept.consent_required` e `field`, sem `code`, como todo erro de validação da API até a VAN-89. Sem corpo, o `ProposalService` responde depois de conferir quem chama e a proposta (403 e 404 vêm antes): 400 `ApiProblemException` com `code` `proposal.accept.consent_required`. O serviço também recusa um DTO com `false`, porque não confia em quem o chama. Um tipo errado cai no 400 do Jackson, como no resto da API.

O momento do consentimento é o `acceptedAt` da proposta e fica na foto (`consent.childDataConsentAt`). A cláusula LGPD do template cita o consentimento e os dados compartilhados com o motorista.

**Rejeitado: coluna própria para o consentimento.** A foto é imutável e já é a prova do aceite, e nenhuma consulta filtra por isso.

### D9 — Leitura do documento e do resumo

`ContractDocumentController` em `/api/contracts/{token}`:
- `GET /document`: o PDF pelo `MediaResponder`, com o nome `contrato-<responsável>-<motorista>-<ano de início>.pdf`. Cada parte entra com o primeiro e o último nome, em minúsculas, sem acento e com hífens, lidos da foto. Assim o arquivo que a família salva ou compartilha diz o que é e abre em qualquer celular;
- `GET /summary`: o resumo.

Os dois com `@PreAuthorize("hasAuthority('show_contract') or @sec.isContractParty(#token, authentication)")`, a mesma regra do `GET /api/contracts/{token}`. Nenhuma permissão nova e nenhum método novo no `@sec`. Contrato sem documento → 404 `contract.document.not_found`.

**Em cada estado do documento (D16):**
- `GET /summary` responde em qualquer estado, porque vem só da foto. A família lê as cláusulas em destaque enquanto o PDF é impresso;
- `GET /document` só responde com `READY`. Em `PENDING` ou `FAILED`, 409 `contract.document.not_ready`, um código só para os dois: o app lê o estado no `GET` do contrato, e o 409 só cobre a corrida de uma tela desatualizada. **Rejeitado: `contract.document.pending`**, que engana no `FAILED`.

**Rotas do admin (D16):**
- `POST /document/retry`, com `hasAuthority('update_contract')`;
- `GET /api/contracts?documentStatus=PENDING|READY|FAILED`, com `list_contracts`: filtra os contratos pelo estado do documento, para a equipe achar os que falharam. Sem o parâmetro, a lista é a de hoje.

**O nome do arquivo de toda mídia** passa a levar a extensão: o `MediaResponder` mandava só o token (`filename="k3j9x…"`), e o arquivo salvo ou compartilhado ficava sem tipo. Agora manda o token com a extensão que o `MediaFileService` já usa na chave do objeto (`k3j9x….pdf`). O nome enviado pelo usuário continua fora da resposta. A rota do contrato passa o nome próprio dela ao `MediaResponder`.

**O resumo** (`ContractSummaryResponseDTO`) é montado só da foto. As cláusulas em destaque são um enum (`ContractSummaryClause`: `INSTALLMENTS`, `LATE_PAYMENT`, `CANCELLATION`, `ADJUSTMENT`, `WITHDRAWAL`, `ENROLLMENT_FEE`). Título e texto vêm do `MessageSource` com chave por versão do template e, quando há menu, pelo valor dele: `contract.summary.v1.cancellation.NOTICE_30_DAYS_WITH_FEE.text` (regra 46).

O resumo é apresentação, não prova: a prova é o PDF. Por isso o texto dele pode viver no arquivo de mensagens, com a regra de nunca editar a chave de uma versão publicada. Uma versão nova do template traz chaves novas.

O `ContractResponseDTO` ganha `vehicleToken` e `document` (`ContractDocumentResponseDTO`: `status`, `templateType`, `templateVersion`, `pdfSha256`, `generatedAt`), lido numa consulta por lote (`ContractDocumentRepository.findByContractIdIn`). O `pdfSha256` só vem preenchido em `READY`; o `generatedAt` é o momento do aceite. O `failure_code` não sai na API: a família não precisa dele, e a equipe o lê no log até a VAN-126.

### D10 — PDF: OpenHTMLtoPDF (fork mantido) e fonte embutida

`io.github.openhtmltopdf:openhtmltopdf-pdfbox`, o fork ativo do OpenHTMLtoPDF sobre o PDFBox 3. A versão estável mais recente é fixada no PR 2, com pelo menos duas semanas de publicada.

A fonte é a Noto Sans (licença OFL), regular e negrito, embutida em `src/main/resources/fonts/` e registrada no renderizador. Sem fonte embutida, o PDF depende da fonte do sistema do container e perde os acentos. O CSS do template fixa `font-size: 12pt` no corpo, e nenhum estilo fica abaixo disso. Quebra de página com `page-break-inside: avoid` nas cláusulas e margens A4.

**O experimento E4 do spike vira o primeiro teste do PR 2:**
- renderiza um HTML com acentos, cláusulas longas e várias páginas;
- extrai o texto com o PDFBox (que já vem como dependência);
- confere os acentos e que todo `TextPosition` do corpo tem ≥ 12 pt.

**Rejeitado:**
- **Flying Saucer + OpenPDF.** Funciona, mas o suporte a CSS de página é menor.
- **Chromium headless.** Processo externo no container, pesado para um documento por aceite.
- **OpenHTMLtoPDF original (`com.openhtmltopdf`).** Abandonado desde 2021, sobre o PDFBox 2.

### D11 — Até a fase 4, o admin move o contrato

O contrato gerado fica `AWAITING_SIGNATURES`. Ele é o contrato em andamento do par (`ContractStatus.IN_PROGRESS`): trava o dependente, impede nova solicitação do par e o bloqueio. Para o QA, o seed e qualquer teste manual, o admin o move pelo `PATCH /api/contracts/{token}` que já existe (`SIGNED` com o documento `READY` e a conferência do D4, ou `CANCELLED` em qualquer estado do documento, D16). Não há usuários reais (R2 da `contract-core`).

**Rejeitado: cancelamento pelas partes antes da assinatura.** É comportamento da fase 4 (recusa de assinatura e prazo de 48 h), e decidir agora prenderia a regra antes de existir o fluxo da Autentique.

### D12 — Pacotes

| Pacote | Conteúdo |
|---|---|
| `contract` | `ContractGenerationService`, `ContractGenerationRequestDTO`, item com ids e foto, `vehicleId`, colisão no `SIGNED`, `vehicleToken` e `document` na resposta |
| `driverstudent`, `driveroccupancy`, `unlinkedpassenger`, `familymatch`, `routepassenger` | consultas do item pelo id simples; alunos e ocupação filtrados pela van do contrato |
| `contracttemplate` | `ContractTemplateType`, `ContractTemplateStatus`, `ContractTemplateModel`, `ContractTemplateRepository`, `ContractTemplateService` (versão publicada, hash, HTML) |
| `contractdocument` | `ContractDocumentModel` (+ `TermsSnapshot`), `ContractDocumentStatus`, `ContractDocumentFailureCode`, `ContractDocumentRepository` (escritas condicionais do D16), `ContractDocumentService` (`createPending`, impressão, retry, ler PDF, resumo), `ContractPdfService` (HTML→PDF), `GenerateContractPdfJobHandler`, `ContractDocumentFailureListener`, `ContractDocumentRenderException`, `ContractDocumentEvent`, `ContractTermsSnapshotMapper`, `ContractSummaryMapper`, `ContractSummaryClause`, `ContractDocumentController`, DTOs |
| `job` | `JobType.GENERATE_CONTRACT_PDF`; `JobEvent.GaveUp` publicado pelo `JobService.moveToFailedJobs`; `FailedJobService.replayNow(token)` (D16). Mudanças aditivas, sem efeito nos tipos que já existem |
| `proposal` | aceite com corpo e geração, `resulting_contract_id`, `contractToken` nas visões e no `ProposalEvent.Accepted`, credenciais e endereços no envio e no aceite (D14) |
| `notification` | o `PROPOSAL_ACCEPTED` leva o `contractToken` nos dados; título e texto novos; `CONTRACT_DOCUMENT_READY` ao responsável quando o documento atrasou (D13) |
| `media` | `MediaSlot.CONTRACT_PDF` (`contract/document`, só PDF, `PRIVATE`), `MediaStoredEvent` e limpeza no rollback; nome do arquivo com extensão no `MediaResponder` (D9) |
| `shared.hash` | `Sha256`, usado pelo hash do template, pelo do PDF e pelo `/ID` do PDF |
| `shared.enums` | `AdjustmentPolicy` e `CancellationPolicy`, que saem de `proposal.enums`: são termos da proposta e do contrato, e a foto dos termos e o DTO de geração os carregam sem que `contract` e `contractdocument` dependam de `proposal` (regra 5) |

`MediaSlot` ganha um terceiro `Kind`, `PDF`, que aceita só `application/pdf` e usa o limite de tamanho dos documentos (`isDocument()` verdadeiro).

Entre `contract` e `contractdocument` há chamadas nos dois sentidos: a geração chama o documento, o `ContractService.update` lê o estado dele (D16), e o documento lê o contrato para autorizar e montar o resumo. Não há ciclo entre beans, porque o `ContractDocumentService` depende do `ContractRepository`, não do `ContractService`.

O `contractdocument` depende do `job` (enfileirar, `replayNow`, ouvir o `GaveUp`), e o `job` não conhece o `contractdocument`: o handler é achado pelo `JobHandlerRegistry`, e a desistência chega por evento. Um `JobHandlerRegistry` chamado pelo `JobService` criaria o ciclo `JobService → handler → ContractDocumentService → JobService`.

### D13 — Um push só no aceite: `PROPOSAL_ACCEPTED` anuncia o contrato; `CONTRACT_DOCUMENT_READY` só no atraso

Hoje o aceite manda `PROPOSAL_ACCEPTED` ao motorista, e a criação do admin manda `CONTRACT_CREATED` às duas partes. Se a geração também publicasse o `ContractCreatedEvent`, o motorista receberia os dois pushes no mesmo segundo, e o responsável receberia um aviso do que ele mesmo acabou de fazer.

**Como fica:**
- o `ProposalEvent.Accepted` ganha o `contractToken`, e o `ProposalService.accept` o publica depois de gravar o `resulting_contract_id`;
- o `NotificationEventListener.notifyProposalAccepted` manda ao motorista um push só, com `proposalToken` e `contractToken` nos dados;
- o título e o texto de `notification.proposal_accepted` mudam: "Proposta aceita, contrato gerado" e "O responsável aceitou a sua proposta e o contrato foi gerado. Ele aguarda as assinaturas." A partir do PR 5, todo aceite gera contrato, então não há texto condicional;
- o responsável não recebe push no aceite: ele está no app e vê o contrato na resposta do aceite;
- a geração não publica o `ContractCreatedEvent`, e o `CONTRACT_CREATED` continua só na criação pelo admin, em que nenhuma das partes agiu;
- o e-mail `proposal-accepted.html` segue o mesmo texto (5.11).

**O documento que atrasou chama o responsável de volta.** No caso normal, o PDF fica pronto em 1 a 2 s, com o responsável ainda na tela do contrato, e um push seria só ruído. Quando ele atrasa, a família já saiu do app. O `ContractDocumentEvent.Ready` leva `recoveredFromFailure` (o documento estava `FAILED`) e `late` (`rendered_at` mais de 60 s depois do `created_at`). Com um dos dois, o `NotificationEventListener` manda, depois do commit, `CONTRACT_DOCUMENT_READY` ao responsável, com o `contractToken` nos dados:
- título "Seu contrato está pronto";
- texto "Revise e assine o contrato com {nome do motorista}." O nome vem da foto.

O motorista não recebe esse push: quem assina primeiro é o responsável. O app ainda não navega por push (VAN-100): o push aparece pelo sistema, e o tipo desconhecido não abre tela.

**Rejeitado:**
- **Os dois pushes:** barulho para o motorista, e nenhum dos dois abre tela hoje (o app só navega no push do chat).
- **Só o `CONTRACT_CREATED`, com texto da proposta:** o motorista perderia o aviso de "proposta aceita" com o `proposalToken`, que a lista de notificações e as telas de proposta já entendem.

### D14 — Endereço pessoal das duas partes

O contrato qualifica as duas partes pelo endereço pessoal: é por ele que uma notifica ou cobra a outra, e uma ação contra a outra exige o endereço de quem é processado (CPC art. 319). O endereço de embarque é do aluno e pode não ser onde o responsável mora. Hoje o endereço pessoal é opcional para os dois:
- o responsável o informa antes de enviar a solicitação (`ContractReadinessPolicy`), mas pode apagá-lo depois (`DELETE` do endereço pessoal);
- o motorista termina o onboarding com a área de atendimento no lugar dele.

**Como fica:**
- **Envio da proposta:** depois das credenciais, o motorista sem endereço recebe 422 `proposal.driver_address_required`, antes de qualquer escrita.
- **Aceite, motorista:** `ProposalAcceptanceChange` ganha `DRIVER_ADDRESS_MISSING`, e a `ProposalAcceptancePolicy` o devolve quando o motorista não tem mais endereço. A resposta é o 409 `proposal.accept.stale`, como as credenciais.
- **Aceite, responsável:** depois do consentimento, o responsável sem endereço recebe 422 `proposal.accept.client_address_required`. É um dado dele, não uma mudança da proposta, por isso não é 409. O app já sabe pedir o endereço pela prontidão da solicitação.
- **Geração:** o `ContractDocumentService.createPending` lê os dois endereços numa consulta só, ainda no aceite, e falha (500, nada gravado) se algum sumir entre a conferência e a geração. A impressão lê só a foto, então não depende mais do endereço. O template não tem mais o caso sem endereço.

**Rejeitado: endereço obrigatório no onboarding do motorista.** Mudaria o fluxo de aprovação de quem já está aprovado. O envio da proposta é o primeiro momento em que o endereço é necessário.

### D15 — Decisões do texto v1 sem advogado

A revisão jurídica (D10 do spike) segue adiada. Cada ponto abaixo foi decidido agora e volta ao advogado antes do primeiro contrato real (R5, R14). Como a `V88` não foi aplicada em nenhum banco fora do QA, o próprio v1 recebe o texto, sem v2.

| Ponto | Decisão | Por quê |
|---|---|---|
| Motorista com CNPJ | O contratado é sempre a pessoa física: nome, CPF e "inscrito no CNPJ sob nº". Motorista que trabalha por uma LTDA fica fora até uma change própria, com razão social e representante | O cadastro só guarda o número do CNPJ, sem razão social. As credenciais conferidas (CNH, curso, certidão) são da pessoa. O MEI é a mesma pessoa, com o mesmo patrimônio |
| Foro | "Foro do domicílio do CONTRATANTE", sem cidade | O consumidor já pode processar em casa (CDC art. 101, I), e o foro eleito precisa ter ligação com o domicílio de uma parte (CPC art. 63, § 1º). Nomear a cidade fixaria um endereço que muda |
| Parcelas | São o preço do período dividido: devidas também nas férias e sem desconto por falta do aluno | É a maior fonte de disputa em transporte escolar |
| Atraso | Mais de 30 dias de atraso é justa causa: o motorista pode rescindir com aviso de 10 dias e cobrar o que venceu | Sem isso, o motorista que não recebe precisa dar o aviso de 30 dias do menu |
| Substituição | Van ou condutor substitutos, só temporários, com credenciais válidas e aviso prévio ao responsável | A van quebra; o contrato cita a placa |
| Responsabilidade | O motorista responde pelos danos aos alunos no transporte (Código Civil art. 734) | Já é lei; escrever é o lado conservador |
| LGPD | Os dados dos alunos são apagados no fim do contrato, salvo o que a lei manda guardar | Completa a cláusula do consentimento |
| Horários | O contrato fixa dias e trechos. O Anexo I mostra, por dia, o horário de embarque da ida e o da volta da proposta aceita. Uma cláusula diz que esses horários são os previstos no aceite e que o motorista pode ajustá-los pela rota, avisando pelo app, chegando antes do início do turno e saindo depois do fim | O responsável quer saber a que horas a van passa. O horário muda sempre que a rota muda (aluno novo): como previsto, o ajuste não exige aditivo com todas as famílias nem deixa o motorista em descumprimento por minutos |
| Alterações | Endereço, escola, dias ou trechos só mudam por aditivo aceito pelos dois; horário não | É o caminho da fase 8 |
| Qualificação | Nome, CPF, contato e "residente e domiciliado em" com o endereço, sem nacionalidade, estado civil, profissão ou RG | O foro é o do domicílio do CONTRATANTE, então a qualificação declara o domicílio. Os outros dados não são exigidos para o contrato valer, e a plataforma não os coleta (minimização da LGPD) |
| Estrutura | Cabeçalho com o número do contrato; quadro-resumo; cláusulas gerais com subitens; bloco de assinaturas (local: a cidade do responsável; data: a da geração; as partes com nome e CPF, sem linha para assinar, e a declaração de que assinam eletronicamente pela plataforma); Anexo I com uma ficha por aluno (nome, nascimento, escola, endereço de embarque) e a tabela dos dias com o horário da ida e da volta; Anexo II com as credenciais. O texto é gravado no PDF na ordem de leitura. Uma linha discreta "gerado pela plataforma Vanep", sem logo | Quem lê acha os termos no quadro, e um conflito cita o subitem. O PDF é gerado antes das assinaturas e não muda depois, então uma linha para assinar ficaria vazia para sempre; a prova é o registro da assinatura eletrônica. A página nunca termina num título, e a quebra não divide um subitem. A Vanep não é parte, então não assina nem aparece como marca. A ordem de leitura faz a cópia, a busca e o leitor de tela pegarem as frases inteiras |
| Multa da rescisão | Continua só para o responsável, no menu `NOTICE_30_DAYS_WITH_FEE` | Decisão de produto; o risco está no R14 |

### D16 — Estado do documento, falha e nova tentativa

```
            commit do aceite
                  │
                  ▼
   ┌────────▶ PENDING ──── o job gravou o PDF ───▶ READY  (final; a fase 4 parte daqui)
   │              │                                  ▲
   │       a fila desistiu                           │
   │   (erro permanente, tentativas                  │
   │    esgotadas ou job preso)                      │
   │              ▼                                  │
   └── retry ── FAILED ──── replay automático ───────┘
     do admin                deu certo
```

**No banco** (`V88`):
- `check (status in ('PENDING', 'READY', 'FAILED'))`;
- `check ((status = 'READY') = (pdf_media_id is not null and pdf_sha256 is not null and rendered_at is not null))`;
- `check ((status = 'FAILED') = (failure_code is not null and failed_at is not null))`;
- `check (pdf_sha256 is null or pdf_sha256 ~ '^[0-9a-f]{64}$')`;
- `render_job_token varchar(32) not null`, o token do job da impressão;
- índice parcial `(status) where status <> 'READY'`, para o filtro do admin.

No model, a foto, o template e o contrato continuam `updatable = false`. O ciclo de vida só muda por três escritas condicionais, cada uma devolvendo quantas linhas mudou:
- `markReady`, no repositório (`where status <> 'READY'`);
- o `UPDATE` do `ContractDocumentFailureListener` para `FAILED` (`where status = 'PENDING'`), dentro de um savepoint (abaixo);
- `markPending`, no repositório (`where status = 'FAILED'`, com o novo `render_job_token`).

O `CHECK` garante a forma; as escritas condicionais garantem as transições. **Rejeitado: trigger** que recusa mudar um documento `READY`. O projeto não usa triggers, e as duas garantias acima já cobrem.

**O handler classifica a falha** (`ContractDocumentRenderException`, com o `failure_code`):

| Falha | `failure_code` | Tipo |
|---|---|---|
| hash do template diferente do registro | `TEMPLATE_CHANGED` | permanente (`PermanentJobFailureException`) |
| erro do Thymeleaf ou do renderizador, foto sem campo | `RENDER_FAILED` | permanente |
| arquivo recusado pelo slot (tamanho, tipo) | `RENDER_FAILED` | permanente |
| documento ou contrato que não existe mais | — | permanente, sem documento para marcar |
| IO ou disco do `StorageService` | `STORAGE_FAILED` | transitória: nova tentativa |
| qualquer outra exceção, job preso recuperado | `UNKNOWN` | transitória |

**`JobType.GENERATE_CONTRACT_PDF`:** 3 tentativas na fila (backoff 5 s, até 1 min) e, depois, replay pelo `failed_jobs` em 10 min, 1 h, 6 h e 24 h. Uma falha permanente não tem replay automático.

**Quando a fila desiste, o documento vira `FAILED`.** O `JobService.moveToFailedJobs` passa a publicar `JobEvent.GaveUp(type, token, payload, failure, permanent)`. É uma mudança aditiva e genérica na fila: vale para todo tipo, e quem não escuta não percebe. O `ContractDocumentFailureListener` (`@EventListener`, na mesma transação) filtra `GENERATE_CONTRACT_PDF`, faz o `UPDATE` condicional para `FAILED` com o `failure_code` da exceção e grava o log. O `failed_jobs` e o `FAILED` são confirmados juntos.
- A transação do handler já foi desfeita quando o `JobWorker` chama `failPermanently` ou `registerFailedAttempt`. Por isso não há trava segurada e o listener não precisa de transação própria.
- **Rejeitado: `REQUIRES_NEW` dentro do handler.** O handler segura a trava da linha do documento. Uma transação nova atualizando a mesma linha esperaria a de fora, que está suspensa esperando por ela: um deadlock até o timeout da trava.
- **O listener não lança exceção.** Se lançasse, a mudança para o `failed_jobs` voltaria, o job ficaria `PROCESSING` e o `recoverStuckJobs` o repetiria sem fim. Ele captura, grava um log `ERROR` e deixa o documento como está.
- **O `UPDATE` roda dentro de um savepoint**, em JDBC pela `Session`, e não por um método do repositório. No PostgreSQL, um comando que falha deixa a transação inteira abortada, e o commit seguinte também falharia, levando junto a mudança para o `failed_jobs`. O savepoint faz um erro de SQL desfazer só essa escrita, e nunca a mudança para o `failed_jobs`. Por isso essa transição não existe no repositório: é o listener quem a escreve, e os testes dela são os dele.
- **A trava só é esperada quando o documento ainda está `PENDING`.** O `UPDATE` filtra pelo estado, então não espera a trava de um `retry` do admin, que só segura documentos `FAILED`. Assim não há deadlock entre a trava do `contract_document` e a do `failed_jobs`.

**Nunca `PENDING` para sempre.** Todo caminho termina:

| Caminho | Fim |
|---|---|
| deu certo | `READY` |
| erro permanente | `failPermanently` → `GaveUp` → `FAILED` |
| erro transitório até esgotar | `registerFailedAttempt` → `GaveUp` → `FAILED` |
| worker morreu no meio | `recoverStuckJobs` conta a tentativa → esgota → `GaveUp` → `FAILED` |
| replay depois do `FAILED` | dá certo → `READY`, ou falha → continua `FAILED`, sem novo log de alerta |
| worker fora do ar | `PENDING` enquanto ele estiver parado; e-mail e push também param. O CD confere o worker no deploy |

**Rejeitado: varredura de `PENDING` antigo.** O pedido entra no commit do aceite, então o único jeito de sobrar um `PENDING` sem job é apagar a linha da fila à mão.

**Alerta: só log por enquanto.** A transição `PENDING → FAILED` grava `ERROR contract_document_failed contract=<token> code=<failure_code>`, uma vez por documento, com um `TODO(VAN-126)` no listener. **Rejeitado: e-mail para a equipe.** Sem uma caixa monitorada e com o SMTP também passando pela fila, não seria um alerta de verdade. O alerta entra com a observabilidade (VAN-85, VAN-126).

**Gerar de novo:** `POST /api/contracts/{token}/document/retry`, com `hasAuthority('update_contract')`.
1. Trava o documento. Sem documento → 404 `contract.document.not_found`.
2. `READY` → 409 `contract.document.already_ready`.
3. `PENDING` (o job ainda está na fila) → 409 `contract.document.render_in_progress`.
4. `FAILED` → `FailedJobService.replayNow(renderJobToken)`, método novo e genérico: devolve à fila a linha do `failed_jobs` com o mesmo token, o ciclo de tentativas completo do tipo e `permanent` desligado. No sucesso, o `completeJob` já apaga a linha (`clearFailure`). Sem linha no `failed_jobs`, enfileira um job novo. Depois, `markPending` com o token do job. Responde 202 com o `document`.
5. Se o `FailedJobReplayer` e a rota correrem juntos, o índice único de `jobs.token` impede o job duplicado, e a rota responde 409 `contract.document.render_in_progress`.

A tela do admin (selo, filtro e botão) é a VAN-125. Até lá, a rota é usada direto.

**Assinar exige `READY`.** O `ContractService.update` recusa a transição para `SIGNED` de um contrato com documento fora de `READY` (409 `contract.document.not_ready`), antes da colisão do D4. A fase 4 só manda à Autentique um documento `READY`. **Cancelar** é aceito em qualquer estado do documento. O contrato do admin, sem documento, não muda.

**O job imprime mesmo depois do cancelamento ou da remoção do contrato.** O documento é a prova do que foi aceito e vale também para um contrato cancelado.

**O que a família vê** (vanep-mobile, change `contract-generation`): `PENDING` mostra "Gerando o documento…", libera as cláusulas em destaque e desabilita "Revisar e assinar", com consulta automática por cerca de 30 s. `FAILED` diz que a equipe Vanep já está resolvendo e que o combinado não muda. Não há botão de tentar de novo para a família (D13 traz o aviso de documento pronto). **Rejeitado: tentar de novo pelo app.** A família não conserta disco nem template; um botão que falha de novo só gera frustração.

## Desvios do texto do spike

| Spike | Esta change | Por quê |
|---|---|---|
| `contract_template.body` no banco, `DRAFT` editável, publicação pelo admin | texto no repositório, banco com versão, status e hash; sem `DRAFT`; publicar é PR + migration | D2 |
| `contract_document.template_version` | `contract_template_id` (FK) | a FK garante que a versão existe e dá o tipo junto |
| "As tabelas do núcleo nunca ganham coluna nova" | `contract.vehicle_id` e `contract_item.snapshot` | a VAN-57 depende da van no contrato (D7); a foto no item é o R14 da fase 2, previsto pelo próprio spike na fase 3 (D6) |
| A5: autorização como colunas no `driver`/`vehicle` | `SchoolTransportCredentialService` da `driver-credentials-review` (VAN-86) | o onboarding já coleta e o admin revisa os documentos; a separação pessoa/van foi uma change própria (D5) |
| Nenhuma proposta sai sem as credenciais em dia | sai quando o que falta só depende da revisão da Vanep; o aceite espera | a demora da fila de revisão não custa a família ao motorista; o que depende dele continua barrando, para nenhuma família esperar por quem não vai agir (D5) |
| A6: storage durável na fase 3 | volume persistente da VPS que já existe; provedor externo numa task própria | o volume já sobrevive ao deploy; o Firebase exige o plano Blaze (R3) |
| Ponto de embarque diferente do endereço do dependente | fora | VAN-99, perto do aditivo (fase 8) |
| Consentimento LGPD "em três momentos" (pergunta jurídica 5) | só no aceite, nesta change | é o momento em que os dados completos vão ao motorista; cadastro e solicitação ficam para quando o jurídico responder |
| D3 e D5: o documento nasce "na mesma transação" do aceite | a foto e a versão do template nascem na transação; o PDF e o hash, num job logo depois, com estado no documento | a prova é a foto, e o PDF é uma função determinística dela; a impressão fora do aceite não deixa uma falha do renderizador bloquear os aceites, e a fase 4 já precisa desse estado (D3, D16) |

## Risks / Trade-offs

| # | Risco | Mitigação |
|---|---|---|
| **R1** | A suíte roda em H2 sem Flyway: o índice de uma versão publicada por tipo, o `CHECK` da foto e a migração dos itens não são exercitados nos testes, e o registro do v1 não existe no banco de teste | Os testes criam o registro do template; o teste do hash (D2) cobre a edição do arquivo; o QA da regra 55 confere os índices, os `CHECK`s (inclusive os do estado do documento) e a `V87` contra o PostgreSQL |
| **R2** | A rota passa a fazer `join` por id: a escola ou a cidade removidas pelo admin tiram o aluno da rota de um contrato `ACTIVE` | Era o comportamento de antes (associação com soft delete). Só o admin remove escola e cidade, e raramente |
| **R3** | O PDF assinado é prova jurídica e fica no disco da VPS, sem réplica | O volume já é persistente fora do container. A VAN-98, obrigatória antes do primeiro contrato real, leva o slot `CONTRACT_PDF` para um provedor externo (o `StorageService` já é a interface; a troca é uma classe nova, D11 da `media-file-upload`). Até lá, backup do volume no runbook de deploy |
| **R4** | O renderizador falha num template ou num dado inesperado: o contrato existe, mas a família não consegue revisar nem assinar até alguém agir | O aceite não depende mais do renderizador (D3). A falha vira `FAILED` com log, replay automático e `retry` do admin (D16). Testes do v1 com propostas de um e de vários dependentes, com e sem taxa de reserva, nomes com acentos e endereços longos; o QA aceita propostas reais do seed e força cada falha |
| **R5** | O texto v1 não passou por advogado (D10 do spike em aberto) | Recomendações provisórias, sempre o lado mais conservador para o responsável; rodapé "modelo provisório"; o E2 é pré-requisito do primeiro contrato real, não do código. Uma versão nova é PR + migration |
| **R14** | A multa do menu `NOTICE_30_DAYS_WITH_FEE` só vale para o responsável. Multa só para o consumidor é candidata a cláusula abusiva (CDC art. 51), e o STJ já inverteu multa contra o fornecedor em contrato de adesão (Tema 971) | Mantida por decisão de produto. Vai ao advogado com os pontos do D15; uma versão nova é PR + migration |
| **R6** | Os números das migrations colidem com outra branch, e o Flyway sem `outOfOrder` recusa subir uma versão abaixo da última aplicada | Já aconteceu: a pilha usava `V82`/`V83`, e a `main` recebeu `V82`, `V84`, `V85` e `V86` enquanto ela estava aberta (a `V83` ficou vaga de propósito, pelo mesmo motivo). Esta change usa `V87` e `V88`, com a `main` em `V86`. Rodar `make check-migrations` e reconfirmar na `main` e nas branches remotas antes de cada merge com migration, e fazer o merge dos PRs 1 e 3 logo depois do rebase final |
| **R7** | O PR 1 mexe em consultas de cinco pacotes (`contract`, `routepassenger`, `driveroccupancy`, `driverstudent`, `unlinkedpassenger`/`familymatch`), algumas criadas pela VAN-57 | Os testes atuais dessas consultas ficam como regressão (1.3), e o PR 1 lista as consultas tocadas no corpo do PR |
| **R8** | O documento fica `PENDING` mais do que 1 a 2 s: render a frio no primeiro job depois de o worker subir, worker reiniciando, fila cheia | O app mostra "Gerando o documento" com consulta automática e, depois, "Está demorando mais que o normal"; o push `CONTRACT_DOCUMENT_READY` chama a família de volta (D13). O QA mede o tempo do aceite até o `READY`, a quente e a frio |
| **R9** | **Pendência para o merge dos PRs 4 e 5.** O PR 4 recusa a proposta do motorista sem endereço pessoal (422), e o app do motorista não pede esse endereço. O PR 5 exige `{"childDataConsent": true}` no corpo do aceite, e o app da `main` aceita sem corpo (400); também recusa o responsável sem endereço (422). O app também precisa tratar o `document.status` (D16): até a versão que o trata, um documento `PENDING` apareceria como pronto | Não trava o desenvolvimento, só os merges. A change `contract-generation` do vanep-mobile (#216 a #227) cobre os três pontos e o estado do documento, e as duas pilhas entram juntas na `main`. O PR 4 entra na `main` junto com a versão do app do motorista que pede o endereço; o PR 5, com a que mostra a caixa de consentimento, manda o campo e leva o responsável sem endereço ao cadastro dele (como o PR 12 da fase 2 com a VAN-78). As mensagens dizem o que falta |
| **R10** | Duas propostas aceitas para o mesmo dependente geram dois contratos `AWAITING_SIGNATURES` que travam o dependente até o admin cancelar um | É o comportamento desenhado (D4). A fase 5 retira as concorrentes na assinatura; até lá, o admin cancela |
| **R11** | O resumo usa textos do `MessageSource`, que podem ser editados depois da publicação | Chaves por versão do template; a regra está no comentário do arquivo de mensagens e no `qa.md`. A prova é o PDF, não o resumo |
| **R12** | O alvará municipal é opcional em todo lugar (`driver-credentials-review`): numa cidade que o exige, um motorista sem ele gera contrato | O v1 traz a cláusula em que o motorista declara cumprir a regulamentação local da cidade onde presta o serviço (pergunta jurídica 4 do spike). A exigência por cidade, mantida pelo admin e conferida pela cidade de embarque ou da escola, entra numa change própria quando as cidades de lançamento estiverem definidas |
| **R13** | Quem lê só o tipo `CONTRACT_CREATED` não fica sabendo do contrato gerado no aceite | O `PROPOSAL_ACCEPTED` leva o `contractToken`: quando o app ganhar a tela de contrato (VAN-46, VAN-63), o toque abre o contrato por ele. A lista de notificações mostra o texto novo |
| **R15** | Um documento `FAILED` passa despercebido: não há observabilidade, e o log `ERROR` só é visto por quem procura | O filtro `documentStatus=FAILED` da lista do admin e o log com marcador fixo (`contract_document_failed`). O alerta entra com a VAN-126 (depois da VAN-85), e a tela com a VAN-125. Antes do primeiro contrato real, o runbook de operação inclui conferir o filtro |
| **R16** | O `GaveUp` e o `replayNow` mexem na fila de outra feature (VAN-106/107), que todo e-mail e todo push usam | Mudanças aditivas: um evento publicado sem ouvinte para os outros tipos e um método novo. A suíte da fila (`JobServiceTest`, `FailedJobServiceTest`, `JobWorkerTest`) fica como regressão, e o QA da `async-job-queue` roda de novo. Avisar quem fez a fila no PR 5 |
| **R17** | O render passa a rodar no `vanep-worker`, com 25% da RAM, e frio a cada reinício dele | O PDF é pequeno (~15 KB, 3 páginas) e sai um por vez. O QA mede a memória do worker (`docker stats`) numa rajada de aceites e o primeiro render depois de subir |
| **R18** | O worker morre entre gravar o arquivo e o commit: o `AFTER_ROLLBACK` não roda e o arquivo fica órfão | Já vale para todo `store`. O arquivo é pequeno, e a próxima tentativa grava outro com outra chave. A limpeza de órfãos fica com a VAN-98 (storage externo) |

## Migration Plan

| Migration | PR | Conteúdo |
|---|---|---|
| **V87** | 1 | `contract_item.snapshot jsonb`: preenche a foto de todos os itens (inclusive removidos) a partir de `dependent`, `school`, `city` e `state`; `set not null`; `check (snapshot ?& array['version', 'dependent', 'school', 'pickup'])`. `contract.vehicle_id bigint references vehicle (id)` com índice parcial. Comments |
| **V88** | 3 | `contract_template` (único parcial um `PUBLISHED` por tipo; único `(contract_type, version)`; insere `CONTRACT` v1 `PUBLISHED` com o `resource_path` e o SHA-256 do arquivo do PR). `contract_document` (único `contract_id`; FKs para `contract`, `contract_template` e `media_file`; `status`, `pdf_media_id` e `pdf_sha256` anuláveis, `rendered_at`, `render_job_token`, `failure_code`, `failed_at`, com os `CHECK`s do D16; `check (terms_snapshot ?& array['version', 'contractToken', 'client', 'driver', 'vehicle', 'credentials', 'items', 'terms', 'proposal', 'consent', 'generatedAt'])`; índice parcial do estado). Comments |

A `main` está em `V86`. As duas migrations ainda não foram aplicadas fora de bancos de QA e de desenvolvimento, então a `V88` recebe o estado do documento no lugar, sem migration nova. Num banco local que já tinha a pilha com a numeração antiga: renomear as linhas `82`/`83` do `flyway_schema_history` para `87`/`88` (o checksum não muda) e aplicar uma vez as da `main` com `flyway:migrate -Dflyway.outOfOrder=true`. Um banco de QA descartável é recriado.

Nenhuma migration aplicada é editada (regra 2). Nenhuma permissão nova (D9).

**Rollback:** as duas migrations só acrescentam. Voltar o código antes do PR 5 mantém o aceite sem contrato, como na fase 2.

**Seed:** uma família própria (Fernanda Dias, com telefone, endereço pessoal e o dependente Pedro) recebe uma proposta da Helena e a aceita pelo mesmo `ProposalService.accept`, deixando um contrato `AWAITING_SIGNATURES` com documento `PENDING`, que o worker imprime logo depois (com o worker ligado no profile local, fica `READY` em segundos). É uma família nova porque os roteiros de QA mais antigos usam a família da Ana e os outros motoristas, e um contrato em andamento travaria os dependentes deles. Os motoristas do seed ganham endereço pessoal (D14). O seeder pula com log se as credenciais da Helena não valem; o seed da proposta da Ana também passa a pular quando algo depende do motorista, em vez de derrubar o boot. Os documentos e a CNH aprovados do seed vêm da `driver-credentials-review`. O Gustavo ganha uma segunda van (`VAN2B35`) com a vistoria enviada com arquivo e ainda não revisada, para uma proposta com ela mostrar o aceite esperando a revisão; a primeira van dele continua com tudo aprovado, e os roteiros que escolhem a van pela ordem de criação não mudam.

## Rollout — grafo de dependência e plano de PRs

```
main
 └─ VAN-31/spec-contract-generation          (só a change do openspec)
      └─ VAN-31/1-item-snapshot-and-vehicle
           └─ VAN-31/2-pdf-rendering
                └─ VAN-31/3-template-and-document
                     └─ VAN-31/4-credentials
                          └─ VAN-31/5-generation-on-accept
                               └─ VAN-31/6-document-http
```

| PR | Conteúdo | Depends on | Parallel with |
|---|---|---|---|
| 0 | `VAN-31/spec-contract-generation`: só `openspec/changes/contract-generation/` | — | — |
| 1 | `V87`; item com ids simples e foto (model, mapper, consultas da rota, ocupação, alunos, aluno sem vínculo e colisão, `createItem`, seeder); `contract.vehicle_id`, `vehicleToken` e alunos e ocupação por van; colisão na transição para `SIGNED` (D4) | 0 | — |
| 2 | Dependência do renderizador e fonte; `ContractPdfService` com o teste do E4; `MediaSlot.CONTRACT_PDF`; `MediaStoredEvent` e limpeza no rollback | 1 | — |
| 3 | `V88`; registro do template (enums, model, repositório, `ContractTemplateService` com hash e HTML); `contract-v1.html`; `ContractDocumentModel` com a foto, o estado do documento (D16) e o repositório com as escritas condicionais; testes do v1 renderizado em PDF a partir de fotos de exemplo | 2 | — |
| 4 | Credenciais no envio (422 só com o que é do motorista; o que está em revisão deixa sair), nas visões (`awaitingCredentials`, `pendingCredentials`) e no aceite (409 `proposal.accept.driver_pending`), pelo `SchoolTransportCredentialService` com `inReview`; endereço do motorista no envio (422) e no aceite (`DRIVER_ADDRESS_MISSING`); seed do endereço dos motoristas | 3 | — |
| 5 | `ContractGenerationService`, `ContractDocumentService.createPending`, `ContractTermsSnapshotMapper`; aceite com `childDataConsent` e endereço do responsável, colisão no aceite, `resulting_contract_id`, `contractToken` nas visões; na fila, `GENERATE_CONTRACT_PDF`, `JobEvent.GaveUp` e `replayNow`; `GenerateContractPdfJobHandler`, `ContractDocumentFailureListener`, push `CONTRACT_DOCUMENT_READY`; `SIGNED` só com o documento `READY`; e-mail; seed | 4 | — |
| 6 | `GET /document` com o nome do arquivo e o 409 fora de `READY`, `GET /summary` em qualquer estado, `document` com `status` na resposta do contrato; `POST /document/retry` e o filtro `documentStatus` da lista do admin; extensão no nome de toda mídia; mensagens do resumo; segurança | 5 | — |

**Pilha linear**, como na fase 2: cada branch nasce da anterior e aponta para ela como `--base`. Todas as changes de que esta depende já estão na `main`, então nenhum PR espera outra change.

**Tamanho:** o teto é de cerca de 1.000 linhas por PR, contando os testes, o script e o `qa.md`, como na fase 2. O PR 3 carrega o texto do v1 (HTML longo, mas não é código). O PR 5 é o maior: se passar muito do teto, a impressão por job (o `GenerateContractPdfJobHandler`, o listener da falha, as mudanças na fila e os testes deles) sai para um PR próprio entre o 5 e o 6, e o PR 5 deixa o documento `PENDING` com o job enfileirado.
