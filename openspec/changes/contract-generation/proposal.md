## Why

A fase 2 (`service-request-proposal`) fechou a negociação, mas o aceite da proposta para no acordo: a proposta vira `ACCEPTED`, a solicitação `CONVERTED`, e nenhum contrato nasce. O contrato continua sendo criado só pelo admin, e o `proposal.resulting_contract_id` nunca é gravado.

Esta change é a **fase 3 do spike de Propostas e Contratos** (VAN-31). Ela faz o aceite gerar o contrato na mesma transação (D3 do spike), a partir de um template versionado, guardando a foto dos termos e a versão do template (D5). O PDF e o SHA-256 dele são impressos por um job logo depois do commit, e o documento tem um estado (`PENDING`, `READY`, `FAILED`). Com isso, o fluxo vai de ponta a ponta até o documento pronto que a fase 4 manda para a assinatura (Autentique).

Ela também fecha o que o contrato gerado precisa para não depender do cadastro vivo: o item do contrato passa a guardar a foto do que foi contratado (R14 da fase 2), e o contrato passa a saber a van, que a VAN-57 (`driver-students-family`, já na `main`) deixou para esta change.

## What Changes

- **O aceite gera o contrato:** `POST /api/clients/me/proposals/{token}/accept` cria, na mesma transação, o contrato em `AWAITING_SIGNATURES`:
  - os termos da proposta aceita (período, total, parcelas, vencimento);
  - um item por dependente, com a escola e o endereço de embarque exato do cadastro naquele momento e uma cópia da agenda da proposta;
  - a van da proposta;
  - o documento.

  A proposta guarda o contrato que gerou (`resulting_contract_id`). As duas visões da proposta ganham `contractToken`. O vínculo continua `PENDING` até a assinatura (fase 4)
- **Consentimento parental (LGPD art. 14):** o aceite passa a exigir `childDataConsent: true` no corpo. Sem ele, 400 e nada muda. É nesse momento que o endereço exato e os dados completos da criança vão para aquele motorista. A data do consentimento fica na foto dos termos, e o contrato tem a cláusula. **BREAKING** para o app, que hoje aceita sem corpo
- **Endereço pessoal das duas partes:** o contrato qualifica o responsável e o motorista pelo endereço pessoal, que hoje é opcional para os dois.
  - **No envio:** o motorista sem endereço recebe 422 (`proposal.driver_address_required`).
  - **No aceite:** o responsável sem endereço recebe 422 (`proposal.accept.client_address_required`); o motorista que apagou o dele depois do envio dá 409.

  **BREAKING** para os dois lados do app, que precisam pedir o endereço antes (R9)
- **Vaga do dependente no aceite:** se um dependente já tem o mesmo (dia, trecho) num contrato `SIGNED`, `ACTIVE` ou `SUSPENDED`, o aceite é recusado (409) e nada muda. A mesma conferência passa a valer quando o admin move um contrato para `SIGNED`
- **Credenciais escolares no envio e no aceite (A5):**
  - **No envio:** a proposta não sai se falta algo que depende do motorista, um documento ausente, recusado ou vencido (422, com `code` e `failedCredentials`). Se o que falta só espera a revisão da Vanep, ela sai.
  - **Nas visões e nas listas:** a proposta diz se o aceite espera as credenciais (`awaitingCredentials`). O motorista vê quais (`pendingCredentials`); o cliente não.
  - **No aceite:** as credenciais são conferidas de novo. Faltando alguma, o aceite espera (409 `proposal.accept.driver_pending`) e a proposta continua aberta.
  - **No contrato:** o número e a validade delas entram no texto.

  Os documentos e a avaliação das credenciais vêm da change `driver-credentials-review` (VAN-86), já na `main`: esta change só chama o `SchoolTransportCredentialService`
