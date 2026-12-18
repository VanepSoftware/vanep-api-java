## Why

No app, o aluno de um pedido, de uma proposta ou de um contrato vai virar uma linha com o nome, que abre o detalhe do aluno naquele contexto. Em todos os contextos o detalhe tem a mesma ordem: escola, embarque, dias e trechos, e depois o que é próprio do contexto. Hoje os itens que a API devolve não trazem tudo o que esse detalhe mostra: falta o endereço da escola em todos, a idade do aluno na proposta e no contrato do motorista, o embarque na proposta e a tolerância de espera do motorista, de onde sai a janela de embarque.

O refactor das telas precisa entrar antes da ativação do contrato (VAN-33), e esta change não depende dela.

## What Changes

- **Pedido, visão do motorista:** cada item ganha o endereço da escola (`schoolAddress`), lido da escola na hora da consulta.
- **Proposta:** cada item ganha:
  - `schoolName` e `schoolAddress`;
  - `pickupNeighborhood`, `pickupCityName` e `pickupStateUf`, iguais aos do item do pedido;
  - `pickupAddress`, o endereço completo de embarque, só para o responsável. É o endereço atual do dependente, o mesmo que o contrato copia ao ser gerado. O motorista recebe nulo, como já acontece com o nome completo antes do aceite;
  - `dependentAge`, só para o motorista. O responsável recebe nulo.
- **Proposta:** a resposta ganha `driverWaitToleranceMinutes`, a tolerância de espera do motorista.
- **Contrato:** cada item ganha `schoolAddress`, `dependentAge` e `pickupStateUf`, para as duas partes e para o admin.
- **Contrato:** a resposta ganha `driverWaitToleranceMinutes`.
- Todos os campos são novos e não quebram os clientes atuais (o app e o admin).

**Fora de escopo:**

- Listas (contratos, dependentes, alunos do motorista): já têm o que as telas usam.
- Pedidos do responsável (`GET /api/clients/me/service-requests` e `/{token}`): o responsável não abre o detalhe do aluno a partir do pedido. No formulário do pedido, o detalhe (R2a) usa o cadastro do dependente, que já traz a escola com endereço e o endereço de embarque. Depois do envio, o aluno abre o detalhe pela proposta.
- Valor por aluno: o valor é do contrato inteiro.
- Horário de chegada à escola: não é guardado.
- Detalhe do aluno para o auxiliar: depende das features de rota e viagem.
- Tornar a tolerância de espera parte do contrato: seria mudança de tabela.
- Telas do app: change própria no vanep-mobile, a partir do estudo "Padrão do aluno" no artefato "Vanep — Telas Mobile".

## Capabilities

### New Capabilities

- `student-detail-data`: os dados do detalhe do aluno nos itens do pedido do motorista, da proposta e do contrato, e o que cada parte recebe.

### Modified Capabilities

Nenhuma em `openspec/specs/`. A `service-request-proposal` e a `contract-generation` ainda não foram arquivadas. Ao arquivar, esta change estende as visões do pedido, da proposta e do contrato definidas nelas.

## Impact

- **Schema:** nenhuma migration.
- **Endpoints:** nenhum novo. Mudam as respostas de:
  - `GET /api/drivers/me/service-requests`, `GET /api/drivers/me/service-requests/{token}` e `POST /api/drivers/me/service-requests/{token}/decline` (itens);
  - as rotas de proposta do responsável (`/api/clients/me/...`) e do motorista (`/api/drivers/me/...`, incluindo o envio);
  - `GET /api/contracts/{token}`, `GET /api/contracts` (admin), `GET /api/client-drivers/{token}/contracts`, `PATCH /api/contracts/{token}` e `POST /api/contracts/{token}/restore`.
- **Pacotes alterados:**
  - `address`: consulta com `join fetch` de cidade, estado e país em `AddressRepository` para `AddressService.toResponsesByIds` (elimina N+1 também nas listas de escolas, dependentes e clientes);
  - `school`: busca em lote do endereço de várias escolas;
  - `servicerequest`: `ServiceRequestDriverItemResponseDTO`, `ServiceRequestMapper` e `ServiceRequestService`;
  - `proposal`: `ProposalResponseDTO`, `ProposalMapper` e `ProposalService`;
  - `contract`: `ContractItemResponseDTO`, `ContractResponseDTO`, `ContractMapper` e `ContractService`;
  - `dependent`: projeção em lote do `addressId` dos dependentes no `DependentRepository`;
  - `seed`: `DataSeeder.seedDrivers` preenchendo `waitToleranceMinutes` padrão (5 minutos) para dev;
  - `shared`: o cálculo da idade, que hoje está duplicado no `ServiceRequestMapper` e no `FamilyMatchMapper`.
- **Clientes:** o vanep-mobile passa a ler os campos novos nas telas do padrão do aluno. O admin (vanep-frontend) não precisa mudar.
- **Conflito com a VAN-33:** a pilha `VAN-33/*` também mexe no `ServiceRequestMapper` e nas visões do pedido. Esta change entra antes e a pilha é rebaseada em cima dela.
