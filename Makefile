MVNW = ./mvnw
COMPOSE = docker compose
# Mailpit e Redis ficam nos profiles "mailpit" e "redis" do compose (fora de produção). Os alvos
# do Make são de dev, então ativam os profiles mesmo para quem tem um `.env` antigo sem COMPOSE_PROFILES.
export COMPOSE_PROFILES ?= mailpit,redis
SERVICE = vanep
POSTGRES_SERVICE = postgres
MAILPIT_SERVICE = mailpit
REDIS_SERVICE = redis

ENV_FILE = .env
ENV_EXAMPLE = .env.example

.PHONY: up down nuke restart rebuild logs shell test test-coverage audit-n-plus-one audit-n-plus-one-suite check boot-run build clean \
	docker-build lint lint-fix check-migrations db-up db-down db-logs db-psql db-migrate db-seed up-build dev setup-env \
	mail-up mail-down mail-logs redis-up redis-down redis-logs redis-cli redis-flush install clean-install env pr

# Gera um `.env` pronto para dev a partir do `.env.example`, com os segredos
# obrigatórios (pepper, remember-me, segredo OAuth e chave do chat) gerados via `openssl rand -hex 32`.
# Idempotente: não sobrescreve um `.env` existente (evita trocar o pepper de quem já tem usuários).
env:
	@if [ -f $(ENV_FILE) ]; then \
		echo "=> $(ENV_FILE) já existe — não vou sobrescrever. Apague-o antes se quiser regerar."; \
	else \
		cp $(ENV_EXAMPLE) $(ENV_FILE); \
		sed -i "s|^VANEP_PASSWORD_PEPPER=.*|VANEP_PASSWORD_PEPPER=$$(openssl rand -hex 32)|" $(ENV_FILE); \
		sed -i "s|^VANEP_REMEMBER_ME_KEY=.*|VANEP_REMEMBER_ME_KEY=$$(openssl rand -hex 32)|" $(ENV_FILE); \
		sed -i "s|^VANEP_OAUTH_CLIENT_SECRET=.*|VANEP_OAUTH_CLIENT_SECRET=$$(openssl rand -hex 32)|" $(ENV_FILE); \
		sed -i "s|^VANEP_CHAT_ENCRYPTION_KEY=.*|VANEP_CHAT_ENCRYPTION_KEY=$$(openssl rand -hex 32)|" $(ENV_FILE); \
		echo "=> $(ENV_FILE) criado com segredos gerados. Pronto para 'make dev'."; \
	fi

# Docker Compose exige `.env` na raiz (sem defaults sensíveis no compose).
setup-env:
	@test -f $(ENV_FILE) || (echo "=> Crie $(ENV_FILE): rode 'make env' (gera tudo para dev) ou 'cp $(ENV_EXAMPLE) $(ENV_FILE)' e preencha POSTGRES_* , POSTGRES_PORT e APP_PORT." >&2 && exit 1)

up: setup-env
	$(COMPOSE) up -d

down:
	$(COMPOSE) down

nuke:
	$(COMPOSE) down -v

restart: down up

# Reconstrói a imagem antes de subir. Use após `git pull`: `restart` (e `up`)
# reusam a imagem `vanep-api:local` existente e NÃO recompilam o código novo.
rebuild: down up-build

logs:
	$(COMPOSE) logs -f $(SERVICE)

shell:
	$(COMPOSE) exec $(SERVICE) sh

docker-build:
	$(COMPOSE) build

db-up: setup-env
	$(COMPOSE) up -d $(POSTGRES_SERVICE)

db-down:
	$(COMPOSE) stop $(POSTGRES_SERVICE)

db-logs:
	$(COMPOSE) logs -f $(POSTGRES_SERVICE)

db-psql:
	$(COMPOSE) exec $(POSTGRES_SERVICE) sh -c 'psql -U "$$POSTGRES_USER" -d "$$POSTGRES_DB"'

db-migrate: setup-env
	@bash -euo pipefail -c 'set -a && . ./$(ENV_FILE) && set +a && export POSTGRES_PORT="$${POSTGRES_PORT:-5432}" && $(MVNW) flyway:migrate'

db-seed: db-up db-migrate setup-env
	@bash -euo pipefail -c '\
		port="$$(grep -E "^POSTGRES_PORT=" "$(ENV_FILE)" | cut -d= -f2-)"; \
		port="$${port:-5432}"; \
		for _ in $$(seq 1 60); do \
			if (echo >/dev/tcp/127.0.0.1/$$port) 2>/dev/null; then \
				break; \
			fi; \
			sleep 1; \
		done; \
		if ! (echo >/dev/tcp/127.0.0.1/$$port) 2>/dev/null; then \
			echo "Timeout: Postgres não respondeu em 127.0.0.1:$$port." >&2; \
			exit 1; \
		fi; \
		set -a && . ./$(ENV_FILE) && set +a && \
		$(MVNW) -Dspring-boot.run.jvmArguments="-Dspring.main.web-application-type=none" \
			spring-boot:run -Dspring-boot.run.arguments="--vanep.seed.only=true"'

up-build: setup-env
	$(COMPOSE) up -d --build

