## Context

Ver `proposal.md` (Why) e `specs/student-detail-data/spec.md`.

O que já existe:

- **Item do pedido** (`ServiceRequestItemModel`): tem `dependentId`, `schoolId`, `days` e um snapshot com o nome e a data de nascimento do dependente, o nome da escola e o bairro, a cidade e a UF do embarque. A visão do motorista já traz o primeiro nome e a idade (`ServiceRequestMapper.ageOn`); a do responsável, o nome completo e a data de nascimento.
- **Item da proposta** (`ProposalItemModel`): tem só `dependentId` e a agenda (`ScheduleSlotResponseDTO`: dia, trecho, turno e horário). O `ProposalMapper` já recebe o `ServiceRequestModel` e já tem um caminho para o responsável (`toClientResponse`) e outro para o motorista (`toDriverResponse`). O nome sai do snapshot do item do pedido (`requestedNamesOf`).
- **Item do contrato** (`ContractItemModel`): tem `schoolId`, o endereço de embarque completo, a agenda e um snapshot com o nome e a data de nascimento do dependente. `ContractResponseDTO` é um DTO só para o responsável, o motorista e o admin. O `ContractService` não sabe quem está vendo, só se mostra os detalhes do admin.
- **Endereços:** `SchoolModel.addressId`, `DependentModel.addressId` e `AddressService.toResponsesByIds(Collection<Long>)`, que já busca vários endereços numa consulta.
- **Tolerância:** `DriverModel.waitToleranceMinutes`. Hoje só sai no perfil do motorista.
- **Idade:** o mesmo cálculo está no `ServiceRequestMapper.ageOn` e no `FamilyMatchMapper.ageOn`. A data de hoje vem de `LocalDate.now(TripService.SERVICE_ZONE)`.

## Goals / Non-Goals

**Goals:**
- Uma consulta de pedido, proposta ou contrato continua com um número fixo de selects, qualquer que seja o número de itens (regra 17).
- A visão do motorista antes do aceite continua sem o nome completo e sem o endereço completo do dependente.

**Non-Goals:**
- Guardar o endereço da escola ou a tolerância no item ou no contrato.
- Mudar quem pode ver cada endpoint.

## Decisions

### D1. O endereço da escola é lido da escola, não do snapshot

O item guarda o `schoolId`, e a escola é um lugar público que pode mudar de endereço (mudança de sede, correção do cadastro). Mostrar o endereço atual é o que serve para o detalhe.

**Alternativa:** guardar o endereço no snapshot do item. Exige migrar os snapshots que já existem e mostraria um endereço velho depois de uma correção.

**Como:** `SchoolService.findAddressesBySchoolIds(Collection<Long>)` devolve `Map<Long, AddressResponseDTO>` (id da escola → endereço). Faz uma consulta de projeção `(id, addressId)` no `SchoolRepository` e chama `AddressService.toResponsesByIds`. Como `AddressModel.city → CityModel.state → StateModel.country` são todos `EAGER`, `AddressRepository.findAllById` dispararia um select extra por cidade distinta; por isso, `AddressRepository` ganha `findWithCityByIdIn(Collection<Long>)` com `join fetch` de cidade, estado e país, usada pelo `AddressService.toResponsesByIds`. Assim são de fato duas consultas, qualquer que seja o número de escolas ou cidades distintas (melhorando também as listas existentes de escolas, dependentes e clientes). As três visões usam essa busca.

### D2. A proposta lê escola e embarque do item do pedido do mesmo dependente

A proposta responde a um pedido, e o item da proposta corresponde ao item do pedido com o mesmo `dependentId`. O `ProposalMapper` troca o mapa de nomes (`requestedNamesOf`) por um mapa `dependentId → ServiceRequestItemModel`. Do item do pedido saem o nome, o primeiro nome, a data de nascimento, o nome da escola, o `schoolId`, o bairro, a cidade e a UF.

Item da proposta sem item do pedido correspondente (`dependentId` ausente ou sem par no pedido) traz os campos novos nulos de forma defensiva, substituindo o `Objects.requireNonNull` atual. Já quando o dependente é removido por soft-delete, o `ServiceRequestItemModel` (id plano) e o token (query nativa) continuam resolvendo, mas `pickupAddress` vem nulo porque a projeção JPQL de endereço respeita `@SoftDelete`.

### D3. O embarque completo na proposta é o endereço atual do dependente, e só para o responsável

O snapshot do pedido guarda só o bairro, a cidade e a UF, porque é o que o motorista pode ver antes do aceite. O endereço que vai para o contrato é o endereço atual do dependente, copiado na geração (`ContractService.copyPickupAddress`). O responsável vê esse mesmo endereço no detalhe da proposta: é o dele, e é o que vai valer.

**Como:** o `ProposalService` busca em lote o `addressId` dos dependentes da proposta (projeção no `DependentRepository`) e os endereços pelo `AddressService.toResponsesByIds`. Só faz isso no caminho do responsável. No do motorista, o campo é nulo.

