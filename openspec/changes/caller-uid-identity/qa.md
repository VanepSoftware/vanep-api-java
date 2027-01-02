# QA — VAN-87 (`caller-uid-identity`)

Validação manual/scriptada conforme a regra 55 da `constitution.md`, executada contra a API rodando a partir da branch `VAN-87/caller-uid-identity`, com PostgreSQL 17 descartável (90 migrations Flyway aplicadas do zero + seed), Mailpit local e tokens OAuth reais emitidos via `/oauth2/token`.

## Como reproduzir

1. Subir um PostgreSQL descartável em porta dedicada (ex.: `5439`):

```bash
docker run -d --rm --name vanep-qa-van87-pg \
  -e POSTGRES_USER=vanep -e POSTGRES_PASSWORD=vanep -e POSTGRES_DB=vanep \
  -p 127.0.0.1:5439:5432 postgres:17-alpine
```

2. Subir a API apontando para o banco descartável e Mailpit (`localhost:1025`):

```bash
./mvnw -DskipTests package
set -a && source .env && set +a
SERVER_PORT=8089 SPRING_PROFILES_ACTIVE=local \
  SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5439/vanep \
  SPRING_DATASOURCE_USERNAME=vanep SPRING_DATASOURCE_PASSWORD=vanep \
  SPRING_MAIL_HOST=localhost SPRING_MAIL_PORT=1025 \
  VANEP_OAUTH_ISSUER=http://localhost:8089 VANEP_SEED_ENABLED=true \
  MEDIA_STORAGE_ROOT=/tmp/vanep-qa-van87-media \
  java -jar target/vanep-0.0.1-SNAPSHOT.jar
```

3. Rodar os cenários abaixo com `curl` e `jq` contra `http://localhost:8089`: tokens pelo grant de senha do mobile, links de confirmação lidos na API do Mailpit (`http://localhost:8025`) e conferências no banco com `docker exec vanep-qa-van87-pg psql -U vanep -d vanep`.

4. Derrubar a API e remover o container descartável (`docker rm -f vanep-qa-van87-pg`).

## Resultado da execução (30/30 PASS)

### 1. Troca de e-mail do motorista A e uso do token antigo

| ID | Cenário | Requisição | Esperado | Observado |
|---|---|---|---|---|
| 1.1 | Token inicial tem `sub` = e-mail antigo e `uid` preenchido | `POST /oauth2/token` (`password` grant) | `sub == fabio.teixeira@seed.vanep.com.br` | `fabio.teixeira@seed.vanep.com.br` (PASS) |
| 1.2 | Solicitar troca de e-mail do motorista A | `POST /api/user/me/email-change` | HTTP 204 | HTTP 204 (PASS) |
| 1.3 | Confirmar link de verificação lido no Mailpit | `GET /verify-email?token=...` | HTTP 302 | HTTP 302 (PASS) |
| 1.4 | `users.email` promovido no banco | `SELECT email FROM users` | `fabio.novo.van87@seed.vanep.com.br` | `fabio.novo.van87@seed.vanep.com.br` (PASS) |
| 1.5 | Listar CNHs com token antigo (`sub` velho) | `GET /api/driver-cnhs` | HTTP 200 (array) | HTTP 200 (PASS) |
| 1.6 | Criar CNH com token antigo | `POST /api/driver-cnhs` | HTTP 201 (`driverToken == A`) | HTTP 201 (PASS) |
| 1.7 | Listar assistentes com token antigo | `GET /api/assistants` | HTTP 200 (array) | HTTP 200 (PASS) |
| 1.8 | Listar veículos próprios com token antigo | `GET /api/vehicles/me` | HTTP 200 (array) | HTTP 200 (PASS) |

### 2. Reaproveitamento do e-mail antigo por outro motorista B

