# Single entry point for local work and CI: both run the same targets.
# `make help` lists them.

# (Comments sit above variables: Make would keep the spaces before a trailing comment.)
SHELL    := /bin/bash
ALL_SERVICES := epoch-service now-time-service
# CI narrows this to the affected services.
SERVICES ?= $(ALL_SERVICES)
# Image tag; CI passes the GitHub run number.
TAG      ?= local
# What `make affected` compares HEAD against.
BASE     ?= origin/main
# Simulated registry for `make publish` (5001: macOS AirPlay Receiver holds 5000).
REGISTRY ?= localhost:5001
DOCKER   ?= docker
# Override for other compose binaries, e.g. COMPOSE=docker-compose or COMPOSE=podman-compose.
COMPOSE  ?= docker compose
NOW_PORT ?= 8080
EPOCH_PORT ?= 8081
REVISION ?= $(shell git rev-parse --short HEAD 2>/dev/null || echo unknown)

# Podman (also when `docker` is a symlink to it) needs a few flags Docker does not.
# (`--version` is no use: Podman called as `docker` prints "docker version".)
IS_PODMAN = $(findstring Podman,$(shell $(DOCKER) version 2>/dev/null))
# Docker treats a localhost registry as plain HTTP by default; Podman must be told.
PUSH_FLAGS ?= $(if $(IS_PODMAN),--tls-verify=false)

GRADLE_BUILDS = $(addprefix services/,$(SERVICES))
# Formatting always covers every build, whatever SERVICES is.
FMT_BUILDS = $(wildcard services/*) integration-tests
# Run one Gradle task in every build, stopping at the first failure.
gradle_each = set -e; for b in $(1); do echo "==> $$b: $(2)"; ./gradlew -q -p $$b $(2); done

export TAG NOW_PORT EPOCH_PORT REVISION

.PHONY: help up down logs fmt fmt-check test build integration-test publish affected ci

help: ## List targets
	@grep -E '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  %-18s %s\n", $$1, $$2}'

up: ## Build and start both services, wait until GET /now answers
	$(COMPOSE) up -d --build
	@echo "waiting for http://localhost:$(NOW_PORT)/now ..."
	@for i in $$(seq 1 60); do \
	  if curl -sf -m 5 http://localhost:$(NOW_PORT)/now; then \
	    echo; echo "ready: now-time-service http://localhost:$(NOW_PORT)/now, epoch-service http://localhost:$(EPOCH_PORT)/epoch"; exit 0; fi; \
	  sleep 2; \
	done; \
	echo "services did not become ready within 120s; logs:"; $(COMPOSE) logs --tail=50; exit 1

down: ## Stop and remove the services
	$(COMPOSE) down

logs: ## Follow both services' logs
	$(COMPOSE) logs -f

fmt: ## Format all Java code
	@$(call gradle_each,$(FMT_BUILDS),spotlessApply)

fmt-check: ## Fail if any Java code is not formatted
	@$(call gradle_each,$(FMT_BUILDS),spotlessCheck)

test: ## Unit tests (+ coverage gate where configured)
	@$(call gradle_each,$(GRADLE_BUILDS),check -x spotlessCheck)

build: ## Build Docker images <service>:$(TAG)
	@set -e; for s in $(SERVICES); do \
	  echo "==> building $$s:$(TAG)"; \
	  $(DOCKER) build -f Dockerfile --build-arg REVISION=$(REVISION) -t $$s:$(TAG) services/$$s; \
	done

integration-test: ## Build both images, then test the services together in containers
	@# Needs both images whatever SERVICES is narrowed to.
	@$(MAKE) --no-print-directory build SERVICES="$(ALL_SERVICES)"
	./gradlew -p integration-tests test

publish: ## Push <service>:$(TAG) and :latest to $(REGISTRY)
	@set -e; for s in $(SERVICES); do \
	  for t in $(TAG) latest; do \
	    $(DOCKER) tag $$s:$(TAG) $(REGISTRY)/$$s:$$t; \
	    $(DOCKER) push $(PUSH_FLAGS) $(REGISTRY)/$$s:$$t; \
	    echo "published $(REGISTRY)/$$s:$$t"; \
	  done; \
	done

affected: ## Services changed since $(BASE) (the CI matrix input)
	@scripts/affected.sh $(BASE) HEAD

ci: fmt-check test integration-test ## Run the CI checks locally (integration-test builds the images)