- **Template do contrato versionado (`contract_template`):** o texto vive no repositório, um arquivo por versão. O banco guarda o tipo, a versão, o status (uma `PUBLISHED` por tipo) e o SHA-256 do arquivo; um arquivo que não bate com o hash não gera contrato. O modelo v1 é escrito com as recomendações provisórias de "Pontos jurídicos" do spike, porque a revisão jurídica (D10) segue adiada:
  - o motorista como pessoa física, com o CNPJ só como inscrição;
  - parcelas devidas também nas férias e sem desconto por falta;
  - multa de mora de 2% e juros de 1% ao mês;
  - arrependimento de 7 dias;
  - rescisão pelos menus da proposta, com o atraso de mais de 30 dias como justa causa para o motorista;
  - substituição temporária da van ou do condutor, com credenciais válidas;
  - responsabilidade do motorista pelos danos no transporte;
  - LGPD, com a exclusão dos dados no fim do contrato;
  - alterações só por aditivo;
  - aceite da assinatura eletrônica;
  - a Vanep como plataforma, e não como parte;
  - o foro do domicílio do responsável
- **Documento do contrato (`contract_document`):** um por contrato gerado (o contrato criado pelo admin não tem), com:
  - a versão do template e a foto dos termos (`terms_snapshot`: partes, van, credenciais, itens, termos e consentimento), gravadas no commit do aceite;
  - o PDF (HTML→PDF, fonte ≥ 12, acentos corretos) e o SHA-256 dele, impressos pelo job `GENERATE_CONTRACT_PDF` no worker logo depois, a partir só da foto e da versão gravadas;
  - o estado: `PENDING` (imprimindo), `READY` (pronto, final) ou `FAILED` (a fila desistiu).

  Nada é regenerado do cadastro vivo, e um documento `READY` nunca é impresso de novo. O PDF fica num slot privado de mídia, no volume persistente que a API já usa (A6)
- **Falha da impressão:** uma falha do renderizador não desfaz o aceite nem bloqueia os próximos. O job tenta de novo; quando a fila desiste, o documento vira `FAILED`, com log. O replay automático e a rota `POST /api/contracts/{token}/document/retry` do admin o levam a `READY`. O admin acha os documentos com falha por `GET /api/contracts?documentStatus=FAILED`. A tela do admin é a VAN-125 e o alerta, a VAN-126
- **Assinar exige o documento pronto:** o `PATCH` do admin para `SIGNED` recusa (409 `contract.document.not_ready`) o contrato com documento fora de `READY`; cancelar continua livre
- **Leitura do documento pelas partes:**
  - `GET /api/contracts/{token}/document` devolve o PDF, com o nome do arquivo `contrato-<responsável>-<motorista>-<ano>.pdf`, só com o documento `READY` (409 `contract.document.not_ready` antes disso);
  - `GET /api/contracts/{token}/summary` devolve o resumo em qualquer estado do documento "O que você está contratando" (valores, parcelas, vencimento, multa, reajuste, rescisão e arrependimento, com as cláusulas que limitam direitos em destaque, CDC art. 54 §4º).

  Os dois servem o responsável e o motorista do contrato, mais o admin com `show_contract`. O `GET /api/contracts/{token}` ganha `vehicleToken` e o bloco `document`, com o `status` e o `pdfSha256` só em `READY`
- **O item do contrato se basta (R14):**
  - `contract_item` troca as associações com dependente, escola e cidade por ids simples e ganha a foto (`snapshot`) do dependente, da escola e da cidade;
  - a leitura do contrato vem da foto, então um contrato encerrado nunca perde um item quando o cadastro é removido;
  - o contrato criado pelo admin também grava a foto, e os itens que já existem ganham a foto na migration
