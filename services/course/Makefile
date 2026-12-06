# Compatibilidad Windows (PowerShell) / Linux-macOS (Bash).
# Asigna comandos nativos para inicializar (.env) y cargar variables de entorno
# según el sistema operativo en el que se ejecute GNU Make.
ifeq ($(OS),Windows_NT)
  IS_WINDOWS := true
endif

ifeq ($(IS_WINDOWS),true)
  SHELL := powershell.exe
  .SHELLFLAGS := -NoProfile -Command
  DB_INIT := if (-not (Test-Path .compose\.env)) { Copy-Item .compose\.env.example .compose\.env }
  LOAD_ENV := Get-Content .compose\.env | ForEach-Object { if ($$_ -match '^([^=]+)=(.*)$$') { [System.Environment]::SetEnvironmentVariable($$matches[1], $$matches[2]) } };
else
  DB_INIT := test -f .compose/.env || cp .compose/.env.example .compose/.env
  LOAD_ENV := set -a; . .compose/.env; set +a;
endif

COMPOSE = docker compose --env-file .compose/.env -f .compose/docker-compose.yml
# Stack local de desarrollo: agrega la location Flyway con datos de ejemplo
# (db/dev-seed). El compose base queda prod-safe; el seed solo se aplica aqui.
COMPOSE_DEV = $(COMPOSE) -f .compose/docker-compose-dev.yml

.PHONY: db-init db-up db-reset db-down db-status db-logs app-up app-container-up app-container-down generate-code test-coverage

db-init:
	@$(DB_INIT)

db-up: db-init
	$(COMPOSE_DEV) up -d postgres flyway

db-reset: db-init
	$(COMPOSE_DEV) down -v
	$(MAKE) db-up

db-down:
	$(COMPOSE) down

db-status:
	$(COMPOSE) ps -a

db-logs:
	$(COMPOSE) logs flyway

app-up: db-up
	@$(LOAD_ENV) mvn spring-boot:run

app-container-up: db-up
	$(COMPOSE_DEV) up -d --build app

app-container-down:
	$(COMPOSE) stop app

generate-code:
	mvn -Pgenerate-code generate-sources

test-coverage:
	mvn org.jacoco:jacoco-maven-plugin:0.8.13:prepare-agent test org.jacoco:jacoco-maven-plugin:0.8.13:report