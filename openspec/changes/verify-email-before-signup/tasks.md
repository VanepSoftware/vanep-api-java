> Task no Genwork: **VAN-180**. Uma branch só, `feat/VAN-180-verify-email-before-signup`, a pedido do João; os grupos abaixo viram commits.

## 1. Código preso ao e-mail

- [x] 1.1 Testes: `SecureCodes` por texto, repositório (janela, último, trava, limpeza) e serviço (envio, limites, conferência)
- [x] 1.2 `V103__signup_email_code.sql`, `SignupEmailCodeModel`, `SignupEmailCodeRepository`
- [x] 1.3 `SignupEmailCodeService` e `vanep.auth.signup-code.*`

## 2. Rota de envio

- [x] 2.1 Testes da rota: envio, duplicidade, espera, teto do dia, teto por IP, campos inválidos
- [x] 2.2 `POST /api/auth/signup/email-code`, textos e e-mail só com o código

## 3. Cadastro com código

- [x] 3.1 Testes: conta confirmada, código errado conta tentativa, quinta tentativa, duplicidade devolve o código, cadastro web igual
- [x] 3.2 `code` nos três cadastros e `PasswordSignupService`

## 4. Limpeza e validação

- [x] 4.1 Limpeza na `ExpirySweepService`, com teste
- [x] 4.2 `make lint`, `./mvnw verify` e a migration num Postgres real
