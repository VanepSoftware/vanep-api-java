## Context

O motivo da recusa e o valor sugerido no ajuste são textos livres. O app já oferece opções prontas e manda o rótulo como texto, então a API não sabe o que a pessoa escolheu e não consegue montar "de R$ 340 para R$ 300".

## Decisions

### D1. Motivo fechado com mensagem à parte
Mesmo formato da recusa de contrato (`ContractRefusalRequestDTO`): `reason` obrigatório e `note` opcional (até 500). A coluna `decline_reason`, que era texto, vira `decline_note`, e `decline_reason` passa a guardar o enum. Registros antigos ficam com o texto na mensagem e sem motivo.

### D2. `opened_at` na própria solicitação
Uma data que só é escrita uma vez, por uma rota de escrita. O `GET` não grava nada. Abrir não muda `updated_at`, que descreve a negociação.

### D3. Busca pelo aluno com `exists`
O nome vem de `dependent`, comparado sem acento como já é feito com o nome da outra parte. `exists` não multiplica linhas, então a paginação e a contagem continuam no banco, sem coluna duplicada e sem paginar em memória. Aceito: o aluno renomeado só é achado pelo nome novo, e o aluno removido não é achado (só acontece com contrato encerrado). Substitui o "Caminho 1" de `contract-listings`.

### D4. Quem vê o quê no contrato
Antes das duas assinaturas, nem a van aparece para a família nem o telefone da família aparece para o motorista. A regra é uma só: o contrato foi assinado pelos dois e não foi cancelado. Quem administra vê tudo. O PDF continua trazendo a van, porque ela faz parte do texto do contrato.

### D5. Sugestão do ajuste em uma coluna `jsonb`
Uma interface selada com um record por tipo, gravada como JSON, igual aos `snapshot` que já existem. Não há tabela nova nem coluna por tipo. O JSON guarda o id do aluno; a API recebe e devolve o token.

| `field` | `suggestion` |
|---|---|
| `PRICE` | `{ "installmentAmount": 300.00 }` |
| `INSTALLMENTS` | `{ "installments": 10 }` |
| `PERIOD` | `{ "startsOn": "2027-02-01", "endsOn": "2027-11-30" }` |
| `SCHEDULE` | `{ "students": [ { "dependentToken": "…", "slots": [ { "weekday": "MONDAY", "leg": "OUTBOUND", "shift": "MORNING", "pickupTime": "06:40" } ] } ] }` |
| `OTHER` | nulo; a mensagem é obrigatória |

O tipo do objeto é decidido pelo `field`, então o JSON não precisa de um campo discriminador próprio na API. Em `SCHEDULE`, cada aluno que muda traz a semana nova inteira; quem não muda não vem.

### D6. Resumo com o conteúdo do ajuste
A lista precisa de "de R$ 340 para R$ 300" sem abrir a proposta. O resumo passa a trazer os ajustes sem resposta, lidos em uma consulta por página. O booleano sai porque a lista vazia diz a mesma coisa.

## Risks

- `V98` renomeia uma coluna: durante o deploy, a versão antiga da API falha ao recusar. Aceito em staging.
- `V99` apaga os pedidos de ajuste antigos, que são texto e não cabem no formato novo.
