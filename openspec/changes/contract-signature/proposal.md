## Why

A fase 3 (`contract-generation`) gera o contrato no aceite e imprime o PDF, mas o contrato para em `AWAITING_SIGNATURES`: nenhuma das partes assina, e só o admin o move para `SIGNED` pelo `PATCH /api/contracts/{token}`. O app mostra "Em breve" nos botões de assinar e recusar.

Esta change é a **fase 4 do spike de Propostas e Contratos** (VAN-32). Ela leva o documento `READY` à Autentique, deixa as duas partes assinarem em ordem (o responsável primeiro, o motorista por último, D7), recebe o resultado e move o contrato para `SIGNED` pelo caminho que a fase 3 já deixou pronto (documento `READY` e vaga dos dependentes). Também traz a recusa pelo app, o prazo de 48 h por parte e os avisos.

As 26 decisões da integração (S1 a S26) estão no **Spike — Assinatura de Contratos**, seção "Integração com a Autentique (fase 4)", fechadas em 03/12/2026. Este documento cita cada uma pelo número.

## What Changes

- **Interface do provedor (S1):** `ContractSignatureGateway`, desenhada pelo que a Vanep precisa: criar o documento com dois signatários em ordem, ler o estado dele, cancelá-lo e baixar os arquivos finais. A primeira implementação é a Autentique (GraphQL, upload multipart). Os testes usam uma implementação falsa: nenhum teste chama a Autentique (regra 50).
- **Sandbox por ambiente (S7):** `AUTENTIQUE_SANDBOX` liga o `sandbox: true` no dev e no QA. O profile `prod` recusa subir com o sandbox ligado. Por agora existe uma conta só, a gratuita, para o desenvolvimento local (S8).
- **Liga-desliga:** a feature flag `CONTRACT_SIGNATURE`, desligada por padrão e gravada em cada contrato no aceite (VAN-169). Desligada, nenhum contrato novo é enviado, e um contrato cujo envio nunca foi pedido fica como na fase 3, inclusive o `PATCH` do admin para `SIGNED`; o que já foi enviado vai até o fim pelas regras normais (D3). Produção sobe desligada até ter conta da Autentique, o Profissional Anual e a VAN-98; o dev local e o QA ligam.
- **Envio para assinatura (S10):** quando o documento fica `READY`, o job `SEND_CONTRACT_FOR_SIGNATURE` cria o documento na Autentique com:
  - o PDF gerado pela Vanep;
  - o responsável e o motorista, nessa ordem (`sortable`);
  - cada um identificado pelo e-mail da conta, sem telefone (S5);
  - a recusa desligada na Autentique (`refusable: false`, S19);
  - uma trava de segurança de prazo (`deadline_at`, S20).

  Ele guarda o id do documento e o link de cada parte. Fora do app, o link só chega pelo e-mail da Autentique; SMS e WhatsApp nunca são usados (S5).
- **Link de assinatura no app (S18):** `GET /api/contracts/{token}/signature-link` devolve o link só para quem está na vez de assinar. O app o abre no navegador do sistema (S2).
- **Webhook (S11, S12):** `POST /api/webhooks/autentique`, público, fora do filtro de token, com o HMAC SHA-256 do corpo conferido no cabeçalho `x-autentique-signature`. A rota grava o evento uma vez (`event.id` único), responde 200 na hora e enfileira `RECONCILE_CONTRACT_SIGNATURE`. Ignora evento de sandbox quando o sandbox está desligado, e o contrário.
- **Reconciliação, um caminho só (S11, S13, S14):** o job lê o estado atual do documento na Autentique e anda a máquina de estados a partir dele, sem depender da ordem dos eventos:
  - grava quando cada parte assinou;
  - com as duas assinaturas, baixa o `assinado.pdf` e o `certificado.pdf`, que tem a assinatura digital (S16, D13), e move o contrato para `SIGNED`;
  - se outro contrato do mesmo dependente assinou antes, cancela com o motivo "vaga já preenchida" (S15).

  A varredura de prazos usa a mesma reconciliação para o contrato sem notícia há mais de 6 h. É a consulta de reserva caso o webhook se perca.
