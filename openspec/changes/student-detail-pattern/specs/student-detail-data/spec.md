## Purpose

Define os dados do aluno que a API devolve nos itens do pedido do motorista, da proposta e do contrato, para o app montar o detalhe do aluno em cada contexto, e o que cada parte pode receber.

## ADDED Requirements

### Requirement: Endereço da escola nos itens
Os itens do pedido na visão do motorista, os itens da proposta (nas duas visões) e os itens do contrato SHALL trazer `schoolAddress` com o endereço atual da escola do item. O endereço MUST ser lido da escola na hora da consulta, não de uma cópia guardada no item. Quando a escola não tem endereço, ou o item não tem escola, `schoolAddress` SHALL ser nulo.

#### Scenario: Motorista abre um pedido
- **WHEN** o motorista consulta um pedido cujo item é de um aluno de uma escola com endereço
- **THEN** o item traz `schoolAddress` com a rua, o número, o bairro, a cidade e a UF da escola

#### Scenario: Escola muda de endereço depois do pedido
- **WHEN** o endereço da escola é alterado depois que o pedido foi enviado
- **THEN** o item do pedido, da proposta e do contrato traz o endereço novo

#### Scenario: Escola sem endereço
- **WHEN** a escola do item não tem endereço cadastrado
- **THEN** o item traz `schoolAddress` nulo e a resposta continua 200

### Requirement: Escola e embarque nos itens da proposta
Cada item da proposta SHALL trazer `schoolName`, `pickupNeighborhood`, `pickupCityName` e `pickupStateUf`, iguais aos do item do pedido do mesmo dependente. Na visão do responsável, o item SHALL trazer também `pickupAddress`, com o endereço atual do dependente. Na visão do motorista, `pickupAddress` MUST ser nulo.

#### Scenario: Responsável abre a proposta
- **WHEN** o responsável consulta uma proposta
- **THEN** cada item traz o nome da escola, o bairro, a cidade e a UF do embarque, e `pickupAddress` com o endereço completo do dependente

#### Scenario: Motorista abre a proposta
- **WHEN** o motorista consulta a própria proposta
- **THEN** cada item traz o nome da escola, o bairro, a cidade e a UF do embarque, e `pickupAddress` nulo

#### Scenario: Dependente sem endereço
- **WHEN** o responsável consulta uma proposta de um dependente que não tem endereço
- **THEN** o item traz `pickupAddress` nulo e a resposta continua 200

### Requirement: Idade do aluno nos itens
Os itens da proposta na visão do motorista e os itens do contrato SHALL trazer `dependentAge`: a idade do aluno em anos completos na data de hoje, no fuso de Brasília, a partir da data de nascimento guardada no item do pedido ou do contrato. Na visão do responsável, `dependentAge` da proposta MUST ser nulo. Quando a data de nascimento não existe ou está no futuro em relação à data da consulta, `dependentAge` SHALL ser nulo.

#### Scenario: Motorista abre a proposta
- **WHEN** o motorista consulta uma proposta de um aluno nascido há 8 anos e 3 meses
- **THEN** o item traz `dependentAge` igual a 8

#### Scenario: Responsável abre a proposta
- **WHEN** o responsável consulta a mesma proposta
- **THEN** o item traz `dependentAge` nulo

#### Scenario: Contrato visto pelas duas partes
- **WHEN** o motorista, o responsável ou o admin consultam um contrato
- **THEN** cada item traz `dependentAge` com a idade do aluno na data de hoje

#### Scenario: Aniversário hoje
- **WHEN** o aluno faz 9 anos na data da consulta
- **THEN** o item traz `dependentAge` igual a 9

### Requirement: Tolerância de espera na proposta e no contrato
A proposta e o contrato SHALL trazer `driverWaitToleranceMinutes`, a tolerância de espera atual do motorista, nas duas visões. O valor MUST ser lido do cadastro do motorista na hora da consulta. Quando o motorista não configurou tolerância de espera, `driverWaitToleranceMinutes` SHALL ser nulo e a resposta continua 200.

#### Scenario: Responsável abre o contrato
- **WHEN** o responsável consulta um contrato com um motorista que espera até 10 minutos
- **THEN** a resposta traz `driverWaitToleranceMinutes` igual a 10

#### Scenario: Motorista muda a tolerância
- **WHEN** o motorista muda a tolerância de 10 para 5 minutos depois de assinar o contrato
- **THEN** a próxima consulta do contrato e da proposta traz `driverWaitToleranceMinutes` igual a 5

#### Scenario: Motorista sem tolerância configurada
- **WHEN** o responsável ou o motorista consulta uma proposta ou um contrato de um motorista sem tolerância de espera cadastrada
- **THEN** a resposta traz `driverWaitToleranceMinutes` nulo e continua 200

### Requirement: UF do embarque nos itens do contrato
Cada item do contrato SHALL trazer `pickupStateUf` com a UF da cidade de embarque guardada no snapshot do item, para as duas partes e para o admin.

#### Scenario: Consulta de contrato traz UF do embarque
- **WHEN** o responsável, o motorista ou o admin consulta um contrato cujo item tem embarque em Campinas, SP
- **THEN** o item traz `pickupCityName` igual a "Campinas" e `pickupStateUf` igual a "SP"

### Requirement: Campos novos sem quebrar os clientes
Os campos desta capability SHALL ser acrescentados às respostas existentes, sem remover nem renomear campos e sem mudar status ou códigos de erro.

#### Scenario: Cliente que não conhece os campos
- **WHEN** um cliente que só lê os campos antigos consulta um pedido, uma proposta ou um contrato
- **THEN** os campos antigos vêm com os mesmos nomes, tipos e valores de antes