- **Van do contrato:** `contract.vehicle_id`, gravado na geração a partir da proposta e nulo no contrato criado pelo admin. A lista de alunos e a ocupação por van da VAN-57 passam a usá-lo: o aluno de um contrato com van aparece só nela, e o de um contrato sem van continua aparecendo em todas
- **Um aviso só ao motorista:** o push `PROPOSAL_ACCEPTED` da VAN-18 passa a dizer que a proposta foi aceita e o contrato foi gerado, e leva o `contractToken` junto do `proposalToken`. O responsável não recebe push, porque foi ele quem aceitou. A geração não publica o `ContractCreatedEvent`: o `CONTRACT_CREATED` continua só para o contrato criado pelo admin. Se o PDF atrasar (ficou pronto depois de uma falha ou mais de 60 s depois do aceite), o responsável recebe `CONTRACT_DOCUMENT_READY`, "Seu contrato está pronto"
- **Antes da fase 4:** o contrato gerado fica em `AWAITING_SIGNATURES`, sem caminho de assinatura. O admin o move pelo `PATCH /api/contracts/{token}` que já existe

**Fora de escopo:**

- Assinatura (Autentique, `ContractSignatureGateway`, colunas de assinatura no documento, prazo de 48 h): fase 4
- Retirada das solicitações concorrentes dos mesmos dependentes: fase 5
- **Ponto de embarque diferente do endereço do dependente:** fica para a VAN-99, perto do aditivo (fase 8). O contrato continua copiando o endereço do dependente
- **Storage externo para o PDF (Firebase ou S3):** VAN-98, obrigatória antes do primeiro contrato real (R3 do `design.md`)
- Publicação de versão do template pelo admin. Uma versão nova é arquivo + migration
- Aditivo e renovação (`contract_type` `AMENDMENT` e `RENEWAL` existem no enum, mas sem modelo publicado): fase 8
- Documento vencido durante um contrato em vigor: fase 8
- Comissão na visão do motorista: fase 9
- Tela de contratos no painel do admin: VAN-125 (aqui saem só as rotas)
- Alerta automático do documento com falha: VAN-126, depois da observabilidade (VAN-85); aqui, só log

## Capabilities

### New Capabilities

- `contract-generation`: o aceite da proposta gera o contrato em `AWAITING_SIGNATURES` na mesma transação, com consentimento parental, conferência de vaga do dependente e ligação proposta → contrato.
- `contract-template`: modelo de contrato versionado, com uma versão publicada por tipo e integridade conferida pelo hash do texto.
- `contract-document`: foto imutável dos termos, PDF e SHA-256 do contrato gerado, impressos por job com o estado do documento, a nova tentativa, e o download pelas partes.
- `contract-summary`: o resumo "O que você está contratando", com as cláusulas que limitam direitos em destaque.
- `contract-item-snapshot`: o item do contrato guarda ids simples e a foto do dependente, da escola e da cidade, e o contrato é lido a partir dela.
- `contract-vehicle`: o contrato sabe qual van presta o serviço.
- `proposal-school-transport-credentials`: o envio exige que o motorista tenha feito a parte dele nas credenciais de transporte escolar, as visões mostram se o aceite espera por elas, e o aceite exige todas valendo.
- `contract-signed-slot-conflict`: mover um contrato para `SIGNED` confere a colisão de horário dos dependentes, como a criação e a restauração já fazem.

### Modified Capabilities

Nenhuma em `openspec/specs/`. A `contract-core` e a `service-request-proposal` ainda não foram arquivadas, então não há spec base para delta delas. Ao arquivar:
- a `contract-generation` completa o requisito de aceite da `proposal`, que hoje não cria contrato;
- a `proposal-school-transport-credentials` acrescenta pré-condições ao envio e ao aceite da `proposal`;
- a `contract-item-snapshot` substitui as associações do item na `contract-core`;
- a `contract-signed-slot-conflict` estende a regra de colisão da `contract-schedule`.

## Impact

- **Schema:**
  - `V87`: `contract_item.snapshot` com a foto dos itens existentes; `contract.vehicle_id`;
  - `V88`: `contract_template` com o v1 publicado, e `contract_document` com o estado da impressão.

  A `main` está em `V86` (a `V83` ficou vaga de propósito), e o Flyway não aceita migration fora de ordem. Rodar `make check-migrations` e reconfirmar os números antes de cada merge (R6)
