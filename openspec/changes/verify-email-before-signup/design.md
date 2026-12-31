# Design — confirmar o e-mail antes de criar a conta

## D1. Decisões de produto

| # | Decisão |
|---|---|
| P1 | O código vem no fim, depois do Revisar. A ordem das telas não muda. |
| P2 | O código é obrigatório desde a primeira versão. |
| P3 | O cadastro web fica como está. |
| P4 | O código do cadastro vale 30 minutos. |

## D2. Onde o código fica guardado

Tabela `signup_email_code`, ligada ao **e-mail**: a `email_verification_token` exige um usuário, que ainda não existe.

O Redis foi descartado: a API precisa continuar funcionando sem ele (ver "O que fica no Redis" no `README.md`), e sem o código guardado o cadastro pararia.

- O e-mail é gravado sem espaços e em minúsculas, para `Ana@x.com` e `ana@x.com` serem o mesmo.
- O código é gravado como HMAC, com a finalidade `SIGNUP_EMAIL` e o e-mail no cálculo. Um código de um e-mail não serve para outro.
- Não tem soft delete: é credencial de uso único, como `signup_ticket`.

## D3. Conferir e criar numa transação só

1. Rejeita e-mail, CPF ou telefone já usados.
2. Trava e consome o código.
3. Cria a conta confirmada e o registro do tipo.

Se o passo 3 falhar, tudo volta e o código continua valendo.

O código errado é o contrário: a requisição falha, mas a tentativa precisa ficar gravada. Por isso `InvalidSignupCodeException` está em `noRollbackFor`; nesse ponto só a tentativa foi escrita.

As duplicidades vêm primeiro para quem repete o pedido depois de perder a resposta: a conta já existe, e "já existe uma conta com este e-mail" explica melhor que "código inválido".

## D4. Recusa explícita do envio

As outras rotas de código respondem sempre igual, para não revelar se a conta existe. Aqui a rota já responde `409` para e-mail em uso, como `/signup/check`, então esconder a recusa não protege nada e deixaria a pessoa esperando um e-mail que não vem.

| Situação | Resposta |
|---|---|
| Menos de 60 s desde o último | `429 auth.signup.code.cooldown` com `retryAfter` |
| 10 códigos em 24 h | `429 auth.signup.code.daily_limit` com `retryAfter` |
| Teto do IP | `429 request.rate_limited` |

No teto do dia, `retryAfter` é a hora em que o envio mais antigo sai da janela de 24 horas.

O teto por IP existe porque a rota manda e-mail para um endereço que ninguém confirmou. Ele conta só os envios de fato. O limite geral de `/api/auth/**` continua valendo.

Pedidos simultâneos para o mesmo e-mail não enxergam o código um do outro e passariam juntos pela espera e pelo teto do dia. Um contador atômico deixa passar um a cada 5 segundos; os demais recebem `auth.signup.code.cooldown`.

**Limite aceito:** a rota é pública e o teto do dia é por e-mail. Quem souber o e-mail de outra pessoa pode gastar os 10 envios dela e travar o cadastro por até 24 horas. Contar por e-mail e IP juntos evitaria isso, mas deixaria vários IPs encherem a caixa de entrada de alguém. Os outros códigos da API já funcionam assim, e o teto por IP segura o volume.

## D5. Limpeza

A `ExpirySweepService` apaga os códigos criados há mais de 24 horas. Antes disso eles ainda contam para o teto do dia.
