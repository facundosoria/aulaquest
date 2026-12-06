# tpi-community

Microservicio `community-service` de la plataforma TPI: la comunidad académica privada de cada
cohorte (foros, preguntas, respuestas, comentarios, votos, resoluciones de desafíos y moderación). La documentación de diseño está en [`docs-community/`](docs-community/README.md).

## Correr los tests

```bash
./mvnw verify
```

Es exactamente lo que corre el CI en tu PR (`.github/workflows/verify.yml`):
compila → tests → Checkstyle → PMD → JaCoCo (cobertura de líneas mínima del 90 %). Si pasa acá, pasa allá.
Usá **JDK 21**: con un JDK más nuevo Lombok no procesa las anotaciones y la compilación falla.

El detalle de cada comando Maven, y las dos trampas de Checkstyle y PMD, están en
`COMANDOS.md` de cualquier otro repo `tpi-*`.

## Correr el servicio

El servicio necesita una base Postgres: las migraciones Flyway se aplican al arrancar.
Hay dos formas de correrlo.

**Con la plataforma** (gateway, Eureka, base de datos, Kafka): con la skill
`levantar-micro` de `tpi-system-compose` o con `.tpi/platform/up.sh local`.

**Solo, con un Postgres descartable** (versión 16):

```bash
docker run -d --name community-pg -p 5432:5432 \
  -e POSTGRES_DB=community -e POSTGRES_USER=community -e POSTGRES_PASSWORD=community \
  postgres:16-alpine

./mvnw spring-boot:run   # perfil dev: ya apunta a ese Postgres

# al terminar
docker rm -f community-pg
```

| | Valor |
| --- | --- |
| Puerto de la app | `8102` (`SERVER_PORT`) |
| Puerto de management | `8103` (`MANAGEMENT_PORT`) |
| Health | `/actuator/health` |
| Swagger | `/swagger-ui.html` |
| Ruta pública | `/api/community/public/**` |
| Ruta privada | `/api/community/**` |

## Perfiles y variables

El jar no fija perfil: lo decide `SPRING_PROFILES_ACTIVE`. El compose de la plataforma usa
`prod`; `./mvnw spring-boot:run` usa `dev`.

- **`dev`**: cada variable tiene un default local; alcanza con el Postgres de arriba. Swagger
  habilitado, logs del servicio en `INFO`, backoff de reconexión extendido y avisos de Kafka silenciados.
- **`prod`**: sin defaults. Si alguna variable obligatoria falta o llega vacía, el arranque se
  corta con un `IllegalStateException` que las nombra a todas (`ProdEnvironmentGuard`). Swagger
  deshabilitado. Los secretos pueden venir del entorno o de `/run/secrets/app.env` (Vault).

| Variable | `prod` | Default en `dev` |
| --- | --- | --- |
| `DB_URL` (o `SPRING_DATASOURCE_URL`) | obligatoria | `jdbc:postgresql://localhost:5432/community` |
| `DB_USER` (o `SPRING_DATASOURCE_USERNAME`) | obligatoria | `community` |
| `DB_PASSWORD` (o `SPRING_DATASOURCE_PASSWORD`) | obligatoria | `community` |
| `APP_CLIENT_SECRET` | obligatoria | `dev-client-secret` (falso: las llamadas con service token fallan) |
| `USERS_TOKEN_URL` | opcional (`${GATEWAY_URL}/api/users/public/auth/token`) | igual: URL del endpoint de token de servicio de users |
| `AUTHZ_SERVICE_TOKEN_CACHE_MAX_ENTRIES` | opcional (`1000`) | igual: tope de tokens de servicio en caché (uno por audiencia, scope y organización) |
| `GATEWAY_URL` | obligatoria | `http://localhost:8080` |
| `JWKS_URL` | obligatoria | `http://localhost:8080/.well-known/jwks.json` |
| `KAFKA_SERVERS` | obligatoria | `localhost:9094` |
| `S3_ENDPOINT` | obligatoria | `http://localhost:3900` |
| `S3_PUBLIC_ENDPOINT` | obligatoria | `http://localhost:3900` |
| `S3_ACCESS_KEY` | obligatoria | `dev-access-key` (falsa: subir archivos falla) |
| `S3_SECRET_KEY` | obligatoria | `dev-secret-key` (falsa: subir archivos falla) |
| `DB_POOL_MAX_SIZE` / `DB_POOL_MIN_IDLE` | opcional (`10` / `2`) | — |

Sin `APP_CLIENT_SECRET` (vacío) el arranque falla: el starter authz no puede construir el proveedor de
tokens de servicio.

El resto (`SERVER_PORT`, `EUREKA_URL`, TTLs de caché, etc.) tiene el mismo default en ambos
perfiles, en `application.properties`.

## Integración con la plataforma

El servicio ya está onboardeado: `tpi-integration.yml` declara el segmento `community`, el puerto
`8102` y los scopes que necesita de otros servicios (`needs`). Cada vez que se suma una llamada a
otro servicio hay que declarar su scope ahí y pedirlo por el issue de onboarding de
`tpi-system-compose`. `roadmap.restrictions.read` (D18) ya está declarado; el token se emite
cuando el grant del cliente `community-service` en la plataforma incluye ese scope.

El proceso completo está en `tpi-system-compose/docs/onboarding.md` y en
[INTEGRACIONES.md](docs-community/INTEGRACIONES.md#onboarding-en-la-plataforma).

## Seguridad

`SecurityConfig` es una cadena stateless, sin CSRF, con `app.api.public-path` anónimo y todo lo
demás autenticado. `GatewayIdentityFilter` lee las cabeceras de identidad que inyecta el gateway
y `JwksRefreshJob` refresca las claves JWKS del gateway. El micro nunca valida el JWT de un
usuario: eso es del gateway (DEC-08). Los permisos por
cohorte (D8) los decide `CohortAccessGuard`. El contrato de cabeceras está en
`skills/integrate-micro-gateway/references/header-contract.md`.

## Base de datos

Postgres, con Flyway sobre `classpath:db/migration` e Hibernate en `ddl-auto=validate`.
Hoy: `V1` esquema inicial, `V2` `challenge_releases`, `V3` cierres solo por
`CHALLENGE_COMPLETED`, `V4` notas del agente, `V5` historial de versiones, `V6` auditoría del
vencimiento de moderadores,
`V7` recálculo de contadores, `V8` índice de adjuntos por post, `V9` índice del orden del feed por foro,
`V10` los posts ocultos dejan de contar en `tags.usage_count`, `V11` aislamiento por organización
(`organization_id` en `cohort_communities`, `challenge_closures`, `outbox_events` y `processed_events`;
`traceparent` y `request_id` en el outbox; `consumer_id` en `processed_events`), `V12` default transitorio
de `organization_id` para el despliegue gradual y `V13` que lo vuelve a quitar.

**Las migraciones mergeadas están congeladas (D10):** nunca se editan, renombran ni borran; todo cambio
de esquema va en una migración nueva. `FrozenMigrationsTest` lo controla con el SHA-256 de cada archivo
en `src/test/resources/db/frozen-migrations.sha256`. Al agregar una migración, sumá su línea al
manifiesto en el mismo PR (si falta, el test la muestra lista para copiar). El servicio **no**
corre sin Postgres: el esquema usa `tsvector`, índices GIN y JSONB, que H2 no soporta.