dev: db-up mail-up setup-env
	@bash -euo pipefail -c '\
		port="$$(grep -E "^POSTGRES_PORT=" "$(ENV_FILE)" | cut -d= -f2-)"; \
		port="$${port:-5432}"; \
		for _ in $$(seq 1 60); do \
			if (echo >/dev/tcp/127.0.0.1/$$port) 2>/dev/null; then \
				exit 0; \
			fi; \
			sleep 1; \
		done; \
		echo "Timeout: Postgres não respondeu em 127.0.0.1:$$port (mapeamento da porta no host?)." >&2; \
		exit 1'
	@bash -euo pipefail -c 'set -a && . ./$(ENV_FILE) && set +a && $(MVNW) spring-boot:run'

test:
	$(MVNW) test

audit-n-plus-one:
	$(MVNW) -Dtest=NPlusOneRepositoryAuditTest test

# Roda a suíte inteira com o detector de N+1 ligado: toda sessão do Hibernate que repete o mesmo
# select vai para target/n-plus-one-report.txt (contagem, call site, teste, SQL).
audit-n-plus-one-suite:
	@rm -f target/n-plus-one-report.txt
	$(MVNW) test \
		-Dspring.jpa.properties.hibernate.session_factory.statement_inspector=br.com.vanep.shared.nplusone.NPlusOneDetector \
		-Dspring.jpa.properties.hibernate.session.events.auto=br.com.vanep.shared.nplusone.NPlusOneSessionListener
	@test -f target/n-plus-one-report.txt && sort -t"$$(printf '\t')" -k2,2 -u target/n-plus-one-report.txt | sort -rn || echo "=> nenhum select repetido numa sessão"

test-coverage:
	$(MVNW) verify

check: check-migrations test-coverage

# Versão de migration repetida ou atrás da main derruba o boot do Flyway em produção.
# A CI roda o mesmo script; aqui ele compara com a origin/main recém-buscada.
check-migrations:
	@git fetch --quiet origin main || true
	@bash scripts/check-migrations.sh

boot-run: setup-env
	@bash -euo pipefail -c 'set -a && . ./$(ENV_FILE) && set +a && $(MVNW) spring-boot:run'

build:
	$(MVNW) package -DskipTests

# Instala o artefato no repo local (~/.m2) — roda o ciclo completo (compile + test + package + install).
install:
	$(MVNW) install

# `clean install` do zero — apaga target/ antes de buildar e instalar.
clean-install:
	$(MVNW) clean install

clean:
	$(MVNW) clean

mail-up: setup-env
	$(COMPOSE) up -d $(MAILPIT_SERVICE)

mail-down:
	$(COMPOSE) stop $(MAILPIT_SERVICE)

mail-logs:
	$(COMPOSE) logs -f $(MAILPIT_SERVICE)

# Redis local (só dev). Em produção o Redis é o do host (apt install redis-server):
# o profile "redis" fica desligado lá e o compose nem baixa a imagem.
redis-up: setup-env
	$(COMPOSE) up -d $(REDIS_SERVICE)

redis-down:
	$(COMPOSE) stop $(REDIS_SERVICE)

redis-logs:
	$(COMPOSE) logs -f $(REDIS_SERVICE)

# Abre o redis-cli dentro do container (ex.: KEYS *, TTL <chave>, MONITOR).
redis-cli:
	$(COMPOSE) exec $(REDIS_SERVICE) redis-cli

# Apaga todas as chaves do Redis local — útil para forçar o cache a buscar de novo.
redis-flush:
	$(COMPOSE) exec $(REDIS_SERVICE) redis-cli FLUSHALL

# Cria a branch `N-<numero>` a partir do HEAD atual, sobe pro origin e abre a PR
# via `gh`. NÃO comita nada — assume que o trabalho já está comitado localmente.
# Uso: make pr <numero>  (ex.: make pr 27 -> branch/PR "N-27")
PR_ARG = $(filter-out pr,$(MAKECMDGOALS))

pr:
	@test -n "$(PR_ARG)" || { echo "Uso: make pr <numero> (ex.: make pr 27)" >&2; exit 1; }
	@bash -euo pipefail -c '\
		branch="N-$(PR_ARG)"; \
		git checkout -b "$$branch"; \
		git push -u origin "$$branch"; \
		body=$$(mktemp); \
		{ \
			echo "## Descrição"; \
			echo "Descreva o que este PR faz e por quê."; \
			echo; \
			echo "## Como testar"; \
			echo "- [ ] Passo 1"; \
			echo "- [ ] Passo 2"; \
			echo; \
			echo "## Checklist"; \
			echo "- [ ] Rodei a aplicação e as migrações localmente."; \
			echo "- [ ] Revisei as mudanças."; \
			echo "- [ ] Os testes passam localmente."; \
		} > "$$body"; \
		gh pr create --title "$$branch" --body-file "$$body"; \
		rm -f "$$body"'

# Permite `make pr 27` sem que make trate "27" como um alvo próprio.
%:
	@:

# Spotless (formatação) + NullAway (null-safety via Error Prone, no compile).
# Mesmo resultado em qualquer IDE e na CI, ao contrário dos warnings do Eclipse/JDT.
lint:
	$(MVNW) spotless:check
	$(MVNW) -B -q compile

lint-fix:
	$(MVNW) spotless:apply
