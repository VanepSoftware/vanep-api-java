| Phase | Contents | Depends on | Parallel with |
|---|---|---|---|
| 1 | Tabela, leitura pelo secundário, lista compartilhada, "Meu dia" | — | — |
| 2 | Convite, aceite, aprovação, remoção, saída, notificações | 1 | — |
| 3 | Escrita conforme as permissões, resumo do contrato, visão do motorista | 2 | app (`vanep-mobile`) |

## Phase 1 — Base (branch `feat/VAN-93-guardian-base`)

- [x] 1.1 Testes: acesso do secundário ativo, convite ainda não aprovado, outro cliente, removido, escrita negada, lista compartilhada e sonda de N+1; "Meu dia" com dependente compartilhado
- [x] 1.2 `V94` com `dependent_guardian`; modelo, repositório e serviço
- [x] 1.3 `DependentService`: leitura pelo secundário ativo, `guardianAccess` e `GET /api/dependent/shared`
- [x] 1.4 `ClientDayService` com os itens dos dependentes compartilhados
- [x] 1.5 `make lint` e `make test-coverage`
- [x] 1.6 QA da regra 55 contra a API rodando, resultado no `qa.md`

## Phase 2 — Convite (branch `feat/VAN-93-guardian-invite`)

- [x] 2.1 Testes: convite, código válido por 72h e de uso único, prévia com aviso de possível duplicado, aceite concorrente, aprovação, permissões, remoção, cancelamento, saída, exclusão do dependente e as notificações de cada passo
- [x] 2.2 `DependentGuardianController` e as regras no `DependentGuardianService`, com o dependente travado nas escritas do titular e o código travado no aceite
- [x] 2.3 Cinco tipos de notificação `GUARDIAN_*` com mensagens em pt-BR e inglês
- [x] 2.4 Excluir o dependente remove o responsável secundário, e restaurar não devolve o acesso
- [x] 2.5 `make lint` e `make test-coverage`
- [x] 2.6 QA da regra 55 contra a API rodando, resultado no `qa.md`

## Phase 3 — Permissões (branch `feat/VAN-93-guardian-permissions`)

- [x] 3.1 Testes: cada permissão ligada e desligada, CPF e "é o próprio" só do titular, permissão revogada vale na hora, convite pendente, estranho, exclusão, contrato aberto, resumo do contrato com irmão no mesmo contrato, sem contrato, visão do motorista com secundário ativo, pendente e que saiu
- [x] 3.2 `DependentService`: escrita do secundário conforme `canEditDetails` e `canEditSchoolDays`, sob a mesma trava do dependente
- [x] 3.3 `GET /api/dependent/{token}/contract`: resumo só leitura do contrato em vigor, só com o item da criança
- [x] 3.4 `GET /api/drivers/me/students` com `guardians` (titular e secundário ativo)
- [x] 3.5 `make lint` e `make test-coverage`
- [x] 3.6 QA da regra 55 contra a API rodando, resultado no `qa.md`
