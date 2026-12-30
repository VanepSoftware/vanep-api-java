# Vanep API

API Spring Boot do projeto Vanep. Este repositório usa **Maven** para desenvolvimento local e **Docker** para imagem de execução em CI/CD e deploy.

**Visão geral e convenções do código:** [docs/project-overview.md](docs/project-overview.md).

---

## Arquitetura

O código de negócio é organizado **por funcionalidade (feature-based)**, não por tipo técnico na raiz do pacote. Cada feature vive sob um pacote coeso `br.com.vanep.<feature>` com subpacotes `controller`, `dto`, `entity`, `enums`, `mapper`, `repository`, `service` (e outros que a feature precisar). Código compartilhado por duas ou mais features é promovido para uma área comum (`config`, bases JPA, utilitários genéricos) em vez de duplicado.

> "Feature-based" aqui se refere à **estrutura de pacotes por funcionalidade**, não a *feature flags* (toggles em runtime).

Ao criar um arquivo, o **nome deve dizer explicitamente o que ele é**, com o sufixo do papel na arquitetura. Nada de nomes genéricos como `Handler` ou `Manager`. Por feature (entidade), cada subpacote recebe o arquivo nomeado pelo seu papel:

```
br.com.vanep.client            (feature: client)
├── controller
│   └── ClientController
├── dto
│   └── ClientDTO
├── repository
│   └── ClientRepository
├── service
│   └── ClientService
├── mapper
│   └── ClientMapper
└── entity
    └── Client
```

> Nomes de arquivos, classes, pacotes e identificadores são sempre em **inglês** — nunca pt-BR. Só mensagens ao usuário e descrições de commit/PR ficam em português.

Detalhes e regras completas: [docs/project-overview.md](docs/project-overview.md) e [CONSTITUTION.md](CONSTITUTION.md).

Como criar, ligar e consultar feature flags: [docs/feature-flags.md](docs/feature-flags.md).

---

## Versões principais

| Componente | Versão |
| --- | --- |
| Java | **25** |
| Spring Boot | **4.1.3** |
| Maven (wrapper) | **3.9.16** (`.mvn/wrapper/maven-wrapper.properties`) |
| Build | **`pom.xml`** |

Outras dependências transitivas seguem o BOM do Spring Boot (`spring-boot-starter-parent`).

