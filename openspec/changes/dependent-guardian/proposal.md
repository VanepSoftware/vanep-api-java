## Why

Hoje só um responsável gerencia cada dependente. Em famílias com pais separados, o outro responsável precisa acompanhar a criança sem uma conta compartilhada (VAN-93).

## What Changes

- Cada dependente pode ter **um titular** (o cliente que o cadastrou, `dependent.client_id`) e **um responsável secundário**, guardado em `dependent_guardian`.
- O titular convida por um código de uso único (72h), o secundário aceita no app e o titular aprova.
- O titular define o que o secundário pode fazer: editar dias de aula, editar dados e endereço, ver o contrato (só leitura). Ver o dependente e as viagens é sempre permitido.
- Só o titular convida, remove, exclui o dependente, contrata e usa o chat. O secundário pode sair sozinho e não vê telefone nem e-mail do titular.
- Entrega em três branches:
  1. **Base** (esta): tabela, leitura do dependente compartilhado, `GET /api/dependent/shared` e as viagens do dependente compartilhado no "Meu dia".
  2. **Convite:** código, aceite, aprovação, remoção, saída e notificações.
  3. **Permissões:** escrita conforme as chaves, resumo do contrato e os dois responsáveis na visão do motorista.

**Fora de escopo:** chat e contratação pelo secundário; mais de um secundário; juntar cadastros duplicados da mesma criança.

## Impact

- **Schema:** `V94` cria `dependent_guardian` com índices únicos parciais (um secundário ou convite por dependente).
- **Código:** pacote `dependentguardian`; `DependentService` (leitura pelo secundário ativo, `listShared`); `ClientDayService`; `ContractItemRepository.findActiveOfDependentsBetween`.
- **Contrato da API:** rota nova `GET /api/dependent/shared`; campo novo `guardianAccess` (nulo para o titular) na resposta do dependente.
- **Segurança:** escrita, exclusão e restauração continuam só do titular nesta fase.
