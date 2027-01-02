> Task no Genwork: **VAN-173**. Esta change cobre a API; as telas ficam no `vanep-mobile`.

| Fase | Conteúdo | Depende de | Em paralelo com |
|---|---|---|---|
| 1 | Troca de senha na API | - | - |
| 2 | Telas 6l, 6n, 6o e 6p no app | 1 | - |

## 1. API

- [x] 1.1 Testes da rota, do limite de tentativas e do encerramento de sessões
- [x] 1.2 `UserSessionRevoker`
- [x] 1.3 `PasswordChangeService`, rota, textos e e-mail
- [x] 1.4 `hasPassword` em `GET /api/user/me`
- [x] 1.5 `make lint` e `./mvnw verify`
