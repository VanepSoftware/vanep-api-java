## Decisões

**D1. Busca por `POST`.** CPF, nome e e-mail não podem ir em query string (ficam em log de acesso e histórico do navegador). O corpo também não é gravado em log: nada no projeto liga `includePayload`.

**D2. Permissões novas e só para o `ADMIN`.** Não existe permissão de usuário, e as de cliente e de motorista cobrem um tipo só. A lista é sempre sem CPF; o detalhe mostra CPF e telefone, por isso `show_user` não vai a nenhum outro papel (a V49 já precisou tirar do `CLIENT` permissões que expunham o CPF de motoristas).

**D3. Contas `ADMIN` ficam fora de tudo.** A lista as filtra sempre (mesmo com `type=ADMIN`) e o detalhe responde 404 `user.account.not_found`, o mesmo de um token inexistente, para não revelar que o token existe.

**D4. Perguntas em aberto do contrato.**

- *Contas `CLOSED` aparecem?* Não. `users` tem `@SoftDelete`, que as esconde da lista e do detalhe (404). É o padrão mais seguro: conta encerrada não expõe dado pessoal. Quando a VAN-90 definir `CLOSED` como estado visível, a consulta passa a expô-las, por mudança explícita.
- *Abrir o detalhe gera auditoria?* Não nesta change. Não existe trilha de auditoria no código, e criá-la pede tabela, retenção e política de LGPD que são de outra decisão. Mitigações já presentes: a rota exige `show_user`, só o `ADMIN` a tem, e o corpo da busca não é logado. **Segue em aberto para o time.**
- *`accountStatus` antes da VAN-90:* a resposta traz `null` e o filtro é recusado com 400 (`user.search.account_status.unavailable`), em vez de ser ignorado em silêncio e devolver uma lista que parece filtrada.

**D5. Texto e CPF.** `q` é aparado e comparado em minúsculas, como "contém" no nome e no e-mail, com `%`, `_` e `\` escapados. O CPF só casa inteiro: se `q` tem exatamente 11 dígitos depois de tirar a pontuação, compara com `users.document` (guardado só com dígitos). Pedaço de CPF não casa, para a lista não servir de oráculo.

**D6. Vínculos do detalhe.** Cliente: seus motoristas (`client_driver`, com o status do vínculo). Motorista: seus clientes (`client_driver`) e seus assistentes (`assistant.driver_id`). Assistente: o motorista, `ACTIVE`. O status do assistente vem de `AssistantStatus` (`PENDING`, `ACTIVE`, `INACTIVE`; `UNLINKED` vira `INACTIVE`). O `token` de cada vínculo é o de `users`, o mesmo de `/api/users/{token}`.

**D7. Resposta paginada.** `PagedModel` do Spring Data: `{ content, page: { number, size, totalElements, totalPages } }`, ordem do mais novo para o mais antigo (`createdAt`, `id` desc).

**D8. Sem N+1.** A linha da lista só lê colunas de `users`. O detalhe lê vínculos por consultas que já fazem fetch join, uma por tipo.
