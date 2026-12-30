# VAN-143: QA contra a API em execução

Jar empacotado desta branch, perfis `docker,staging` (os mesmos do servidor), PostgreSQL e Redis
descartáveis. Tokens emitidos pelo fluxo de senha do app. Chaves e senhas são geradas a cada
execução.

```bash
./mvnw -DskipTests package
docker run -d --rm --name vanep-van143-qa-db -p 127.0.0.1:55432:5432 -e POSTGRES_USER=vanep \
  -e POSTGRES_PASSWORD=vanep -e POSTGRES_DB=vanep postgres:17-alpine
docker run -d --rm --name vanep-van143-qa-redis -p 127.0.0.1:56379:6379 redis:8-alpine

openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out /tmp/van143-private.pem
openssl rsa -in /tmp/van143-private.pem -pubout -out /tmp/van143-public.pem

API=https://api-staging.vanep.com.br
SITE=https://staging.vanep.com.br
SERVER_PORT=8081 SPRING_PROFILES_ACTIVE=docker,staging \
  SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:55432/vanep \
  POSTGRES_DB=vanep POSTGRES_USER=vanep POSTGRES_PASSWORD=vanep \
  REDIS_DOCKER_HOST=127.0.0.1 REDIS_PORT=56379 LOGGING_FILE_NAME=/tmp/van143-app.log \
  VANEP_PASSWORD_PEPPER=$(openssl rand -hex 32) VANEP_CHAT_ENCRYPTION_KEY=$(openssl rand -hex 32) \
  VANEP_REMEMBER_ME_KEY=$(openssl rand -hex 32) VANEP_OAUTH_CLIENT_SECRET=$(openssl rand -hex 32) \
  VANEP_OAUTH_JWK_PRIVATE_KEY=$(base64 < /tmp/van143-private.pem | tr -d '\n') \
  VANEP_OAUTH_JWK_PUBLIC_KEY=$(base64 < /tmp/van143-public.pem | tr -d '\n') \
  VANEP_OAUTH_ISSUER=$API VANEP_APP_BASE_URL=$API VANEP_DEEPLINK_BASE_URL=$SITE \
  VANEP_OAUTH_REDIRECT_URIS="$API/login/oauth2/code/vanep,$SITE/api/auth/callback/vanep,com.vanep.vanepmobile://oauth2redirect" \
  VANEP_OAUTH_POST_LOGOUT_REDIRECT_URIS=$SITE GOOGLE_CLIENT_ID=qa GOOGLE_CLIENT_SECRET=qa \
  VANEP_MAIL_ENABLED=false VANEP_RATE_LIMIT_ENABLED=false VANEP_SEED_ENABLED=true \
  MEDIA_STORAGE_ROOT=/tmp/van143-media java -jar target/vanep-0.0.1-SNAPSHOT.jar

# Rodar as verificações abaixo com curl e jq. As de boot (B1, B2) e as de troca de callback
# sobem a API de novo mudando a chave pública ou VANEP_OAUTH_REDIRECT_URIS.

docker rm -f vanep-van143-qa-db vanep-van143-qa-redis
rm /tmp/van143-private.pem /tmp/van143-public.pem
```

Resultado: **14 de 14 verificações passaram**.

| id | cenário | requisição | esperado | observado |
|---|---|---|---|---|
| B1 | chave privada sem a pública | boot | não sobe | não subiu |
| B2 | erro diz o que falta | log do boot | cita `vanep.oauth.jwk.public-key` | citou |
| S1 | usa o par configurado | log do boot | JWK da configuração | JWK da configuração |
| S2 | issuer de staging | `GET /.well-known/oauth-authorization-server` | `https://api-staging.vanep.com.br` | igual |
| S3 | JWKS publica a chave configurada | `GET /oauth2/jwks` | mesmo módulo RSA | igual |
| S4 | `iss` do access token | `POST /oauth2/token` | `https://api-staging.vanep.com.br` | igual |
| S5 | callback do site de staging | `GET /oauth2/authorize` | 302 | 302 |
| S6 | callback da API de staging | `GET /oauth2/authorize` | 302 | 302 |
| S7 | callback em `www` rejeitado | `GET /oauth2/authorize` | 400 | 400 |
| S8 | callback do app | `GET /oauth2/authorize` | 302 | 302 |
| S9 | client desconhecido | `GET /oauth2/authorize` | 400 | 400 |
| R1 | novo valor da env vale após reiniciar, com o mesmo banco | `GET /oauth2/authorize` | 302 | 302 |
| R2 | valor anterior deixa de valer | `GET /oauth2/authorize` | 400 | 400 |
| R3 | não há tabela de clients OAuth | `information_schema` | 0 | 0 |

Fora do escopo desta execução: DNS, nginx, login Google real e o deploy no servidor.