- **Pacotes novos:**
  - `br.com.vanep.contracttemplate`: modelo, repositório, serviço de template e de PDF;
  - `br.com.vanep.contractdocument`: modelo, repositório, serviço, controller e DTOs do documento e do resumo
- **Pacotes alterados:**
  - `contract`: geração, item com ids e foto, van, colisão no `SIGNED`;
  - `proposal`: aceite com consentimento e geração, credenciais no envio e no aceite, `contractToken`;
  - `routepassenger`, `driveroccupancy`, `driverstudent`, `unlinkedpassenger` e `familymatch`: consultas do item por id, e alunos e ocupação filtrados pela van do contrato;
  - `media`: slot `CONTRACT_PDF` (só PDF), limpeza do arquivo no rollback e nome do arquivo com extensão no download;
  - `job`: tipo `GENERATE_CONTRACT_PDF`, evento `JobEvent.GaveUp` quando a fila desiste e `FailedJobService.replayNow`, aditivos;
  - `notification`: o `PROPOSAL_ACCEPTED` leva o `contractToken` e ganha o texto do contrato gerado; tipo novo `CONTRACT_DOCUMENT_READY`;
  - `seed`: proposta aceita com contrato gerado e endereço pessoal dos motoristas
- **Dependência nova:** renderizador HTML→PDF (o fork mantido do OpenHTMLtoPDF, sobre PDFBox) e uma fonte de licença livre embutida no jar
- **API:**
  - **BREAKING:** `POST /api/clients/me/proposals/{token}/accept` exige corpo com `childDataConsent: true` e o endereço pessoal do responsável (422);
  - as visões da proposta ganham `contractToken`;
  - `GET /api/contracts/{token}` ganha `vehicleToken` e `document` (`status`, `templateType`, `templateVersion`, `pdfSha256`, `generatedAt`);
  - novas `GET /api/contracts/{token}/document` (PDF, só `READY`) e `GET /api/contracts/{token}/summary`;
  - novas rotas do admin: `POST /api/contracts/{token}/document/retry` e o filtro `documentStatus` em `GET /api/contracts`;
  - o `PATCH /api/contracts/{token}` para `SIGNED` passa a exigir o documento `READY`;
  - **BREAKING:** `POST /api/drivers/me/service-requests/{token}/proposals` passa a responder 422 quando falta uma credencial que depende do motorista ou o endereço pessoal dele;
  - as visões da proposta e o resumo dela nas listas de solicitações ganham `awaitingCredentials` e, só para o motorista, `pendingCredentials`;
  - todo download de mídia passa a ter a extensão no nome do arquivo;
  - os erros novos desta change saem pela `ApiProblemException` (`code` igual à chave da mensagem, VAN-89), e também os dois antigos do aceite, `proposal.expired` e `proposal.accept.stale`; os outros que já existem ficam como estão
- **Changes de que depende, todas já na `main`:**
  - **`driver-credentials-review` (VAN-86):** o `SchoolTransportCredentialService` usado pelo PR 4 e gravado na foto;
  - **`driver-students-family` (VAN-57):** consultas novas sobre o item do contrato, que o PR 1 passa ao id simples (R7);
  - **`fcm-push` (VAN-18):** o push `PROPOSAL_ACCEPTED` passa a anunciar o contrato gerado
- **App (vanep-mobile, change `contract-generation`, #216 a #227):** trata o estado do documento (gerando, demorando, falhou, pronto) e só libera revisar e assinar com `READY`. As duas pilhas entram juntas na `main` (R9)
- **Task:** VAN-31 no Genwork (`[Contract e Proposal - 3] Geração do contrato`); relacionadas: VAN-125 (tela do admin) e VAN-126 (alerta)
