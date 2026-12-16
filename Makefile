# =============================================================================
# PayPulse — top-level developer commands (local PostgreSQL, no Docker).
# =============================================================================
SHELL := /bin/bash
MVNW := ./mvnw

# Local PostgreSQL connection (override via environment or `make VAR=value`).
PGHOST ?= localhost
PGPORT ?= 5432
# Superuser used only by `db-create`; its password comes from PGADMIN_PASSWORD.
PGADMIN ?= postgres
POSTGRES_DB ?= paypulse_core
POSTGRES_TEST_DB ?= paypulse_test
POSTGRES_USER ?= paypulse
POSTGRES_PASSWORD ?= change-me-postgres

.PHONY: help db-create psql backend-run backend-test test seed lint openapi e2e clean

help: ## Show this help
	@grep -E '^[a-zA-Z_-]+:.*?## .*$$' $(MAKEFILE_LIST) | \
	  awk 'BEGIN{FS=":.*?## "}{printf "  \033[36m%-18s\033[0m %s\n", $$1, $$2}'

db-create: ## Create the app role and the core + test databases on local PostgreSQL
	@export PGPASSWORD="$${PGADMIN_PASSWORD:?Set PGADMIN_PASSWORD to the postgres superuser password}"; \
	psql -h $(PGHOST) -p $(PGPORT) -U $(PGADMIN) -tAc "SELECT 1 FROM pg_roles WHERE rolname='$(POSTGRES_USER)'" | grep -q 1 \
	  || psql -h $(PGHOST) -p $(PGPORT) -U $(PGADMIN) -c "CREATE ROLE $(POSTGRES_USER) LOGIN PASSWORD '$(POSTGRES_PASSWORD)'"; \
	for db in $(POSTGRES_DB) $(POSTGRES_TEST_DB); do \
	  psql -h $(PGHOST) -p $(PGPORT) -U $(PGADMIN) -tAc "SELECT 1 FROM pg_database WHERE datname='$$db'" | grep -q 1 \
	    || psql -h $(PGHOST) -p $(PGPORT) -U $(PGADMIN) -c "CREATE DATABASE $$db OWNER $(POSTGRES_USER)"; \
	done
	@echo "Databases ready. Flyway creates all tables/extensions on first backend start."

psql: ## Open a psql shell on the main database
	PGPASSWORD=$(POSTGRES_PASSWORD) psql -h $(PGHOST) -p $(PGPORT) -U $(POSTGRES_USER) -d $(POSTGRES_DB)

backend-run: ## Run the backend locally (dev profile; applies Flyway migrations)
	cd backend && SPRING_PROFILES_ACTIVE=dev PAYNOW_INTEGRATION_ID=$${PAYNOW_INTEGRATION_ID:-mock-integration-id} PAYNOW_INTEGRATION_KEY=$${PAYNOW_INTEGRATION_KEY:-mock-integration-key} $(MVNW) spring-boot:run

backend-test: ## Run backend unit + integration tests (needs local PostgreSQL)
	cd backend && $(MVNW) verify

test: backend-test ## Run all tests (backend; Flutter/Kotlin added per app)
	@if command -v flutter >/dev/null 2>&1; then \
	  (cd client_dpc_app && flutter analyze && flutter test) ; \
	  (cd agent_admin_app && flutter analyze && flutter test) ; \
	else echo "flutter not installed - skipping app tests"; fi

seed: ## (Re)apply dev seed data to the local database
	PGPASSWORD=$(POSTGRES_PASSWORD) psql -h $(PGHOST) -p $(PGPORT) -U $(POSTGRES_USER) -d $(POSTGRES_DB) < backend/src/main/resources/db/migration/V90__seed_dev_data.sql

lint: ## Lint backend and apps
	@if command -v flutter >/dev/null 2>&1; then \
	  (cd client_dpc_app && flutter analyze) ; (cd agent_admin_app && flutter analyze) ; \
	else echo "flutter not installed - skipping app lint"; fi

openapi: ## Regenerate openapi.yaml from the running backend
	curl -fsS http://localhost:8080/v3/api-docs -o openapi.yaml && echo "wrote openapi.yaml"

e2e: ## Full lifecycle smoke test against the running backend + paynow-mock
	./scripts/e2e.sh

clean: ## Clean backend build output
	cd backend && $(MVNW) clean
