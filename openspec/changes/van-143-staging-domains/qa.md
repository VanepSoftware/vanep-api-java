# VAN-143: QA contra a API em execução

Jar empacotado desta branch, perfis `docker,staging` (os mesmos do servidor), PostgreSQL e Redis
descartáveis. Tokens emitidos pelo fluxo de senha do app. Chaves e senhas são geradas a cada
execução.

```bash
./mvnw -DskipTests package && scripts/qa/van-143/qa.sh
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