- **Recusa pelo app (S19):** `POST /api/contracts/{token}/refuse` com um motivo de uma lista fechada e um texto curto quando o motivo é "Outro".
  - **Quem recusa:** a família só antes de assinar; o motorista a qualquer momento antes de assinar.
  - **Efeito:** a recusa cancela o contrato e, por job, o documento na Autentique.
  - **Antes de recusar ou cancelar:** a API consulta a Autentique, para não derrubar um contrato já assinado. O mesmo vale para o cancelamento pelo admin.
  - **Quem vê o motivo:** a outra parte vê o motivo da lista. O texto do "Outro" só sai para o admin.
- **Prazo de 48 h por parte (S20):** a varredura de prazos cancela o contrato quando o prazo da parte da vez acaba. O responsável conta a partir do envio; o motorista, a partir da assinatura do responsável. Uma nova negociação começa com uma nova solicitação (S21).
- **Admin (S22):** com a assinatura ligada, o `PATCH` para `SIGNED` passa a ser recusado para contrato com documento (409 `contract.signature.required`): a prova tem de ser a assinatura. Cancelar continua liberado; com documento, cancela também na Autentique. O admin pode mandar para assinatura um contrato cujo envio falhou ou que nunca foi enviado; contratos anteriores à assinatura ligada nunca são enviados sozinhos.
- **Avisos (S23):**
  - ao motorista, um push quando o responsável assina ("Contrato aguardando sua assinatura"). O e-mail desse passo é o da própria Autentique;
  - às duas partes, push e e-mail quando o contrato é assinado ("Contrato assinado") ou cancelado ("Contrato cancelado", com o motivo). Na recusa, só a outra parte é avisada (D11).
- **Resposta do contrato:** o `GET /api/contracts/{token}` ganha o bloco `signature`:
  - o estado da assinatura, quando cada parte assinou e o prazo de quem está na vez;
  - se o contrato caiu, o motivo do cancelamento e o motivo da recusa;
  - o texto do "Outro" só para o admin.

**Fora de escopo:**

- Ativação na data de início e retirada das solicitações e contratos concorrentes dos mesmos dependentes: fase 5. Até lá, um contrato `AWAITING_SIGNATURES` concorrente cai quando a assinatura termina (S15) ou pelo prazo.
- Arrependimento de 7 dias, rescisão, aditivo e renovação: fase 8.
- "Prazo acabando" e lembretes: fase 10. A Autentique tem `reminder`, mas ele não entra agora.
- Exigir o CPF do signatário e a leitura completa (`configs.cpf`, `scrolling_required`, S6): ficam atrás de configuração, desligados, até o experimento dizer se o plano gratuito os aceita. Ligar é configuração, não código.
- Conta de produção da Autentique e o Profissional Anual (S8, S25): antes do primeiro contrato real, junto da VAN-98 e da revisão jurídica.
- Telas do app: change própria no vanep-mobile, a partir do estudo "Estudo · Assinatura do contrato (VAN-32)" no artefato "Vanep — Telas Mobile".

## Capabilities

### New Capabilities

- `contract-signature-gateway`: interface do provedor de assinatura, implementação da Autentique, sandbox por ambiente e segredos.
- `contract-signature-request`: envio do documento `READY` para assinatura, ordem dos signatários, links por parte e a rota do link.
- `contract-signature-webhook`: recebimento autenticado e idempotente dos eventos da Autentique.
- `contract-signature-reconciliation`: leitura do estado do documento no provedor e o que ela muda no contrato (assinaturas, conclusão, vaga tomada, arquivos finais), pelo webhook e pela varredura.
- `contract-refusal`: recusa pelo app, com motivos por papel e o que cada um vê.
- `contract-signature-deadline`: o prazo de 48 h por parte e o cancelamento quando ele acaba.
- `contract-signature-notifications`: os avisos de vez de assinar, assinado e cancelado.

### Modified Capabilities

- `job-queue`: o agendador passa de 2 para 3 threads, por causa da varredura de assinatura (D9).

A `contract-generation` ainda não foi arquivada. Ao arquivar, esta change estende:
- a transição para `SIGNED` (`contract-signed-slot-conflict`): ela passa a ser do provedor para contrato com documento;
- o `contract-document`: o documento ganha a parte da assinatura.

## Impact

