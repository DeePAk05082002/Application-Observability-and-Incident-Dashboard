COMPOSE ?= docker compose
SHELL := /usr/bin/env bash

.PHONY: help env build up down restart reset ps logs test test-app test-incident \
	traffic simulate-errors simulate-latency simulate-dependency-failure \
	reset-simulation ingest-errors verify

help: ## Show available targets
	@grep -E '^[a-zA-Z0-9_-]+:.*##' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "}; {printf "  %-30s %s\n", $$1, $$2}'

env: ## Create .env from .env.example if missing
	@test -f .env || (cp .env.example .env && echo "Created .env from .env.example")

build: env ## Build all Docker images
	$(COMPOSE) build

up: env ## Build and start the full stack in the background
	$(COMPOSE) up -d --build
	@echo "Waiting for core services..."; sleep 8; ./scripts/verify-stack.sh || true
	@echo "UI: http://localhost:$${UI_PORT:-8088} | Grafana: http://localhost:$${GRAFANA_PORT:-3000} (admin/admin)"

down: ## Stop the stack without deleting data volumes
	$(COMPOSE) down --remove-orphans

restart: ## Restart all services
	$(COMPOSE) restart

reset: ## Stop the stack and delete all data volumes (clean slate)
	$(COMPOSE) down -v --remove-orphans

ps: ## Show service status
	$(COMPOSE) ps

logs: ## Follow logs from all services
	$(COMPOSE) logs -f --tail=100

test: test-app test-incident ## Run all unit tests

test-app: ## Run sample application unit tests
	cd app && ./mvnw test

test-incident: ## Run incident API unit tests
	cd incident-api && ./mvnw test

verify: ## Check health of every component
	./scripts/verify-stack.sh

traffic: ## Generate normal gateway -> inventory traffic
	./scripts/generate-traffic.sh 30

simulate-errors: ## Scenario A: inject 50% gateway errors (override: make simulate-errors RATE=0.8)
	./scripts/simulate-errors.sh "$${RATE:-0.5}"

simulate-latency: ## Scenario B: inject 1500ms latency (override: make simulate-latency DELAY_MS=2500)
	./scripts/simulate-latency.sh "$${DELAY_MS:-1500}"

simulate-dependency-failure: ## Scenario C: force inventory dependency failures
	./scripts/simulate-dependency-failure.sh "$${ENABLED:-true}"

reset-simulation: ## Clear gateway failure simulation
	./scripts/reset-simulation.sh

ingest-errors: ## Ingest grouped sample errors into the incident API
	./scripts/ingest-sample-errors.sh
