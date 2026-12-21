## Purpose

O servidor de autorização monta os claims de usuário de todo access token (`uid`, `user_type`, `roles`, `permissions`, `driver_status`, `assistant_status`) a partir de um identificador estável salvo na autorização, nunca a partir do e-mail, de modo que um refresh após troca de e-mail mantenha o mesmo usuário e nunca emita um token para outra conta.

## ADDED Requirements

### Requirement: Todo login guarda o token do usuário no principal da autorização

Todo fluxo que autentica um usuário da Vanep e leva à emissão de um access token DEVE guardar, no principal mantido na autorização OAuth2, o `users.token` desse usuário:

- o password grant do app e o form login web (`VanepUserDetails`, como hoje);
- o grant Google do app;
- o login Google/Apple web (`OidcUser`, como claim `uid` no `OidcUserInfo`);
- o login web executado logo após concluir o cadastro.

O nome do principal PODE continuar sendo o e-mail (que vai para o `sub` do token), mas NÃO DEVE ser usado para localizar o usuário.

#### Scenario: Grant Google do app mantém o token do usuário

- **QUANDO** um usuário cadastrado faz login pelo grant Google do app
- **ENTÃO** o principal salvo na autorização carrega o `users.token` desse usuário

#### Scenario: Login Google web mantém o token do usuário

- **QUANDO** um usuário cadastrado faz login na web com Google e o cliente web troca o código de autorização
- **ENTÃO** o principal salvo na autorização carrega o `users.token` desse usuário

#### Scenario: Login pós-cadastro web mantém o token do usuário

- **QUANDO** um usuário conclui o cadastro na web e o cliente web troca o código de autorização
- **ENTÃO** o principal salvo na autorização carrega o `users.token` desse usuário

### Requirement: Claims do access token são resolvidos pelo token do usuário

O customizer de access token DEVE localizar o usuário pelo `users.token` carregado pelo principal e NÃO DEVE buscar o usuário por e-mail. O claim `uid` DEVE ser esse `users.token`, e `user_type`, `roles`, `permissions`, `driver_status` e `assistant_status` DEVEM vir desse usuário conforme o estado atual no banco no momento da emissão.

Isso DEVE valer tanto para o primeiro token de um login quanto para todo token emitido pelo grant de refresh.

#### Scenario: Refresh após troca de e-mail mantém o mesmo usuário

- **DADO** um usuário que fez login como `old@vanep.com` e depois trocou o e-mail para `new@vanep.com`
- **QUANDO** o cliente renova o token
- **ENTÃO** o `uid` do novo access token é o `users.token` desse usuário, e seus `roles` e `permissions` são os dele

#### Scenario: Refresh após reaproveitamento do e-mail antigo nunca emite a outra conta

- **DADO** um usuário A que fez login como `old@vanep.com` e depois trocou o e-mail, e um usuário B que se cadastrou depois com `old@vanep.com`
- **QUANDO** o cliente de A renova o token
- **ENTÃO** o `uid` do novo access token é o `users.token` de A, nunca o de B

#### Scenario: Refresh reflete alteração de papel/permissões

- **DADO** um usuário cujas permissões do papel mudaram após o login
- **QUANDO** o cliente renova o token
- **ENTÃO** as `permissions` do novo access token refletem as permissões atuais

### Requirement: Nenhum access token é emitido sem usuário resolvido

Quando o principal não carrega nenhum `users.token`, ou o token não corresponde a nenhum usuário ativo, o servidor de autorização DEVE recusar a emissão do access token com o erro OAuth2 `invalid_grant` (HTTP 400), em qualquer grant, inclusive no refresh. Ele NÃO DEVE emitir um token sem os claims do usuário.

#### Scenario: Refresh de conta removida é recusado

- **DADO** um usuário que fez login e cuja conta foi removida depois
- **QUANDO** o cliente renova o token
- **ENTÃO** a resposta é HTTP 400 com `error = invalid_grant` e nenhum access token é emitido

#### Scenario: Refresh de autorização sem token do usuário é recusado

- **DADO** uma autorização salva cujo principal carrega apenas um e-mail
- **QUANDO** o cliente tenta renovar com ela
- **ENTÃO** a resposta é HTTP 400 com `error = invalid_grant`, exigindo novo login