- **Schema:** `V90`:
  - `contract_document` ganha as colunas da assinatura e do cancelamento: provedor, id do documento, sandbox, links e ids das assinaturas, envio, assinaturas, conclusão, arquivos finais, motivo do cancelamento, motivo e texto da recusa;
  - tabela nova `signature_webhook_event`.

  A `main` está em `V89`; reconfirmar o número antes do merge (`make check-migrations`).
- **Pacotes novos:**
  - `br.com.vanep.signature`: gateway, adaptador da Autentique, config, DTOs do provedor;
  - `br.com.vanep.contractsignature`: serviço de assinatura, recusa, prazos, reconciliação, jobs, controller da rota do link e da recusa, controller do webhook, DTOs.
- **Pacotes alterados:**
  - `contract`: `ContractService` recusa o `PATCH` para `SIGNED` de contrato com documento e expõe a transição interna usada pela reconciliação; `ContractResponseDTO` ganha `signature`;
  - `contractdocument`: model, repositório (escritas condicionais da assinatura) e o ouvinte do `Ready` que enfileira o envio;
  - `job`: tipos `SEND_CONTRACT_FOR_SIGNATURE`, `RECONCILE_CONTRACT_SIGNATURE` e `CANCEL_SIGNATURE_DOCUMENT`;
  - `config.SchedulingConfig`: 3 threads no agendador, para a varredura de assinatura (prazos e consulta de reserva) não atrasar as outras;
  - `notification`: tipos `CONTRACT_AWAITING_DRIVER_SIGNATURE`, `CONTRACT_SIGNED` e `CONTRACT_CANCELLED`, e os e-mails;
  - `media`: slots `CONTRACT_SIGNED_PDF` e `CONTRACT_PADES_PDF`, privados e só PDF;
  - `auth.config.SecurityConfig`: cadeia própria, pública, para o webhook.
- **Configuração** (`.env` e `.env.example`, regra 4):
  - `AUTENTIQUE_API_URL`, `AUTENTIQUE_API_TOKEN`, `AUTENTIQUE_WEBHOOK_SECRETS`;
  - `AUTENTIQUE_SANDBOX`, `AUTENTIQUE_REQUIRE_CPF`, `AUTENTIQUE_SCROLLING_REQUIRED`;
  - `VANEP_SIGNATURE_DEADLINE` (padrão `PT48H`), `VANEP_SIGNATURE_RECONCILE_AFTER` (padrão `PT6H`), `VANEP_SIGNATURE_SWEEP_LIMIT` (padrão `5`), `VANEP_SIGNATURE_SWEEP_INTERVAL` (padrão `PT1M`).
- **API:**
  - novas `GET /api/contracts/{token}/signature-link`, `POST /api/contracts/{token}/refuse`, `POST /api/contracts/{token}/signature/retry` (admin), `GET /api/contracts/{token}/document/signed` (o PDF assinado, para as partes e o admin) e `POST /api/webhooks/autentique`;
  - o `GET /api/contracts/{token}` e a lista ganham `signature`;
  - o `PATCH /api/contracts/{token}` para `SIGNED` responde 409 `contract.signature.required` para contrato com documento;
  - erros novos pela `ApiProblemException` (regra 57).
- **Dependência nova:** nenhuma. O cliente GraphQL é um `RestClient` com corpo multipart, como o `PlacesClient`; o HMAC usa o `javax.crypto` da JDK.
- **Experimento E3:** roda dentro do PR 2 contra o sandbox real. Ele fecha as perguntas de "O que ainda não se sabe" do spike de assinatura: webhook no sandbox, cancelamento de documento, `configs.cpf` no gratuito, link na resposta com signatário por e-mail, e acesso aos arquivos finais. As respostas vão para o `design.md` (seção "Respostas do experimento") antes do PR 3.
- **App (vanep-mobile, change própria):**
  - troca o "Em breve" de assinar e recusar;
  - abre o link no navegador do sistema;
  - mostra "Confirmando sua assinatura" ao voltar;
  - trata o bloco `signature`.

  Esta change não quebra o app atual: os campos são novos, e o `PATCH` do admin não é chamado pelo app.
- **Changes de que depende, todas já na `main`:** `contract-generation` (VAN-31, documento `READY` e transição para `SIGNED`), `async-job-queue` (VAN-106/107, fila), `fcm-push` (VAN-18) e a VAN-89 (`ApiProblemException`).
- **Task:** VAN-32 no Genwork (`[Contract e Proposal - 4] Assinatura do contrato`).
