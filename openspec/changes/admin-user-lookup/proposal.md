## Why

A tela `/admin/users` do front (VAN-27) precisa listar e abrir usuários, mas a API não tem nenhuma rota para isso: `GET /api/clients` e `GET /api/drivers` listam só um tipo cada, sem busca por CPF, e não existe consulta de assistentes nem detalhe de usuário. Hoje a tela mostra "ainda não está disponível".

O contrato foi proposto pelo front em `docs/admin-users-api.md` (`vanep-frontend`, branch `feat(VAN-27)/admin-usuarios`). Esta change implementa só a leitura.

## What Changes

- `POST /api/users/search` (permissão `list_users`): busca paginada por nome, e-mail ou CPF inteiro, com filtro por tipo. A busca vai no **corpo**, nunca na URL (CPF é dado pessoal, LGPD). A linha da lista não traz CPF nem telefone. Contas `ADMIN` nunca aparecem.
- `GET /api/users/{token}` (permissão `show_user`): cadastro (com CPF, telefone e nascimento) e vínculos do usuário.
- Novas permissões `list_users` e `show_user`, só no bundle `ADMIN` (migration `V93` para onde o seeder não roda).
- Novas chaves de mensagem `user.search.*` (en e pt-BR).

**Fora de escopo:**

- **Situação da conta** (`ACTIVE`, `SUSPENDED`, `CLOSING`, `CLOSED`) e suspensão: dependem da VAN-90 (PR #389, só especificação). Até lá `accountStatus` vem `null` e o filtro `accountStatus` responde 400.
- Auditoria de acesso ao detalhe (ver `design.md`, D4).
- Contratos (VAN-125) e financeiro (VAN-17).

## Capabilities

### New Capabilities

- `user-lookup`: consulta administrativa de usuários, em lista paginada e em detalhe.

## Impact

- **Schema:** nenhuma tabela muda; `V93` só acrescenta duas permissões ao bundle `ADMIN`. Tokens emitidos antes exigem novo login para enxergar as permissões.
- **Sem breaking change.** Nenhum endpoint existente muda.
- **Contrato público novo:** os `code` `user.search.page.required`, `user.search.page.invalid`, `user.search.size.required`, `user.search.size.invalid`, `user.search.query.too_long` e `user.search.account_status.unavailable`.
