# Confirmar o e-mail antes de criar a conta (`VAN-180`)

## Why

Hoje o cadastro com senha cria a conta sem confirmação e só depois pede o código. Quem erra o e-mail não recebe o código, não consegue corrigir e fica com o CPF e o telefone presos numa conta que não abre.

O cadastro com Google já funciona ao contrário: guarda um registro temporário e só cria a conta no fim. Esta change faz o mesmo com o cadastro por senha.

As decisões de produto foram fechadas com o João em 31/12/2026 e estão no D1 do `design.md`.

## What Changes

- **Rota nova, `POST /api/auth/signup/email-code`:** confere se o e-mail, o CPF e o telefone estão livres e manda um código de 6 dígitos para o e-mail. Não cria conta.
- **BREAKING — o cadastro com senha exige o código.** `POST /api/auth/signup/client`, `/driver` e `/assistant` passam a pedir `code`. Com o código certo a conta nasce confirmada (`emailVerified=true`); sem ele, nada é criado.
- **E-mail do cadastro só com o código**, sem link, porque ainda não existe conta para o link confirmar.
- **Limites do envio:** 60 segundos entre envios e 10 códigos em 24 horas por e-mail, com resposta explícita e `retryAfter`; e um teto por IP.
- **Limpeza:** a varredura de prazos apaga os códigos antigos.

**Fora de escopo:**

- Cadastro web (`/signup/*`): continua criando a conta sem confirmação, com código e link.
- Cadastro com Google.
- `POST /api/auth/email/verify` e `/verify/resend`: seguem para as contas que já existem sem confirmação e para as do cadastro web.

## Capabilities

### New Capabilities

- `signup-email-code`: envio, limites, conferência e limpeza do código do cadastro, e a criação da conta já confirmada.

## Impact

- **Banco:** `V103__signup_email_code.sql`, uma tabela nova. Nenhuma tabela existente muda.
- **App:** quem não atualizar deixa de conseguir se cadastrar com senha. A API e o app precisam sair juntos.
- **Configuração:** `VANEP_AUTH_SIGNUP_CODE_TTL_MINUTES` (30), `VANEP_AUTH_SIGNUP_CODE_IP_CAPACITY` (30) e `VANEP_AUTH_SIGNUP_CODE_IP_WINDOW_SECONDS` (3600).
