# =============================================================================
# PayPulse — top-level developer commands.
# =============================================================================
SHELL := /bin/bash
COMPOSE := docker compose -f docker/docker-compose.yml
MVNW := ./mvnw

.PHONY: help up down logs ps psql redis-cli test seed e2e lint backend-test \
        backend-run openapi build-apk clean

help: ## Show this help
	@grep -E '^[a-zA-Z_-]+:.*?## .*$$' $(MAKEFILE_LIST) | \
	  awk 'BEGIN{FS=":.*?## "}{printf "  \033[36m%-18s\033[0m %s\n", $$1, $$2}'

up: ## Start core infrastructure (Postgres, Redis, MinIO)
	$(COMPOSE) up -d postgres redis minio
	@echo "Waiting for Postgres to be healthy..."
	@until docker exec paypulse-postgres pg_isready -U $${POSTGRES_USER:-paypulse} -d $${POSTGRES_DB:-paypulse_core} >/dev/null 2>&1; do sleep 1; done
	@echo "Infra is up.  MinIO console: http://localhost:9001"

obs: ## Start infra + observability (Prometheus, Grafana)
	$(COMPOSE) --profile observability up -d

down: ## Stop and remove containers (keeps volumes)
	$(COMPOSE) down

logs: ## Tail logs from all services
	$(COMPOSE) logs -f --tail=100

ps: ## Show running services
	$(COMPOSE) ps

psql: ## Open a psql shell on paypulse_core
	docker exec -it paypulse-postgres psql -U $${POSTGRES_USER:-paypulse} -d $${POSTGRES_DB:-paypulse_core}

redis-cli: ## Open a redis-cli shell
	docker exec -it paypulse-redis redis-cli

backend-run: ## Run the backend locally (dev profile)
	cd backend && SPRING_PROFILES_ACTIVE=dev $(MVNW) spring-boot:run

backend-test: ## Run backend unit + integration tests
	cd backend && $(MVNW) verify

test: backend-test ## Run all tests (backend; Flutter/Kotlin added per app)
	@if command -v flutter >/dev/null 2>&1; then \
	  (cd client_dpc_app && flutter analyze && flutter test) ; \
	  (cd agent_admin_app && flutter analyze && flutter test) ; \
	else echo "flutter not installed - skipping app tests"; fi

seed: ## (Re)apply dev seed data
	$(COMPOSE) exec -T postgres psql -U $${POSTGRES_USER:-paypulse} -d $${POSTGRES_DB:-paypulse_core} < backend/src/main/resources/db/migration/V90__seed_dev_data.sql

lint: ## Lint backend (checkstyle/spotless if configured) and apps
	cd backend && $(MVNW) -q spotless:check || true
	@if command -v flutter >/dev/null 2>&1; then \
	  (cd client_dpc_app && flutter analyze) ; (cd agent_admin_app && flutter analyze) ; \
	else echo "flutter not installed - skipping app lint"; fi

openapi: ## Regenerate openapi.yaml from the running backend
	curl -fsS http://localhost:8080/v3/api-docs -o openapi.yaml && echo "wrote openapi.yaml"

e2e: ## Full lifecycle smoke test against the mock stack
	./scripts/e2e.sh

clean: ## Stop everything and remove volumes (DESTRUCTIVE)
	$(COMPOSE) down -v
