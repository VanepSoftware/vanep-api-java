# Trocar a senha com a conta aberta (`VAN-173`)

## Why

Quem está logado só troca a senha pelo código de "Esqueci minha senha". As telas 6l a 6p do canvas pedem a troca informando a senha atual.

## What Changes

- **Rota nova, `POST /api/user/me/password`:** recebe `currentPassword` e `newPassword`. As regras da senha nova são as da redefinição: 8 caracteres, uma letra maiúscula e um caractere especial.
- **Limite de tentativas:** 5 erros seguidos da senha atual bloqueiam a troca por 15 minutos. Usa as mesmas configurações do login, em contador separado: errar aqui não bloqueia o login. A rota também entra no limite de requisições por IP das outras rotas de senha.
- **As outras sessões são encerradas.** A sessão que fez a troca continua.
- **E-mail de aviso** para o dono da conta.
- **`hasPassword` em `GET /api/user/me`:** o app esconde "Alterar senha" de quem entra só com o Google.

## Decisões

- **Senha atual errada responde `400`, não `401`:** o app trata `401` como sessão vencida e tentaria renovar o login.
- **As sessões são achadas pelo token do usuário, não pelo e-mail.** `principal_name` guarda o e-mail do momento do login e fica velho depois de uma troca de e-mail.
- **O token de acesso já emitido vale até vencer** (15 minutos): ele não é consultado no banco. O que cai na hora é a renovação.

## Fora de escopo

- Sessão aberta no navegador dentro da própria página de login da API (cookie `JSESSIONID`).
- Encerrar sessões em "Esqueci minha senha".
- Criar senha numa conta que só tem Google.

## Impact

- **Banco:** nenhuma migration. Apaga linhas de `oauth2_authorization`.
- **App:** só ganha campo e rota; versões antigas seguem funcionando.