| ID | Cenário | Requisição | Esperado | Observado |
|---|---|---|---|---|
| 2.1 | Cadastro de motorista B com o e-mail antigo de A | `POST /api/auth/signup/driver` | HTTP 201 | HTTP 201 (PASS) |
| 2.2 | Criar CNH com token antigo de A cria em A (não em B) | `POST /api/driver-cnhs` (token de A) | HTTP 201 (`driverToken == A`) | HTTP 201 (PASS) |
| 2.3 | Motorista B continua com 0 CNHs | `GET /api/driver-cnhs` (token de B) | HTTP 200 (`length == 0`) | HTTP 200 (PASS) |

### 3. Refresh após troca de e-mail e reaproveitamento

| ID | Cenário | Requisição | Esperado | Observado |
|---|---|---|---|---|
| 3.1 | Refresh de A emite novo access token | `POST /oauth2/token` (`refresh_token`) | HTTP 200 | HTTP 200 (PASS) |
| 3.2 | Token renovado mantém o `uid` de A (nunca o de B) | Decode JWT | `uid == 170a960477244be5ae5767b34` | `170a960477244be5ae5767b34` (PASS) |
| 3.3 | Token renovado traz as `permissions` de A | Decode JWT | `permissions.length > 0` | `true` (PASS) |

### 4. Fluxo do cliente (dependentes e avaliação) e admin (`/api/vehicles`) após troca de e-mail

| ID | Cenário | Requisição | Esperado | Observado |
|---|---|---|---|---|
| 4.1 | Solicitar troca de e-mail do cliente | `POST /api/user/me/email-change` | HTTP 204 | HTTP 204 (PASS) |
| 4.2 | Confirmar link de verificação do cliente | `GET /verify-email?token=...` | HTTP 302 | HTTP 302 (PASS) |
| 4.3 | Listar dependentes com token antigo | `GET /api/dependent` | HTTP 200 | HTTP 200 (PASS) |
| 4.4 | Criar dependente com token antigo | `POST /api/dependent` | HTTP 201 | HTTP 201 (PASS) |
| 4.5 | Atualizar dependente com token antigo | `PATCH /api/dependent/{token}` | HTTP 200 | HTTP 200 (PASS) |
| 4.6 | Remover dependente com token antigo | `DELETE /api/dependent/{token}` | HTTP 204 | HTTP 204 (PASS) |
| 4.7 | Restaurar dependente com token antigo | `POST /api/dependent/{token}/restore` | HTTP 200 | HTTP 200 (PASS) |
| 4.8 | Consultar status de avaliação de motorista com token antigo | `GET /api/driver-ratings/status` | HTTP 200 (`rated`, `canRate`) | HTTP 200 (PASS) |
| 4.9 | Solicitar troca de e-mail do admin | `POST /api/user/me/email-change` | HTTP 204 | HTTP 204 (PASS) |
| 4.10 | Confirmar link de verificação do admin | `GET /verify-email?token=...` | HTTP 302 | HTTP 302 (PASS) |
| 4.11 | Listar veículos com token antigo do admin | `GET /api/vehicles` | HTTP 200 | HTTP 200 (PASS) |
| 4.12 | Criar veículo com token antigo do admin | `POST /api/vehicles` | HTTP 201 | HTTP 201 (PASS) |

### 5. Mau uso e recusas de refresh

| ID | Cenário | Requisição | Esperado | Observado |
|---|---|---|---|---|
| 5.1 | Rota sem token | `GET /api/vehicles` | HTTP 401 | HTTP 401 (PASS) |
| 5.2 | Rota com token inválido | `GET /api/vehicles` (`Bearer invalid.jwt.token`) | HTTP 401 | HTTP 401 (PASS) |
| 5.3 | Refresh de conta removida (`deleted_at IS NOT NULL`) | `POST /oauth2/token` (`refresh_token`) | HTTP 400 (`invalid_grant`) | HTTP 400 `invalid_grant` (PASS) |
| 5.4 | Refresh de autorização com principal só de e-mail | `POST /oauth2/token` (`refresh_token`) | HTTP 400 (`invalid_grant`) | HTTP 400 `invalid_grant` (PASS) |
