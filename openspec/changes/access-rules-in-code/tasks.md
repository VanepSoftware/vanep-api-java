# VAN-159 — Tarefas

O plano de PRs depende da opção escolhida no [`design.md`](design.md). Aqui está só o que não muda com a escolha.

## Agora

- [ ] Escolher a opção
- [ ] Rodar em staging e comparar com o seed, para saber se alguém já mudou permissões pelo painel:

  ```sql
  select r.role_name, r.name, r.deleted_at, rp.permissions,
         (select count(*) from users u where u.role_id = r.id) as users
  from roles r left join role_permissions rp on rp.id = r.role_permissions_id;
  ```

## Depois da escolha

- [ ] Registrar a decisão e o motivo no `design.md`
- [ ] Atualizar as regras 21 e 22 da constituição, conforme a opção
- [ ] Escrever aqui as PRs, com dependências (regras 36 a 43). Nada é implementado antes de o plano ser aprovado (regra 37)

## Etapas comuns, em qualquer opção menos a 1

1. **Testes:** por cargo, leitura das rotas e token alterado, passando com a regra de hoje.
2. **Troca das regras**, em grupos, com os testes por cargo antes e depois. A opção 2 não tem esta etapa: só muda de onde vêm as permissões.
3. **Painel:** remover as telas Cargos e Permissões. Parte pronta em `feat/VAN-159-panel-permissions`.
4. **API:** remover os módulos de cargos e permissões. Parte pronta em `feat/VAN-159-remove-roles`. O `PermissionEnum` e o claim `permissions` também saem, menos na opção 2.
5. **Banco:** remover `users.role_id`, `roles` e `role_permissions`, junto com o vanep-dbdiagram#1. Parte pronta em `feat/VAN-159-drop-role-tables`; conferir o número da migration.
