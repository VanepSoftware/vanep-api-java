## Decisions

**D1 — Togglz, em vez de Unleash ou solução própria.** Roda dentro da API, sem outro serviço na VPS, e a 4.6.5 é compilada contra o Spring Boot 4.1. Já traz percentual estável por usuário e lista de usuários.

**D2 — Estado no Postgres com cache curto.** API e worker são processos separados. O cache de 10 s (`VANEP_FEATURE_FLAG_CACHE_SECONDS`) limita por quanto tempo podem discordar.

**D3 — O usuário é o `uid` do JWT.** O provedor padrão do Togglz usa o nome da autenticação. O `uid` é o token público do usuário, que o admin já vê em `/api/users`.

**D4 — Sem console e sem endpoint do actuator do Togglz.** Os dois alteram flags por fora das nossas permissões. A alteração passa só pelo endpoint próprio e fica no log, com o `uid` de quem mudou.

**D5 — Uma estratégia por flag.** Percentual e lista de usuários juntos respondem 400, porque o Togglz guarda uma estratégia só.

**D6 — A tabela também existe no perfil de teste.** O Togglz lê todas as flags antes de cada teste do Spring. Sem a tabela no H2, a primeira flag real quebraria a suíte.

## Limitações

- No worker não há usuário na thread: flag com percentual ou lista fica desligada ali. Decida a flag na requisição e grave o resultado no job.
- Percentual e lista exigem usuário autenticado.
