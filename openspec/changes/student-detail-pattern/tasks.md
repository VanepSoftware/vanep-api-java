> **Padrão do aluno: dados do detalhe.** Esta change entra num PR só, a partir da `main`, junto com esta pasta do openspec. Ver o plano no fim do `design.md`. A chave do Genwork (`VAN-144`) vai no título e na branch (regra 47).

> [!IMPORTANT]
> **Sem migration e sem endpoint novo.** Só entram campos novos nas respostas. O motorista nunca recebe o endereço completo do dependente na proposta (D3).

## Preparação

- [x] Ler `constitution.md` inteiro antes de qualquer trabalho (`openspec/rules.md` regra 1)
- [x] Revisar `proposal.md`, `design.md` e `specs/student-detail-data/spec.md`
- [x] Atualizar a `main` local (`git pull`)
- [x] Pegar a chave da task no Genwork (VAN-144) e atualizar a descrição dela com o escopo desta change
- [x] Branch `VAN-144/student-detail-pattern` a partir da `main`, com `openspec/changes/student-detail-pattern/`

## 1. Endereço da escola e idade

> Order: test → repository → service

- [x] 1.1 Testes do `PersonAgesTest` (unitário): anos completos, aniversário no dia, véspera do aniversário, 29 de fevereiro, data de nascimento no futuro e data de nascimento nula
- [x] 1.2 Criar `br.com.vanep.shared.time.PersonAges.ageOn` (devolvendo nulo quando `birthDate == null || birthDate.isAfter(today)`); o `ServiceRequestMapper` e o `FamilyMatchMapper` passam a usá-lo, e os dois `ageOn` duplicados saem. `PersonAgesTest`, `ServiceRequestMapperTest` e `FamilyMatchMapperTest` verdes
- [x] 1.3 Testes do `AddressServiceTest` (se aplicável) e `SchoolServiceTest` para `findAddressesBySchoolIds`: várias escolas, escola sem endereço fora do mapa, lista vazia sem consulta
- [x] 1.4 `AddressRepository.findWithCityByIdIn` (com `join fetch` de cidade, estado e país) usada por `AddressService.toResponsesByIds`, projeção `(id, addressId)` no `SchoolRepository` e `SchoolService.findAddressesBySchoolIds` (D1). Testes 1.3 verdes
- [x] 1.5 Probe no `NPlusOneRepositoryAuditTest`: a busca de endereços de 1 e de N escolas, cada uma com endereço e cidade próprios, faz o mesmo número de selects; `make audit-n-plus-one` verde
- [x] 1.6 Atualizar `DataSeeder.seedDrivers` para preencher `waitToleranceMinutes` padrão (5 minutos) nos motoristas de seed (e backfill quando ausente; `SchoolSeeder` já cria endereço para a escola de seed)

## 2. Pedido do motorista

> Order: test → service → mapper → response DTO

- [x] 2.1 Testes do `ServiceRequestMapperTest` e do `DriverServiceRequestControllerTest`: o item do motorista traz `schoolAddress` (consulta, lista e recusa); escola sem endereço traz nulo; os campos antigos não mudam
- [x] 2.2 `schoolAddress` no `ServiceRequestDriverItemResponseDTO`; o `ServiceRequestService` busca os endereços das escolas dos itens em lote e passa ao mapper, na consulta, na lista e na recusa do motorista. Testes 2.1 verdes
- [x] 2.3 Probe no `NPlusOneRepositoryAuditTest` para `ServiceRequestService.findPageForDriver` com pedidos diferentes, cada um com escola, endereço e cidade próprios; `make audit-n-plus-one` verde

## 3. Contrato

> Order: test → service → mapper → response DTO

- [x] 3.1 Testes do `ContractMapperTest`: item com `schoolAddress`, `dependentAge` (a partir do snapshot, na data passada) e `pickupStateUf` (a partir de `snapshot.pickup().stateUf()`); resposta com `driverWaitToleranceMinutes` do motorista do vínculo (inclusive nulo quando não configurado); data de nascimento nula traz idade nula
- [x] 3.2 Testes do `ContractServiceTest` e do `ContractControllerTest`: a consulta pelo responsável, pelo motorista e pelo admin trazem os novos campos; a lista do admin, os contratos do vínculo, a atualização e a restauração também; os campos antigos não mudam
- [x] 3.3 `schoolAddress`, `dependentAge` e `pickupStateUf` no `ContractItemResponseDTO`, `driverWaitToleranceMinutes` no `ContractResponseDTO`; o `ContractService` busca os endereços das escolas de todos os itens em lote e passa a data de hoje no fuso `TripService.SERVICE_ZONE` (D4, D5, D6). Testes 3.1 e 3.2 verdes
- [x] 3.4 Probe no `NPlusOneRepositoryAuditTest` para a lista do admin e os contratos do vínculo com escolas e cidades diferentes por contrato; `make audit-n-plus-one` verde

## 4. Proposta

> Order: test → repository → service → mapper → response DTO

- [x] 4.1 Testes do `ProposalMapperTest`:
    - **responsável:** item com `schoolName`, `schoolAddress`, bairro, cidade, UF e `pickupAddress`; `dependentAge` nulo;
    - **motorista:** item com `schoolName`, `schoolAddress`, bairro, cidade, UF e `dependentAge`; `pickupAddress` nulo;
    - **as duas visões:** `driverWaitToleranceMinutes` do motorista do vínculo (inclusive nulo quando não configurado); item sem item do pedido correspondente traz os campos novos nulos.
- [x] 4.2 Testes do `ClientProposalControllerTest` e do `DriverProposalControllerTest` para o envio, a consulta, a lista de propostas do pedido e as respostas de aceite, recusa, ajuste e retirada: os campos de cada visão; o motorista nunca recebe `pickupAddress`; os campos antigos não mudam
- [x] 4.3 Projeção `(id, addressId)` no `DependentRepository`; o `ProposalService` busca em lote os endereços dos dependentes só no caminho do responsável e os endereços das escolas nos dois (D3)
- [x] 4.4 O `ProposalMapper` troca `requestedNamesOf` por um mapa `dependentId → item do pedido` e monta os campos novos do `ProposalResponseDTO.Item` e `driverWaitToleranceMinutes` (D2, D4, D5). Testes 4.1 e 4.2 verdes
- [x] 4.5 Probe no `NPlusOneRepositoryAuditTest` para a lista de propostas de um pedido crescendo nas duas direções: mais alunos (cada um com escola, endereço e cidade próprios) e mais versões da proposta no mesmo pedido; `make audit-n-plus-one` verde

## 5. Fechamento

- [x] 5.1 `make lint` + `make audit-n-plus-one-suite` + suíte completa (`./mvnw verify`)
- [x] 5.2 QA da regra 55, registrado no `qa.md` e em `scripts/qa/student-detail-pattern/`:
    - **pedido do motorista:** escola com e sem endereço; a visão do responsável não muda;
    - **contrato:** consultado pelas duas partes e pelo admin; tolerância alterada pelo motorista aparece na consulta seguinte; terceiro sem vínculo continua 403;
    - **proposta:** vista pelo responsável e pelo motorista, com dois irmãos de escolas diferentes; dependente sem endereço; outro motorista e outro responsável continuam barrados.
- [x] 5.3 Avisar a change do vanep-mobile dos campos novos