**Estilo de código:** [Spotless](https://github.com/diffplug/spotless) com **Google Java Format** (via Maven). O `./mvnw verify` inclui **`spotless:check`** — o CI falha se o código não estiver formatado.

---

## Requisitos

### Desenvolvimento (Maven na máquina)

- **JDK 25** (alinhado a `java.version` no `pom.xml`)
- Nada mais obrigatório: o **Maven Wrapper** (`./mvnw`) baixa o Maven correto

### Docker (CI, deploy, ambiente containerizado)

- **Docker** e **Docker Compose** v2 (`docker compose`)

### Opcional

- **GNU Make** — para usar os atalhos do `Makefile` na raiz do projeto
- **PostgreSQL** — em desenvolvimento costuma rodar via **Docker Compose** (serviço `postgres`); os testes Maven usam **H2 em memória** e não precisam do banco

---

## Passo a passo: rodar o projeto

Objetivo: ter **PostgreSQL acessível em `127.0.0.1`** na porta definida em **`POSTGRES_PORT`** no `.env`, com as mesmas credenciais que o Spring usa no perfil **`local`**.

### 1. Clonar e ir à raiz do repositório

```bash
cd vanep-api-java
```

### 2. Criar o `.env` na raiz

**Atalho (dev):** gera um `.env` pronto, com os segredos obrigatórios já criados:

```bash
make env
```

Isso copia o `.env.example` e injeta **`VANEP_PASSWORD_PEPPER`** e **`VANEP_REMEMBER_ME_KEY`** via `openssl rand -hex 32`. Os demais valores de dev já vêm com defaults que funcionam (Postgres `postgres/postgres`, Mailpit, JWK efêmera). Credenciais externas (Google OAuth, SMTP real) são opcionais em dev. O alvo é **idempotente**: não sobrescreve um `.env` existente.

**Manual:**

```bash
cp .env.example .env
```

Edite **`.env`** e preencha **`POSTGRES_DB`**, **`POSTGRES_USER`**, **`POSTGRES_PASSWORD`**, **`POSTGRES_PORT`** e **`APP_PORT`**.

Use o formato **`CHAVE=valor`** sem espaços à volta do **`=`** (evita surpresas no Docker Compose e no carregamento do `.env` pelo Make).

### 3. Porta **5432** no host (conflito com PostgreSQL do sistema)

O Compose mapeia **`127.0.0.1:${POSTGRES_PORT}:5432`** (porta do **host**, só no loopback → porta **interna** do container). Se algo já estiver a ouvir em **`0.0.0.0:5432`** ou **`127.0.0.1:5432`**, o `docker compose up` falha com **address already in use**.

Em Debian/Ubuntu costuma existir um serviço **`postgresql@…-main`** (ex.: `postgresql@18-main`). Para listar e parar **só esse cluster** (liberta a 5432 no host):

```bash
sudo systemctl list-units 'postgresql@*'
sudo systemctl stop postgresql@18-main
```

Substitua **`18-main`** pelo nome que aparecer na lista (pode ser `17-main`, etc.). O unit genérico **`postgresql.service`** muitas vezes só dispara o arranque e **não** mostra o processo que segura a porta.

**Alternativa sem parar o Postgres do sistema:** no `.env`, use outra porta livre no host, por exemplo **`POSTGRES_PORT=5433`**. O perfil **`local`** já usa **`127.0.0.1:${POSTGRES_PORT}`** em `application-local.properties`.

### 4. Caminho recomendado: Postgres no Docker + API com Maven

Sobe o Postgres e o Mailpit, espera a porta TCP em **`127.0.0.1`** e inicia a API com perfil **`local`** (o Make carrega o `.env` na raiz):

```bash
make dev
```

Equivalente em dois passos:

```bash
make db-up
make boot-run
```

Confirme que o mapeamento existe no host (troque o nome do container se o Compose usar outro sufixo):

```bash
docker port vanep-api-java-postgres-1 5432
```

Deve aparecer algo como **`0.0.0.0:5432->5432/tcp`** (ou a porta que escolheu em **`POSTGRES_PORT`**). Se aparecer **“no public port … published”**, o Compose não publicou a porta — reveja o `.env` e volte a criar o serviço (`make down` e `make db-up`, ou `make nuke` se aceitar apagar o volume local).

### 5. Tudo no Docker (API + Postgres)

```bash
make up-build
```

A API fica exposta em **`http://127.0.0.1:${APP_PORT}/`** (por defeito **8080**). Não rode **`make boot-run`** em simultâneo na mesma porta HTTP sem mudar **`APP_PORT`** ou a porta do servidor Spring — os dois serviços disputariam a **8080**.

#### Logs da API no Docker

O profile **`docker`** grava o log em **`/app/logs/vanep-api.log`** (além do console), com rotação: 10 MB por arquivo, 14 dias de histórico e teto de 1 GB. O compose monta esse diretório no host por **`VANEP_LOG_DIR`** (default **`./logs`**, ignorado pelo git), então o histórico sobrevive à recriação do container a cada deploy. No servidor, aponte **`VANEP_LOG_DIR`** para um diretório com dono **1500:1500** (ver `.env.example`). O log do Docker (`docker logs`) também tem rotação: 5 arquivos de 20 MB.

### 6. Testar sem subir o Postgres

Os testes Maven usam **H2**; não precisam de Docker:

```bash
make test
```

### Resolução rápida de erros

| Sintoma | Causa provável | O que fazer |
| --- | --- | --- |
| **address already in use** na **5432** | Postgres do sistema ou outro processo na porta | Parar **`postgresql@…-main`** ou mudar **`POSTGRES_PORT`** no `.env` |
| **password authentication failed** para **`postgres`** | A app está a ligar ao **Postgres errado** (ex.: sistema em vez do container) ou credenciais diferentes | Garantir **`docker port … 5432`** com mapeamento; alinhar **`.env`** com o container; testar com **`make db-psql`** |
| **Connection refused** a **`127.0.0.1:5432`** | Nada a ouvir nessa porta no host | Subir **`make db-up`** e confirmar **`docker port`**; se parou o Postgres do sistema, o Docker **tem** de publicar a porta |
| **`killall 5432`** não faz nada | `killall` usa **nome do executável**, não o número da porta | Usar **`systemctl`** / **`ss`** como acima |

---

## Configuração: `.env`, perfil `local` e arquivos Spring

### `.env` na raiz (Docker Compose)

O **`docker-compose.yml`** não incorpora credenciais no repositório. Os serviços **postgres** e **vanep** usam **`env_file: .env`**: você precisa ter um arquivo **`.env`** na raiz (copiado de `.env.example` e preenchido).

| Variável | Uso |
| --- | --- |
| `POSTGRES_DB` | Nome do banco no Postgres |
| `POSTGRES_USER` | Usuário do Postgres |
| `POSTGRES_PASSWORD` | Senha do Postgres |
| `POSTGRES_PORT` | Porta no **host** mapeada para o Postgres no container (ex.: `5432`) |
| `APP_PORT` | Porta no **host** mapeada para a API no container (ex.: `8080`) |

O `.env` está listado no **`.gitignore`** — não versione segredos. O **`.env.example`** versionado contém só os nomes dos campos (vazios); copie e preencha antes do primeiro `docker compose up` ou `make db-up`.

No serviço **`vanep`**, o Compose ainda define **`POSTGRES_HOST=postgres`** (nome do serviço na rede Docker) e **`SPRING_PROFILES_ACTIVE=docker`** — não precisa repetir isso no `.env`.

### API na máquina com Maven (`spring-boot:run`) — perfil `local`

Para rodar a app **fora** do container com `./mvnw spring-boot:run` ou `make dev` / `make boot-run`, o plugin Spring Boot ativa o perfil **`local`** (configurado no `pom.xml`).

- **`application.properties`** — configuração comum (nome da app, JPA, Flyway), **sem** datasource. Propriedades opcionais **`vanep.security.*`** são lidas por **`SecurityConfig`** (Basic, CORS, Swagger público ou não).
- **`application-local.properties`** — JDBC no host (`127.0.0.1`) com placeholders **`${POSTGRES_*}`** (sem senhas no Git). O **`make boot-run`** / **`make dev`** fazem `source` do **`.env`** na raiz antes de iniciar a JVM; sem `.env`, exporte **`POSTGRES_*`** manualmente ou defina-as na IDE.

Alinhe **`POSTGRES_PORT`** no `.env` com o mapeamento do Compose (por padrão `jdbc:postgresql://127.0.0.1:<POSTGRES_PORT>/<POSTGRES_DB>`).

### Cursor / VS Code

O **`.vscode/launch.json`** passa **`-Dspring.profiles.active=local`** para alinhar com o Maven.

---

## OpenAPI (Swagger)

- **Swagger UI:** `http://127.0.0.1:<porta>/swagger-ui.html`
- **Especificação OpenAPI (JSON):** `http://127.0.0.1:<porta>/v3/api-docs`
- No perfil **`test`** a documentação SpringDoc fica desligada (`springdoc.*.enabled=false`) para reduzir ruído nos logs.

---

## Autenticação (OAuth2 + Spring Authorization Server)

A Vanep replica o esquema de OAuth2 a própria API é o **Authorization Server** e
também o **Resource Server**.

| Papel | Como |
|---|---|
| **Authorization Server** | Endpoints OAuth2 padrão: `/oauth2/authorize`, `/oauth2/token`, `/oauth2/jwks`. Fluxo **authorization code + PKCE** (cliente público, sem secret — igual ao `token_endpoint_auth_method: none` do vanep-frontend). |
| **Tela de login** | Servida pela própria API (Thymeleaf) em **`/login`** — fundo preto, marca Vanep, e-mail + senha. É a tela mostrada durante o fluxo de autorização. |
| **Login social (Google)** | Botão **"Entrar com Google"** (OAuth2 Client / OIDC). Aparece só quando há `GOOGLE_CLIENT_ID` configurado. |
| **Resource Server** | Rotas **`/api/**`** são protegidas por **JWT** (Bearer). Sem token → **401**. Ex.: `GET /api/user/me` devolve o perfil da conta autenticada (consumido pelo front como "userinfo"), incluindo `pendingEmail` (só se houver token de verificação aberto) e `nameChangeAvailableAt` / `phoneChangeAvailableAt` / `emailChangeAvailableAt` (instantes ISO quando o cooldown ainda bloqueia a próxima mudança; omitidos/`null` caso contrário). |
| **Senhas** | **Argon2id + pepper** (HMAC-SHA256 com `VANEP_PASSWORD_PEPPER`) **vinculado ao `token` estável do usuário**. O token entra no pepper e não fica gravado dentro do hash, então copiar só a coluna `password` para outra conta não autentica. O `token` está na mesma linha e também sai no JWT (`uid`): trocar `password` e `token` juntos faz o hash copiado voltar a valer. Hashes antigos, sem vínculo, continuam válidos e são regravados nesse formato no primeiro login bem-sucedido — não há reset em massa. O segredo do cliente OAuth usa o mesmo Argon2 e o mesmo pepper, sem token; senha de conta só é gravada por `UserPasswordEncoder`, que exige o token. |

### Login com Google (cadastro em 2 passos)

Como o Google não fornece CPF (e `user.document` é obrigatório), o login social usa **cadastro em
2 passos**:

1. Usuário entra com o Google. Se já existe conta (vínculo em `oauth_account`, ou conta local com o
   mesmo e-mail verificado → vincula automaticamente), entra direto.
2. Se é a primeira vez, vai para **`/signup/complete`** — escolhe **cliente/motorista** e preenche
   CPF, telefone, etc. Só então a conta (`users` + `oauth_account`) é criada e o fluxo OAuth segue.

> Config no Google Cloud Console: OAuth Client tipo *Web application*, redirect URI
> **`http://localhost:8080/login/oauth2/code/google`**. Defina `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` no `.env`.

### Cadastro por e-mail/senha (cliente e motorista)

Telas públicas servidas pela API (Thymeleaf):

- **`/signup`** — escolha entre **cliente** ou **motorista**.
- **`/signup/client`** — cria `users` (tipo `CLIENT`) + perfil `client`.
- **`/signup/driver`** — cria `users` (tipo `DRIVER`) + perfil `driver` (entra como `PENDING`, só recebe propostas após aprovação).

Ao concluir, o usuário é levado a `/login?registered`. E-mail e documento (CPF) são únicos.

### Ambientes

| | Dev | Staging | Produção (ainda sem servidor) |
| --- | --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | `docker` ou `local` | `docker,staging` | `docker,prod` |
| `VANEP_OAUTH_ISSUER` | *(vazio)* | `https://api-staging.vanep.com.br` | `https://api.vanep.com.br` |
| `VANEP_APP_BASE_URL` | `http://localhost:8080` | `https://api-staging.vanep.com.br` | `https://api.vanep.com.br` |
| `VANEP_DEEPLINK_BASE_URL` | `http://localhost:3000` | `https://staging.vanep.com.br` | `https://www.vanep.com.br` |
| `VANEP_OAUTH_REDIRECT_URIS` | `http://localhost:3000/api/auth/callback/vanep` | `https://staging.vanep.com.br/api/auth/callback/vanep` | `https://www.vanep.com.br/api/auth/callback/vanep` |
| `VANEP_OAUTH_POST_LOGOUT_REDIRECT_URIS` | `http://localhost:3000` | `https://staging.vanep.com.br` | `https://www.vanep.com.br` |

Em produção o host é sempre o `www`: `vanep.com.br` redireciona para ele, e o Android não verifica App Links com redirect.

O push na `staging` publica no servidor de staging (`.github/workflows/cd.yml`); o push na `main` não publica nada enquanto não existir produção.

### Variáveis de ambiente (ver `.env.example`)

| Variável | Default | Descrição |
| --- | --- | --- |
| **`VANEP_PASSWORD_PEPPER`** | *(obrigatório)* | Pepper global do Argon2 (HMAC-SHA256 antes do hash, junto com o `token` do usuário). **Gere uma vez e nunca troque** após ter usuários. `openssl rand -hex 32` |
| **`VANEP_REMEMBER_ME_KEY`** | *(obrigatório)* | Chave HMAC do cookie "lembrar-me". `openssl rand -hex 32` |
| **`VANEP_OAUTH_JWK_PRIVATE_KEY`** | *(vazio = efêmera)* | Chave RSA privada (PEM) para assinar JWTs. Em dev pode deixar vazio (chave efêmera gerada no boot). **Obrigatório em staging e produção.** |
| **`VANEP_OAUTH_JWK_PUBLIC_KEY`** | *(vazio = efêmera)* | Chave RSA pública (PEM). Par da privada. **Obrigatório em staging e produção.** |
| **`VANEP_OAUTH_JWK_KEY_ID`** | `vanep-rsa-key` | Identificador da chave no JWKS. |
| **`VANEP_OAUTH_ISSUER`** | *(vazio)* | URL pública da API usada como `iss` nos JWTs. Vazio em dev (sem validação). Staging e produção: ver [Ambientes](#ambientes). |
| **`VANEP_APP_BASE_URL`** | `http://localhost:8080` | URL base da API para links nos e-mails (verificação, reset). Staging e produção: ver [Ambientes](#ambientes). |
| **`VANEP_DEEPLINK_BASE_URL`** | `http://localhost:3000` | Site dos deeplinks do app (`/deeplink/...`) usados no push, nas notificações, nos e-mails e nos convites. Staging e produção: ver [Ambientes](#ambientes). |
| **`VANEP_OAUTH_CLIENT_ID`** | `vanep-frontend` | ID do cliente público (PKCE) dos frontends. |
| **`VANEP_OAUTH_REDIRECT_URIS`** | | Callbacks permitidas (separadas por vírgula). |
| **`VANEP_OAUTH_POST_LOGOUT_REDIRECT_URIS`** | | URIs de redirecionamento pós-logout (separadas por vírgula). |
| **`VANEP_OAUTH_ACCESS_TOKEN_TTL_MINUTES`** | `15` | TTL do access token. |
| **`VANEP_OAUTH_REFRESH_TOKEN_TTL_DAYS`** | `90` | TTL do refresh token. |
| **`GOOGLE_CLIENT_ID`** | *(vazio = desligado)* | Client ID do Google OAuth. Sem ele o botão "Entrar com Google" não aparece. |
| **`GOOGLE_CLIENT_SECRET`** | *(vazio)* | Client secret do Google OAuth. |
| **`VANEP_LOGIN_MAX_ATTEMPTS`** | `5` | Tentativas de login erradas antes de bloquear a conta. |
| **`VANEP_LOGIN_LOCK_MINUTES`** | `15` | Minutos de bloqueio após exceder tentativas. |
| **`VANEP_RATE_LIMIT_ENABLED`** | `true` | Habilita rate limit por IP. |
| **`VANEP_RATE_LIMIT_CAPACITY`** | `30` | Máximo de requests por janela de tempo. |
| **`VANEP_RATE_LIMIT_WINDOW_SECONDS`** | `60` | Janela do rate limit em segundos. |
| **`VANEP_SEED_ENABLED`** | `false` | `true` cria admin de teste no boot (`admin@vanep.com.br` / `password`). |

Para variáveis de e-mail, ver a seção **E-mail** abaixo.

### Logout (SSO)

O frontend (NextAuth) revoga os tokens OAuth2 ao fazer logout, mas a **sessão HTTP do Spring** (criada pelo login social com Google ou pelo form login) permanece ativa no navegador. Sem invalidá-la, o próximo `/oauth2/authorize` re-autentica automaticamente sem mostrar a tela de login.

Para resolver, a API expõe o endpoint **`GET /auth/sso-logout`**:

1. Invalida a sessão HTTP do Spring (`HttpSession.invalidate()`)
2. Limpa o `SecurityContext`
3. Redireciona para a URI informada em `redirect_uri` (validada contra `VANEP_OAUTH_POST_LOGOUT_REDIRECT_URIS`)

**Fluxo completo de logout (frontend → backend):**

1. Frontend chama `signOut({ redirect: false })` do NextAuth (limpa JWT + revoga tokens)
2. Frontend redireciona o navegador para `/api/auth/sso-logout` (rota Next.js)
3. Rota Next.js redireciona para `${AUTH_URL}/auth/sso-logout?redirect_uri=${NEXTAUTH_URL}`
4. Backend invalida a sessão e redireciona de volta ao frontend

### Usuário de teste (dev)

No perfil **`local`** o seed vem habilitado. Também dá para semear sob demanda:

```bash
make db-seed   # cria admin@vanep.com.br / password
```

---

## Geolocalização (Google Places)

A geografia da Vanep é uma **árvore única e compartilhada** — `country → state → city → district ⟲` — construída sob demanda a partir do Google Places. Motorista e cliente atravessam a mesma normalização, então caem no mesmo nó por construção; sem isso o ponto de embarque do cliente nunca casaria com a área do motorista.

### O que é curado e o que nasce sozinho

| Nível | Origem |
|---|---|
| `country` | **curado.** País ausente é decisão de negócio ("não atendemos aqui"), não dado faltando — a API responde `400` |
| `state`, `city`, `district` | criados sob demanda pelo resolver, a partir dos `addressComponents` do Places |

Duas colunas curadas moram em `state`: `requires_district` (e o override opcional `city.requires_district`) respondem *"o motorista pode declarar esta cidade inteira como área de atuação?"*. No DF um único município cobre 5.800 km², então lá a resposta é não. O Google não tem como responder isso — é política de produto.

### Três chaves, não uma

A restrição de aplicação do Google é **exclusiva por tipo**: uma chave é restrita por IP **ou** por referrer **ou** por package+SHA-1 — nunca por dois. Daí precisarmos de uma por superfície:

| Chave | Restrição | Onde vive | Chama |
|---|---|---|---|
| servidor | endereço IP | `.env` desta API | `Place Details` |
| web | referrer HTTP | `vanep-frontend` | autocomplete |
| Android | package + SHA-1 | `vanep-mobile` | autocomplete |
| iOS | bundle id | `vanep-mobile` | autocomplete |

Todas com `API restrictions → Restrict key → Places API (New)`. Atenção: é a **"(New)"** — a legada tem outro contrato de `addressComponents` e o código não serve para ela.

Para criar as chaves do zero, veja [`docs/google-places-keys.md`](docs/google-places-keys.md).

### O backend não faz proxy de autocomplete

Proxiar adicionaria uma ida ao servidor **a cada tecla**, sem ganho. O autocomplete roda no cliente (web/mobile) com a chave da plataforma; o backend só chama `Place Details`, e nunca confia em componentes enviados pelo cliente — recebe apenas o `placeId` e re-resolve.

### O `sessionToken` atravessa a fronteira

Quem chama o `Place Details` é o backend, então o cliente envia o `sessionToken` junto do `placeId` e o backend repassa. Sem o mesmo token, os autocompletes e o `Place Details` não são reconhecidos como uma sessão.

**O que isso economiza, na prática: quase nada — e é de propósito.** A regra do Google depende de em qual SKU a sessão *encerra*:

| A sessão encerra em | Autocompletes | `Place Details` |
|---|---|---|
| **Essentials** ← o nosso caso | os **12 primeiros** são cobrados; do 13º em diante, grátis | Essentials |
| Pro / Enterprise | todos grátis | cobrado na faixa **Enterprise + Atmosphere** |
| Essentials **IDs Only** | todos cobrados, como se não houvesse sessão | grátis |

Com o debounce de 350ms do cliente, praticamente nenhuma sessão passa de 12 requests — ou seja, encerrando em Essentials o token não muda a fatura. Quem segura o custo é o **debounce** e o **field mask**, não ele.

Encerrar em Pro para zerar os autocompletes é armadilha, não otimização: troca um punhado de eventos a US$ 2,83/1.000 pelo `Place Details` na faixa mais cara da plataforma.

Então por que manter o token? Porque ele é a única defesa contra o cenário do 13º request em diante (busca longa, digitação sem pausa, debounce afrouxado no futuro), custa uma string no payload, e é o que a documentação do Google pede. É seguro barato — só não é o que paga a conta.

Por isso o cache de `Place Details` é **ciente da sessão**:

```
requisição COM sessionToken  →  SEMPRE chama o Google (encerra a sessão)
                                e atualiza o cache
requisição SEM sessionToken  →  serve do cache; só chama em miss
```

Servir do cache quando há token deixaria a sessão aberta, sem o `Place Details` que a encerra — e o Google passaria a cobrar os autocompletes como se não houvesse sessão nenhuma.

### Custo

Desde 1º de março de 2025 não há mais crédito mensal fixo: a cota gratuita é **por SKU**, reseta dia 1º e não acumula.

| SKU | Quem chama | Grátis/mês | Depois | ≈ BRL / 1.000 |
|---|---|---|---|---|
| Place Details Essentials | backend | 10.000 | US$ 5,00 / 1.000 | R$ 29,35 |
| Place Details Essentials **IDs Only** | — | ilimitado | — | R$ 0 |
| Autocomplete Requests | web/mobile | 10.000 | US$ 2,83 / 1.000 | R$ 16,61 |
| Autocomplete **Session Usage** | — | ilimitado | US$ 0 | R$ 0 |

O *field mask* decide o SKU. O mask padrão (`id,formattedAddress,addressComponents`) cai inteiro em *Place Details Essentials* — uma cobrança só. **Não acrescente campo sem conferir em qual SKU ele cai**: `displayName`, por exemplo, é Pro e é cobrado por cima.

Na prática: 1 busca = 1 `Place Details` + os autocompletes que a digitação gerou (4 a 6 com o debounce atual); 1 endereço salvo = 1; 1 escola resolvida = 1. Isso põe o gratuito em torno de **2.000 buscas/mês**, e depois dele a ordem de grandeza é **R$ 110–130 por 1.000 buscas**.

Uma quota diária no console é o freio contra fatura surpresa — e ela é **por projeto**, não por chave: dev e produção dividem o mesmo teto enquanto estiverem no mesmo projeto Cloud.

> **Não confunda com a tabela da Places API legada**, que é o que o console mostra primeiro e chega a US$ 17,00 / 1.000 (≈ R$ 99,80) no `Places Details`. `Find Place`, `Query Autocomplete`, `Nearby Search` e `Places Photo` são SKUs legadas e **nenhuma delas existe neste código**. Os valores em BRL acima usam o câmbio de R$ 5,87/US$ que o console aplicava em 06/09/2026 — confira o seu antes de orçar.

### Erros: de quem é a culpa

A distinção não é cosmética — define se o usuário deve agir ou esperar:

| Origem | HTTP | Significa |
|---|---|---|
| `400`, `404` do Google | `400` | o `placeId` do cliente não presta |
| `401`, `403`, `429`, `5xx` | `503` | credencial, quota ou fornecedor fora do ar — problema nosso |

Um `403` costuma ser **a chave**, não o código. Confira `error.details[].reason` antes de qualquer outra hipótese — `API_KEY_IP_ADDRESS_BLOCKED`, `SERVICE_DISABLED` e estouro de quota são coisas diferentes.

Foi restringir a chave de servidor por IP que motivou a chave de dev compartilhada de hoje: IP residencial é dinâmico, então a chave morria sozinha e o sintoma chegava como "algo deu errado". Os porquês e o rumo estão em [`docs/google-places-keys.md`](docs/google-places-keys.md) e no `.env.example`.

### Nenhum teste chama a API real

Constituição, regra 50. A suíte roda sem rede e sem credencial: tudo é mockado com as fixtures em `src/test/resources/fixtures/places/`, coletadas **uma vez** num spike manual.

A regra é aplicada por configuração, não por disciplina — `application-test.properties` aponta `vanep.google.places.base-url` para `http://localhost:1`, então uma chamada não mockada morre em *connection refused* em vez de consumir quota paga. O `PlacesTestIsolationTest` falha se alguém apontar o profile de teste para um host real.

## Redis local

O Redis de dev roda no container **`redis`**, no profile **`redis`** do Compose. Os alvos do `make` já ativam o profile; para `docker compose` direto, o `.env.example` traz **`COMPOSE_PROFILES=mailpit,redis`**. Em produção o Redis é instalado no host (`apt install redis-server`) e o container não sobe.

```bash
make redis-up      # sobe o Redis em 127.0.0.1:6379
make redis-cli     # abre o redis-cli autenticado
```

O acesso vem do `.env` (`REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`; em dev a senha é `redis`). O Redis não tem usuário, só senha. Para ver as chaves num cliente gráfico (TablePlus, RedisInsight), crie uma conexão do tipo Redis com host `127.0.0.1`, porta `6379`, usuário vazio e essa senha.

### O que fica no Redis

| Chave | Conteúdo | TTL |
|---|---|---|
| `vanep:cache:places-details::*` | Cache de Place Details do Google | `GOOGLE_PLACES_CACHE_TTL_MINUTES` (24h) |
| `vanep:cache:viacep::*` | Cache de CEP do ViaCEP | `VIACEP_CACHE_TTL_MINUTES` (7 dias) |
| `vanep:login-attempts:<email>` | Falhas de login (bloqueio contra força bruta) | `VANEP_LOGIN_LOCK_MINUTES` (15 min), renovado a cada falha |
| `vanep:rate-limit:<auth\|places\|viacep>:*` | Contadores de rate limit | janela de cada limite |

**Se o Redis cair, nada quebra.** Places e ViaCEP seguem respondendo sem cache, e os contadores de login e rate limit passam para a memória da instância (zeram no deploy, como antes do Redis). Depois de uma falha a API para de tentar o Redis por 30s, para não pagar o timeout (1s, `REDIS_TIMEOUT`/`REDIS_CONNECT_TIMEOUT`) a cada requisição; depois disso testa de novo e, se ele voltou, retoma sozinha. A queda aparece uma vez no log como `Redis unavailable`.

**Dentro do Docker** a API não usa `REDIS_HOST` (lá `127.0.0.1` é o próprio container): o host vem de `REDIS_DOCKER_HOST` e, sem ele, é o serviço `redis` (dev). Nos testes o Redis não é usado (`vanep.redis.enabled=false` e `spring.cache.type=simple`).

### Redis em produção (host da VPS)

1. `apt install redis-server` e defina `requirepass` em `/etc/redis/redis.conf`.
2. Faça o Redis escutar também no IP da bridge do Docker, além do loopback: `bind 127.0.0.1 -172.17.0.1` (confira o IP com `ip addr show docker0`). O `-` torna esse endereço opcional: se o Redis subir antes do Docker, ele não morre por não achar a interface (a API segue sem Redis até um `systemctl restart redis-server`).
3. Limite a memória (VPS pequena): `maxmemory 128mb` e `maxmemory-policy allkeys-lru`.
4. **Não** libere a porta 6379 para fora. Como o UFW bloqueia por padrão o tráfego dos containers para o host, libere só as redes do Docker: `ufw allow from 172.16.0.0/12 to any port 6379 proto tcp`.
5. No `.env` do servidor: `REDIS_DOCKER_HOST=host.docker.internal` e `REDIS_PASSWORD=<requirepass>`. O compose já mapeia `host.docker.internal` para o host (`extra_hosts: host-gateway`).
6. `systemctl restart redis-server` e recrie os containers.

## E-mail (verificação de conta e reset de senha)

A API envia e-mails transacionais em dois fluxos: **verificação de e-mail** (no cadastro por e-mail/senha) e **reset de senha** (esqueci minha senha). O login exige e-mail verificado — sem e-mail funcional, usuários cadastrados por e-mail/senha não conseguem logar.

### Desenvolvimento local (Mailpit)

O **[Mailpit](https://mailpit.axllent.org/)** já está configurado no `docker-compose.yml`. Ele captura todos os e-mails enviados pela aplicação sem precisar de conta, API key ou domínio verificado.

O serviço fica no profile **`mailpit`** do Compose. Os alvos do `make` já ativam o profile; para `docker compose` direto, o `.env.example` traz **`COMPOSE_PROFILES=mailpit`**. Se o seu `.env` é anterior a isso, adicione essa linha. Em produção o profile fica desligado e o e-mail sai pelo SMTP real.

```bash
make mail-up       # sobe só o Mailpit
make dev           # sobe Postgres + Mailpit + API (tudo de uma vez)
```

| Serviço | URL |
| --- | --- |
| **SMTP** (usado pela app) | `localhost:1025` |
| **UI web** (ver e-mails capturados) | `http://localhost:8025` |

O perfil `local` (`application-local.properties`) já aponta para `localhost:1025` sem autenticação — não precisa configurar nada no `.env` além do que já vem no `.env.example`.

Para **desativar** o envio de e-mails completamente (e-mails vão só pro log da aplicação):

```
VANEP_MAIL_ENABLED=false
```

> **Atenção:** com mail desativado, usuários cadastrados via e-mail/senha não conseguem logar, pois o login exige e-mail verificado. Use só em testes onde você verifica o token manualmente no log.

### Variáveis de e-mail (ver `.env.example`)

| Variável | Default | Descrição |
| --- | --- | --- |
| `MAIL_HOST` | `localhost` | Host SMTP |
| `MAIL_PORT` | `1025` | Porta SMTP |
| `MAIL_USERNAME` | *(vazio)* | Usuário SMTP (vazio em dev) |
| `MAIL_PASSWORD` | *(vazio)* | Senha SMTP (vazio em dev) |
| `VANEP_MAIL_FROM` | `no-reply@vanep.com.br` | Endereço remetente |
| `VANEP_MAIL_ENABLED` | `true` | `false` desativa envio (só log) |
| `VANEP_MAIL_VERIFICATION_TTL_HOURS` | `24` | Validade do link de verificação |
| `VANEP_MAIL_RESET_TTL_MINUTES` | `60` | Validade do link de reset de senha |

---

## Notificações (no app e push pelo Firebase Cloud Messaging)

Cada evento abaixo vira uma **notificação gravada** na tabela `notification`, listada na aba de notificações do app, e um **push** pelo FCM (API HTTP v1, via `firebase-admin`) para todos os aparelhos registrados do usuário. Tudo acontece de forma assíncrona e **depois do commit**: uma falha do FCM nunca desfaz a operação de negócio, e uma transação desfeita não gera nem notificação nem push. A notificação é gravada antes do push, então aparece no app mesmo com o push desligado ou o FCM fora do ar.

### Configuração

| Variável | Default | Descrição |
| --- | --- | --- |
| `FIREBASE_CREDENTIALS_PATH` | *(vazio)* | Caminho do JSON da conta de serviço do Firebase. Vazio ou ausente: push desligado (aviso no log, a aplicação sobe normal). Apontando para arquivo ausente ou inválido: a aplicação não sobe. |

- **Maven na máquina:** a aplicação lê o caminho do `.env` direto.
- **Docker Compose:** o `.env` guarda o caminho **no host**. O compose monta o arquivo como somente leitura em `/run/secrets/firebase-credentials.json` e passa esse caminho para o container. O arquivo precisa ser legível pelo UID 1500 (`chown root:1500` + `chmod 640`).
- O JSON é credencial: nunca entra no repositório. O `.env.example` traz o passo a passo.
- Os testes nunca falam com o Firebase: sem a variável no profile de teste, o push fica desligado, e os testes de envio usam o `FirebaseMessaging` mockado.

### Registro de aparelho

Os dois endpoints exigem usuário autenticado (qualquer tipo) e respondem `204`.

| Método | Rota | Corpo | Efeito |
| --- | --- | --- | --- |
| `POST` | `/api/devices` | `{"fcmToken": "...", "platform": "ANDROID" \| "IOS" \| "WEB"}` | Registra o token para o usuário logado. Idempotente. Um token já registrado por outro usuário passa para quem logou por último no aparelho. |
| `DELETE` | `/api/devices/{fcmToken}` | — | Remove o token, se for do usuário logado (chamar no logout). Token de outro usuário ou desconhecido: nada muda. |

Tokens que o FCM devolve como `UNREGISTERED` ou `INVALID_ARGUMENT` são removidos automaticamente no envio.

### Notificações no app

Todos os endpoints exigem usuário autenticado e só enxergam as notificações de quem chama.

| Método | Rota | Resposta |
| --- | --- | --- |
| `GET` | `/api/notifications?page=&size=` | Página (padrão 20), mais recentes primeiro: `token`, `type`, `title`, `body`, `data`, `createdAt`, `readAt` (`null` = não lida). |
| `GET` | `/api/notifications/unread-count` | `{"count": n}`, para o badge. |
| `POST` | `/api/notifications/{token}/read` | `204`. Idempotente: mantém o primeiro `readAt`. Notificação de outro usuário ou desconhecida: `403`. |
| `POST` | `/api/notifications/read-all` | `204`. Marca como lidas todas as do usuário. |

### Eventos e `data.type`

Todo push leva `data.type`, que o app usa para escolher a tela, `data.notificationToken`, para marcar a notificação como lida ao tocar, `data.deeplink` e o token do recurso quando há um. A notificação gravada guarda o mesmo `type` e os mesmos campos em `data`.

| Evento | Quem recebe | `data.type` | Outros campos de `data` |
| --- | --- | --- | --- |
| Nova mensagem no chat | A outra parte da conversa | `CHAT_MESSAGE` | `conversationToken`, `counterpartName`, `deeplink` |
| Novo pedido | Motorista | `SERVICE_REQUEST_RECEIVED` | `serviceRequestToken`, `deeplink` |
| Pedido recusado | Cliente | `SERVICE_REQUEST_DECLINED` | `serviceRequestToken`, `deeplink` |
| Pedido encerrado (família fechou com outro motorista) | Motorista | `SERVICE_REQUEST_WITHDRAWN` | `serviceRequestToken`, `deeplink` |
| Pedido quase vencendo (24 h antes) | Motorista | `SERVICE_REQUEST_EXPIRING` | `serviceRequestToken`, `deeplink` |
| Nova proposta | Cliente | `PROPOSAL_RECEIVED` | `proposalToken`, `deeplink` |
| Ajuste pedido na proposta | Motorista | `PROPOSAL_ADJUSTMENT_REQUESTED` | `proposalToken`, `deeplink` |
| Proposta aceita | Motorista | `PROPOSAL_ACCEPTED` | `proposalToken`, `contractToken`, `deeplink` |
| Proposta recusada | Motorista | `PROPOSAL_DECLINED` | `proposalToken`, `deeplink` |
| Proposta retirada | Cliente | `PROPOSAL_WITHDRAWN` | `proposalToken`, `deeplink` |
| Proposta mantida | Cliente | `PROPOSAL_KEPT` | `proposalToken`, `deeplink` |
| Proposta quase vencendo (24 h antes) | Cliente | `PROPOSAL_EXPIRING` | `proposalToken`, `deeplink` |
| Ajuste sem resposta (24 h antes) | Motorista | `PROPOSAL_ADJUSTMENT_EXPIRING` | `proposalToken`, `deeplink` |
| Contrato pronto (quando atrasa ou recupera falha) | Cliente | `CONTRACT_DOCUMENT_READY` | `contractToken`, `deeplink` |
| Contrato aguardando assinatura do motorista | Motorista | `CONTRACT_AWAITING_DRIVER_SIGNATURE` | `contractToken`, `deeplink` |
| Assinatura quase vencendo (24 h antes) | Quem está na vez de assinar | `CONTRACT_SIGNATURE_EXPIRING` | `contractToken`, `deeplink` |
| Contrato assinado pelas duas partes | Cliente e motorista | `CONTRACT_SIGNED` | `contractToken`, `deeplink` |
| Início do transporte (dia de início, às 6 h) | Cliente e motorista | `CONTRACT_STARTED` | `contractToken`, `deeplink` |
| Contrato cancelado | A outra parte ou ambas | `CONTRACT_CANCELLED` | `contractToken`, `deeplink` |
| Cadastro do motorista aprovado | Motorista | `DRIVER_APPROVED` | `deeplink` |
| Cadastro do motorista recusado | Motorista | `DRIVER_REJECTED` | `deeplink` |

Título e corpo vêm de `messages_pt_BR.properties` (chaves `notification.*`) e ficam gravados como foram enviados. O push de chat leva o nome de quem enviou, mas **não** o texto da mensagem, que é cifrado no banco e não deve trafegar pelo FCM.

---

## Banco de dados (PostgreSQL + Flyway)

- **Flyway** aplica migrações em `src/main/resources/db/migration` na subida da aplicação. O projeto inclui **`flyway-database-postgresql`** no Maven (PostgreSQL 17.x com Flyway 10+).
- **Perfis Spring:**
  - **`local`** — datasource em **`application-local.properties`** (Maven na máquina, Postgres normalmente em `127.0.0.1`).
  - **`docker`** — datasource em **`application-docker.properties`** (porta **5432** na rede entre containers; não use `POSTGRES_PORT` do host no JDBC). Variáveis `POSTGRES_*` vêm do ambiente (`.env` no Compose / CI).
  - **`test`** — H2 em memória; Flyway desligado e schema gerado pelas entidades JPA (`ddl-auto=create-drop`), já que o SQL das migrações é específico de PostgreSQL.
- **Numeração das migrações:** a CI roda `scripts/check-migrations.sh` (localmente: `make check-migrations`) e falha se duas migrações tiverem a mesma versão ou se uma migração nova ficar com versão menor ou igual à última da `main`. Se falhar depois de atualizar a branch, renomeie a sua migração para o próximo número livre.

Evite usar **`localhost`** no JDBC no host se o Postgres do Docker só estiver escutando em **IPv4** no mapeamento da porta — **`127.0.0.1`** costuma ser mais previsível que **`localhost`** (IPv6).

Atalhos **Make** (recomendado): `make dev` sobe só o Postgres (via Compose), espera a porta TCP em **`127.0.0.1`** conforme o **`POSTGRES_PORT`** no seu `.env`, e roda **`spring-boot:run`** com perfil **`local`**.

Equivalente manual:

```bash
cp .env.example .env   # preencher POSTGRES_* , POSTGRES_PORT e APP_PORT
docker compose up -d postgres
set -a && . ./.env && set +a && ./mvnw spring-boot:run
```

Stack completa (API + Postgres em Docker), com rebuild:

```bash
make up-build
# ou: docker compose up -d --build
```

Dados do Postgres persistem no volume Docker **`vanep-postgres-data`**.

---

## Makefile (atalhos)

Na raiz do repositório (com `make` instalado):

| Alvo | O que faz |
| --- | --- |
| `make env` | Gera um **`.env`** pronto para dev a partir do `.env.example`, com os segredos (`VANEP_PASSWORD_PEPPER`, `VANEP_REMEMBER_ME_KEY`) gerados via `openssl rand -hex 32`. Idempotente: não sobrescreve um `.env` existente |
| `make setup-env` | Falha com mensagem útil se **`.env`** não existir (obrigatório para Compose e recomendado para `boot-run`) |
| `make dev` | `setup-env` → sobe Postgres + Mailpit → espera porta → **`./mvnw spring-boot:run`** (perfil **local**, `.env` carregado pelo Make) |
| `make db-up` | Exige **`.env`**; `docker compose up -d postgres` |
| `make db-down` | `docker compose stop postgres` |
| `make db-logs` | Logs do Postgres (`docker compose logs -f postgres`) |
| `make db-psql` | **`psql`** no container com o usuário e o banco definidos no `.env` |
| `make mail-up` | Sobe o Mailpit (`docker compose up -d mailpit`) — UI em `http://localhost:8025` |
| `make mail-down` | `docker compose stop mailpit` |
| `make mail-logs` | Logs do Mailpit (`docker compose logs -f mailpit`) |
| `make redis-up` | Sobe o Redis de dev (`docker compose up -d redis`) em `127.0.0.1:6379`, senha `REDIS_PASSWORD` do `.env` |
| `make redis-down` | `docker compose stop redis` |
| `make redis-logs` | Logs do Redis (`docker compose logs -f redis`) |
| `make redis-cli` | **`redis-cli`** no container, já autenticado (ex.: `KEYS *`, `TTL <chave>`, `MONITOR`) |
| `make redis-flush` | Apaga todas as chaves do Redis local (`FLUSHALL`) |
| `make up` | Exige **`.env`**; `docker compose up -d` — Postgres + Mailpit + API |
| `make up-build` | Igual ao `up`, com `--build` |
| `make down` | `docker compose down` |
| `make nuke` | `docker compose down -v` — remove volumes (**apaga dados locais do Postgres**) |
| `make restart` | `down` + `up` |
| `make logs` | Logs do serviço `vanep` |
| `make shell` | Shell no container da API (`docker compose exec vanep sh`) |
| `make docker-build` | `docker compose build` |
| `make pr <numero>` | Cria a branch **`N-<numero>`** a partir do HEAD atual, dá `git push -u origin` e abre a PR com `gh` (título **`N-<numero>`**). **Não comita nada** — só sobe o que já está comitado. Ex.: `make pr 27` → branch/PR `N-27` |
| `make lint` | `./mvnw spotless:check` |
| `make lint-fix` | `./mvnw spotless:apply` |
| `make test` | `./mvnw test` |
| `make test-coverage` / `make check` | `./mvnw verify` (Spotless + testes + JaCoCo ≥ 75 % linhas) |
| `make boot-run` | `setup-env` → `./mvnw spring-boot:run` (perfil **local**, `.env` via `source`) — Postgres precisa estar acessível (ex.: `make db-up`) |
| `make build` | `./mvnw package -DskipTests` |
| `make install` | `./mvnw install` — ciclo completo (compile + testes + package) e instala o artefato no repo local `~/.m2` |
| `make clean-install` | `./mvnw clean install` — limpa `target/` e roda o `install` do zero |
| `make clean` | `./mvnw clean` |

---

## Desenvolvimento local com Maven

Fluxo completo (`.env`, porta **5432**, Docker vs Postgres do sistema, erros comuns): ver a secção **Passo a passo: rodar o projeto** acima.

Clone o repositório e, na raiz:

```bash
chmod +x mvnw   # apenas se o arquivo não estiver executável
cp .env.example .env
# Edite .env (POSTGRES_* , POSTGRES_PORT e APP_PORT).
```

### Como rodar os testes

Os testes usam o perfil **`test`** (`src/test/resources/application-test.properties`): **H2 em memória** e **Flyway desligado** — não é necessário PostgreSQL para `./mvnw test` ou `./mvnw verify`.

| Objetivo | Com Make | Com Maven direto |
| --- | --- | --- |
| Rodar só os testes | `make test` | `./mvnw test` |
| Lint + testes + cobertura JaCoCo (≥ 75 % linhas) | `make test-coverage` ou `make check` | `./mvnw verify` |

Relatório HTML do JaCoCo:

- **`target/site/jacoco/index.html`**

Outros comandos úteis:

| Comando | Descrição |
| --- | --- |
| `./mvnw spring-boot:run` | Perfil **local** por padrão (ver `pom.xml`); precisa de variáveis **`POSTGRES_*`** no ambiente (ex.: `source .env`) e Postgres alinhado |
| `./mvnw package` | Gera o JAR em `target/` |
| `./mvnw spotless:check` / `spotless:apply` | Formatação |

### Cobertura de testes (JaCoCo)

- **`./mvnw verify`** inclui **`jacoco:check`**: mínimo **75 %** em **linhas**.
- **`VanepApplication`** está excluída do JaCoCo (só `main`).

---

## Docker e Compose

A imagem usa **multi-stage Dockerfile** (JDK 25 build, JRE 25 runtime). O **`Dockerfile`** define **`SPRING_PROFILES_ACTIVE=docker`** por padrão; o Compose pode reforçar o mesmo valor.

O **`docker-compose.yml`** define **postgres**, **mailpit**, **redis** e **vanep**, com **`env_file: .env`** para credenciais e portas no host. O serviço **vanep** usa **`POSTGRES_HOST=postgres`** e, sem `MAIL_HOST` no `.env`, **`mailpit`** como SMTP na rede interna.

Pensando no servidor de produção:

- **postgres** e **vanep** têm `restart: unless-stopped`, então voltam sozinhos após reboot.
- As portas do Postgres e do Mailpit são publicadas só em **`127.0.0.1`**. O Docker ignora o UFW, então publicar em `0.0.0.0` exporia o banco no IP público. Para acessar o banco de fora, use túnel SSH (`ssh -L 5432:127.0.0.1:5432 usuario@servidor`).
- O **mailpit** só sobe com o profile `mailpit` (ver [Desenvolvimento local (Mailpit)](#desenvolvimento-local-mailpit)).
- O **redis** só sobe com o profile `redis` (ver [Redis local](#redis-local)). Em produção o Redis é o do host (`apt install redis-server`): o profile fica desligado e o deploy nem baixa a imagem.

```bash
cp .env.example .env   # preencher
make docker-build && make up
```

Só Postgres para desenvolvimento com Maven na máquina:

```bash
make db-up
```

---

## CI no GitHub Actions

O workflow **`.github/workflows/ci.yml`** roda em `push` e `pull_request` para `main` e `master`:

1. **`./mvnw verify`** — Spotless, testes e cobertura JaCoCo ≥ **75 %** (linhas).

Artefato opcional: **`jacoco-html`**.

---

## Licença

MIT.