### D4. A idade vai só para o motorista na proposta, e para todos no contrato

Na proposta, a separação entre as duas visões já existe e já esconde dados do motorista (nome completo). A idade segue a mesma separação: o responsável não precisa dela no detalhe, e o motorista precisa.

No contrato, o DTO é um só e a consulta não sabe quem está vendo. Esconder a idade do responsável exigiria passar quem está vendo por todos os caminhos do contrato (consulta, lista do admin, contratos do vínculo, atualização, restauração). Não há o que proteger: o responsável já recebe a data de nascimento do próprio dependente no pedido. A idade vai para todos, e o app não mostra para o responsável.

**Como:** o cálculo vai para `br.com.vanep.shared.time.PersonAges.ageOn(LocalDate birthDate, LocalDate today)`, que devolve nulo quando `birthDate == null` ou `birthDate.isAfter(today)` (preservando a guarda mais segura já testada no `FamilyMatchMapper`). O `ServiceRequestMapper` e o `FamilyMatchMapper` passam a usar essa classe, e os dois `ageOn` duplicados saem (regra 32). O contrato usa a data de nascimento do próprio snapshot. A proposta usa a do snapshot do item do pedido. A data de hoje continua vindo do serviço, no fuso `TripService.SERVICE_ZONE`, e é passada ao mapper.

### D5. A tolerância é lida do motorista na hora

A tolerância é uma configuração do motorista, que vale para todos os alunos dele e muda quando ele quiser. Não está nos termos do contrato. A janela que o app mostra é o horário de embarque do trecho de ida mais a tolerância. O app faz essa conta, e o back manda só o número.

**Como:** o `ContractMapper` lê `getWaitToleranceMinutes()` do motorista do vínculo (`contract.clientDriver.driver`), que a consulta já carrega para o nome do motorista. O `ProposalMapper` lê do motorista do vínculo da proposta (`proposal.clientDriver.driver`), já presente no contexto de persistência pelo carregamento do pedido/proposta. Como `wait_tolerance_minutes` é nullable no banco, quando o motorista não configurou tolerância o campo vem nulo (e o app mostra só o horário de embarque, sem janela). O `DataSeeder.seedDrivers` passa a preencher uma tolerância padrão (5 minutos) nos motoristas de seed (incluindo backfill quando nulo) para as telas de dev e QA aparecerem completas. O teste de N+1 da lista de propostas confere que o número de consultas permanece constante.

**Alternativa:** guardar a tolerância no contrato. Seria migration e mudança dos termos, fora do escopo.

### D6. Campos planos, no padrão de cada DTO

`ContractItemResponseDTO` e `ServiceRequestDriverItemResponseDTO` já usam campos planos para a escola e o embarque. Os campos novos seguem o mesmo padrão (`schoolAddress`, `dependentAge`, `pickupStateUf`, `pickupNeighborhood`, …), e o endereço usa o `AddressResponseDTO` que a API já devolve em dependente e escola. No contrato, `pickupStateUf` vem direto de `ContractItemModel.Snapshot.Pickup.stateUf()` (já persistido no snapshot, sem consulta extra), alinhando o embarque do contrato ao do pedido e da proposta para o app formatar `Cidade/UF` com um componente único.

### Plano de PR

Um PR só, em uma única branch a partir da `main`, levando a pasta do openspec junto com a implementação. O código produtivo fica dentro do teto de ~600 linhas e 10 arquivos novos da regra 41 (~200 linhas produtivas e 1 arquivo novo, `PersonAges`), e os campos novos das três visões dependem da mesma busca de endereços e do mesmo cálculo de idade, fazendo sentido juntos para o app.

| Fase | Conteúdo | Depende de | Paralela com |
|---|---|---|---|
| PR 1 | Busca em lote do endereço das escolas; `PersonAges`; pedido do motorista; contrato; proposta | — | — |

```
main ─ PR 1
```

## Risks / Trade-offs

- [O motorista muda a tolerância e a janela dos contratos em vigor muda junto] → É o comportamento de hoje na operação. Tornar contratual é outra change.
- [O endereço completo vazar para o motorista na proposta] → `pickupAddress` só é montado no caminho do responsável. Um teste de mapper e um teste de controller do motorista conferem que ele vem nulo.
- [N+1 ao buscar escolas, cidades e endereços item a item] → Busca em lote com `join fetch` de cidade/estado/país (D1, D3), provada com `SqlStatementCounter` no `NPlusOneRepositoryAuditTest` (com cidades distintas por linha para escolas, pedidos do motorista, contratos e propostas) e com `make audit-n-plus-one-suite`.
- [Conflito com a pilha da VAN-33 no `ServiceRequestMapper` e nas visões do pedido] → Esta change entra antes, e a pilha da VAN-33 é rebaseada depois do merge.

## Migration Plan

Nada a migrar. Os campos são novos e os clientes que não os leem continuam iguais. Para desfazer, basta reverter o PR.
