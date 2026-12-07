# TPI Engine Challenge

Spring Boot service (Motor de desafíos, team el equipo del módulo) that owns challenge authoring and academic versions, attempts, corrections and verdicts, rewards (XP, coins, lives, streaks), student progress, and the transactional outbox that publishes closure events to Kafka.

Runtime behavior is documented from the current source in [docs/reference](docs/reference/README.md). Other files under `docs/` are historical notes, plans, and sprint records.

## Stack

- Java 21, Spring Boot 4, Spring Data JPA, Spring Security, Spring Kafka
- PostgreSQL 16 with Flyway migrations (`src/main/resources/db/migration`)
- Kafka topics `challenges.events` and `accounting.events` (plus `.DLT`)
- Eureka registration and the platform API Gateway (`tpi-integration.yml` declares the scopes offered and needed)
- Checkstyle, PMD, JaCoCo; Testcontainers for PostgreSQL-backed tests

## Quick start

### Prerequisites

- JDK 21 and Maven 3.9
- Docker 24+ with Compose 2.x

### Local Compose stack

```bash
cp .compose/env.example .compose/.env   # set DEV_ORGANIZATION_ID
docker compose -f .compose/docker-compose.yml up --build
```

This starts PostgreSQL (host port `5435` by default, override with `DB_PORT`), a single-node Kafka (`9092`, override with `KAFKA_PORT`), creates the topics, and runs the service on the `dev` profile with stubs for Roadmap, correction, Courses, and the bus. The API listens on `http://localhost:8086` and Actuator on `http://localhost:8087`.

Stop it with `docker compose -f .compose/docker-compose.yml down`.

### Run from the IDE or Maven

Start PostgreSQL (for example only the `postgres` service from Compose), then:

```bash
SPRING_PROFILES_ACTIVE=dev DEV_ORGANIZATION_ID=<uuid> mvn spring-boot:run
```

The `dev` profile reads `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, and `DB_PASSWORD` (defaults `localhost:5432/challenge`, user and password `challenge`). It keeps the outbox publisher off so the service starts without Kafka.

The default profile is `prod`, which fails at startup when required secrets and the datasource are missing. Do not run it by accident for local work.

| Profile | Use |
|---|---|
| `dev` | Local work and demos. Dev seed data, stubs on, publisher off unless Compose enables it |
| `integracion` | Runs against the real platform services, stubs off |
| `prod` | Deployed platform. Requires `APP_CLIENT_SECRET`, `APP_CORRECTION_CALLBACK_SECRET`, datasource, and `EUREKA_URL` |

See [Local development](docs/LOCAL-DEV-START.md) and [Configuration](docs/reference/configuration.md) for every key and environment variable.

## Useful URLs (dev)

| Resource | URL |
| --- | --- |
| Swagger UI | `http://localhost:8086/swagger-ui.html` |
| OpenAPI JSON | `http://localhost:8086/v3/api-docs` |
| Health | `http://localhost:8087/actuator/health` |
| Public ping | `http://localhost:8086/api/engine-challenge/public/ping` |

Private endpoints live under `/api/engine-challenge` and expect the identity headers propagated by the Gateway. See [Security and roles](docs/reference/security-and-roles.md).

## Project layout

Code lives under `src/main/java/ar/edu/utn/frc/tup/p4`, organized by capability:

| Package | Responsibility |
|---|---|
| `challenges` | Authoring, academic versions, lifecycle, catalog |
| `attempts` | Opening, submission, correction, verdicts, rewards, recovery workers |
| `progress` | History and progress queries and projections |
| `outbox` | Closure-event storage and Kafka publication |
| `platform` | Security, web errors, config, diagnostics, dev stubs |
| `shared` | API and event contracts, JPA entities, provider clients |
| `bootstrap` | Explicit component registration (no business package scanning) |

## Verification

```bash
mvn -B test-compile checkstyle:check pmd:check                   # 1. style only, seconds
mvn -B test -Dtest='ClassTest' -Dsurefire.failIfNoSpecifiedTests=false  # 2. tests you touched
mvn -B verify -Pci-early-quality --file pom.xml                  # 3. full CI-equivalent check, needs Docker
```

The test run regenerates `docs/api_doc/swagger.json`. Commit that file only when endpoints or their documentation change. More commands are in [COMMANDS.md](COMMANDS.md).

## Contributing

- Branch from `develop` as `feature/*`, `fix/*`, or `refactor/*` and open the PR against `develop`. `release/*` and `hotfix/*` target `main`.
- Run the full verify locally before review: the `verify.yml` workflow only runs on PRs to `main` and `release/**`.
- Never edit an applied Flyway migration; add a new one.
- HTTP bodies and Kafka payloads use snake_case through explicit `@JsonProperty`.
- Contributor and AI-agent rules are in [AGENTS.md](AGENTS.md).

## Documentation

- [Technical reference](docs/reference/README.md): API, data model, attempt lifecycle, security, integrations, configuration, testing.
- [Documentation index](docs/README-INDICE.md): current guides plus historical records.
- [External contracts](docs/contracts/README.md): HTTP and Kafka contracts with other services.
- [Wire naming migration](MIGRACION.md): history of the snake_case migration and pending confirmations.
