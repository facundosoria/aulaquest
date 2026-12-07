# TPI

Este proyecto es parte del Trabajo Práctico Integrador (TPI) realizado durante el año 2026, 
de la asignatura Programación IV y Metodología de Sistemas II de la carrera 
"Tecnicatura Universitaria en Programación" de la 
"Universidad Tecnológica Nacional - Facultad Regional Córdoba".

## Perfiles `dev` y `prod` (US-9727)

El jar no trae perfil por defecto: lo elige `SPRING_PROFILES_ACTIVE` (compose) y `mvn spring-boot:run` usa `dev`
(configurado en el `spring-boot-maven-plugin`). Desde un IDE, activar el perfil `dev` a mano. El perfil `docker`
ya no existe: se fusionó con `dev`.

| | `dev` | `prod` |
|---|---|---|
| Base de datos | H2 en memoria; Postgres si se pasa `SPRING_DATASOURCE_URL/USERNAME/PASSWORD` | Postgres obligatorio |
| Esquema | Hibernate (`create-drop`; `SPRING_JPA_HIBERNATE_DDL_AUTO=update` para una base persistente) | Flyway (`db/migration`) + `ddl-auto=validate` |
| Mensajería | `mock` (`MARKET_MESSAGING_TRANSPORT=kafka` para usar un broker) | siempre `kafka` |
| Contabilidad | `mock` (`MARKET_ACCOUNTING_CLIENT=gateway` para la real) | siempre `gateway` |
| Eureka | apagado (`EUREKA_CLIENT_ENABLED=true` para registrarse) | encendido |
| Ofertas demo (`CatalogDataInitializer`) y `/api/market/dev/**` | sí; Compose requiere `DEV_ORGANIZATION_ID` para el seed | no (404) |
| `show-sql` | `true` | `false` |

`.compose/docker-compose.yml` corre `dev` apuntado a su Postgres, Kafka y Eureka, como antes hacía `docker`.

**Variables obligatorias de `prod`**: si alguna falta o está vacía, el servicio no arranca y el error las nombra
todas: `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`,
`SPRING_KAFKA_BOOTSTRAP_SERVERS` (o `KAFKA_SERVERS`), `EUREKA_URL`, `GATEWAY_URL`, `JWKS_URL` y `APP_CLIENT_SECRET`.
Con un perfil que no sea `dev`, `market.accounting.client=mock` o `market.messaging.transport=mock` también
detienen el arranque (`ProfileEnvironmentGuard`).

**Flyway**: `V1__baseline.sql` crea el esquema completo y carga solo los base templates (sin ofertas). Cada cambio de
esquema posterior es un `V<n>__<descripcion>.sql` nuevo; nunca se edita una migración publicada. Las migraciones
van de `V1` a `V47`, con huecos en las versiones `V20`, `V24` y `V25` (no existen scripts para dichas versiones en
`src/main/resources/db/migration/`). Una base creada
antes por `ddl-auto=update` (sin `flyway_schema_history`) se adopta como versión 1 sin ejecutar `V1`
(`baseline-on-migrate`): antes de su primer arranque con Flyway hay que correr los scripts pendientes de
`src/main/resources/db/manual/`, porque `validate` detiene el arranque si falta una columna.

## Organizations and permissions

Business API requests for a person require a UUID in both `X-User-Id` and `X-Organization-Id`. The gateway supplies these identity
headers. For direct local `dev` requests, supply `X-Principal-Type: user`, `X-User-Roles`, `X-User-Id` and
`X-Organization-Id` explicitly; the latter must match the organization of the stored data. Demo offers use the
required `spring.flyway.placeholders.dev_organization_id` supplied by `.compose/docker-compose.yml` from
`DEV_ORGANIZATION_ID`; there is no application default. Missing organization returns 404 `route-not-found`; foreign
resources answer like missing resources. ADMIN and GESTOR do not bypass organization isolation.

`authz.mode` defaults to `off`: existing roles still decide access, and organization isolation stays active.
Permission enforcement is exercised with `on` in tests. Keep the environment default until the support-session
contract is agreed and `shadow` differences are reviewed. See [identity adoption notes](docs/identity-adoption-notes.md)
for CI, service callers, event compatibility and activation dependencies.

## Cursos (required to run locally)

There is no mock Cursos: enrollment and instructor checks always go through the API Gateway with a service token.
Set these environment variables before starting the app:

| Variable | Purpose |
|---|---|
| `GATEWAY_URL` | Base URL of the API Gateway that fronts Cursos (default `http://api-gateway:8080`). |
| `APP_CLIENT_ID` / `APP_CLIENT_SECRET` | Gateway client credentials used to request the service token (the secret has no default). |
| `MARKET_COURSE_AUDIENCE` / `MARKET_COURSE_SCOPE` | Audience and scope of the Cursos token (defaults `course-service` / `course.enrollment.read`). |
| `MARKET_COURSE_RETRY_MAX_ATTEMPTS` | Attempts of the membership lookup, 1 to 2 (default `2`; `1` disables the retry). |
| `MARKET_COURSE_RETRY_BACKOFF_MS` | Base wait before the retry, 0 to 1000 ms (default `100`; the wait is drawn in `[base, 2 x base)`). |
| `MARKET_COURSE_RETRY_DEADLINE_MS` | Total budget for starting a retry, 1 ms or more (default `3000`). |
| `MARKET_COURSE_ROSTER_CACHE_TTL_SECONDS` | Seconds the students of a course are kept after Cursos listed them (`/contributors` and goal notifications share it), 0 to 600 (default `60`; `0` turns the cache off). |
| `MARKET_COURSE_WARN_INTERVAL_MINUTES` | Minutes between two WARNs of the same repeated refusal (Gateway rejection, missing scope), 1 to 60 (default `5`). |
| `MARKET_COURSE_BREAKER_ENABLED` | Circuit breaker of the membership lookup (default `true`). `false` is the rollback switch: no lookup is rejected, the retry is not capped and the WARN throttle is off. |
| `MARKET_COURSE_BREAKER_WINDOW_SIZE` | Most recent lookups the breaker judges, 1 to 1000 (default `20`). |
| `MARKET_COURSE_BREAKER_FAILURE_RATE_THRESHOLD` | Percentage of failed lookups in the window from which it opens, 1 to 100 (default `50`). |
| `MARKET_COURSE_BREAKER_MINIMUM_CALLS` | Lookups to record before it may open, 1 to 1000 and at most the window size (default `20`). |
| `MARKET_COURSE_BREAKER_OPEN_DURATION_MS` | Time it rejects every lookup after opening, 1 ms or more (default `10000`). |
| `MARKET_COURSE_BREAKER_HALF_OPEN_CALLS` | Trial lookups admitted after that time, 1 to 1000 and at most the minimum calls (default `3`). |

A retry only happens if `deadline >= read-timeout + backoff + failure latency`, so with the defaults a read timeout is never
retried. If Cursos is unreachable, purchases answer 503 `course-service-unavailable`. Tests do not need Cursos: they stub
`CourseCohortClient` or use `FakeCursosServer`.

Each of the two repeated refusals is written as a WARN once per interval and the repeats as DEBUG (the next WARN ends with
`suppressed=n`); `MARKET_COURSE_BREAKER_ENABLED=false` also turns this throttle off.

While the breaker is open, a membership lookup is rejected with a 503 `course-service-unavailable` and no request to Cursos.
The breaker state is per replica and lives in memory: each replica opens and closes on its own, and a restart closes it.
To roll back, set `MARKET_COURSE_BREAKER_ENABLED=false` and restart the service. For tests: a `@SpringBootTest` that uses
the real Cursos client and accumulates failing lookups shares the breaker state through the cached context, so mock
`CourseCohortClient` or give it its own context (see `CourseBreakerAcceptanceTest`).

The market of a course is enabled only while Cursos reports its cohort as `ACTIVE` (US-7362). For `DRAFT`,
`ARCHIVED`, or a cohort Cursos answers with 404 (deactivated or missing), every course endpoint (storefront,
catalog management, orders and summaries) answers 403 with `error: COURSE_MARKET_DISABLED`.

### Deploy note: drop the `course_closure` table (US-7362)

US-7362 removed the local course closure table (`course_closure`) and `/dev/course-closure`.
`COURSE_COHORT_ARCHIVED` remains an active consumer: it discards draft goals, cancels open goals and cancels
applicable auctions, scoped by organization and course. Before Flyway (US-9727) `ddl-auto=update` never dropped tables, so on a database created back then the table stays until it
is dropped by hand:

- **Script**: `src/main/resources/db/manual/US7362__drop_course_closure.sql` (`DROP TABLE IF EXISTS`, safe to run
  twice). Like the US-5207 scripts next to it, it is **not** a migration: nothing runs it automatically.
- **Who and when**: whoever deploys Mercado to each environment with a persistent database created before Flyway, once,
  **after** the US-7362 version is running. Running it earlier would break the previous version, which still
  reads the table.
- **Kafka**: Mercado consumes `courses.events` through `CoursesEventsKafkaListener`, with consumer group
  `market-service-courses-events`. Keep this subscription when removing the obsolete table.

## Banco simulado (transporte `mock`)

Con `market.messaging.transport=mock` (el valor por defecto de `dev`; `prod` usa siempre `kafka`) Mercado
responde las compras con un Banco e Inventario simulados en memoria, sin broker. No se usa en producción.

### Saldo del alumno

Sin configurar nada, el Banco simulado concede todas las reservas. Para que dependa del saldo:

| Propiedad | Efecto |
| --- | --- |
| `market.messaging.mock.bank.default-balance=500` | Monedas que tiene cada alumno en cada curso. Vacía = sin límite. |
| `market.messaging.mock.bank.balances[42:COURSE_PROG4_2026]=100` | Saldo de un alumno en un curso (`alumno:curso`); pisa el valor por defecto. |

Una reserva descuenta del saldo, una liberación lo devuelve y una confirmación lo deja cobrado.
Si el saldo no alcanza, la compra se rechaza con `INSUFFICIENT_FUNDS` y no se cobra nada.
El saldo vive en memoria: se reinicia al reiniciar la aplicación (útil de recordar antes de una demo).

Limitaciones del simulador:

- Si una orden expira o falla sin que Mercado envíe la liberación, las monedas reservadas no se devuelven
  hasta reiniciar la aplicación.
- La clave `alumno:curso` usa `:` como separador: un `studentId` o `courseId` que contenga `:` no se puede
  configurar. Además, la forma `balances[42:COURSE_PROG4_2026]` no se puede expresar como variable de
  entorno; se configura en `application.yml` o con propiedades de Spring.

### Modo dios: saldo del usuario autenticado

Para probar compras sin reiniciar el back, el usuario autenticado puede consultar y cambiar su propio saldo
del Banco simulado. Los endpoints existen solo con el perfil `dev` y `market.messaging.transport=mock`; en `prod`, o
en `dev` con `kafka`, no se registran y responden 404. HTTP bodies travel in snake_case via explicit `@JsonProperty("snake_case")` on every multi-word DTO field (skillhub `snake-case-wire-java`; there is no global naming strategy), guarded by `SnakeCaseContractTest`. New multi-word HTTP DTO fields must be annotated; Kafka/outbox envelopes and payloads also use snake_case, including `organization_id`.

| Método y ruta | Cuerpo | Efecto |
| --- | --- | --- |
| `GET /api/market/dev/mock-bank/balance?course_id=X` | — | Devuelve las monedas disponibles. |
| `POST /api/market/dev/mock-bank/balance/credit` | `{"course_id":"X","amount":100}` | Suma `amount` (> 0). Si era ilimitado, parte de 0. |
| `PUT /api/market/dev/mock-bank/balance` | `{"course_id":"X","balance":0}` | Fija el saldo disponible exacto (>= 0). Con 0 se prueba fondos insuficientes. |
| `POST /api/market/dev/mock-bank/balance/account-deactivation` | `{"course_id":"X"}` | Simula la baja de la cuenta en el curso: libera todos sus holds pendientes y repone el saldo. |

Respuesta: `{"student_id":"...","course_id":"X","balance":100,"unlimited":false}`. Sin saldo finito
(sin valor por defecto ni override) responde `"balance":null,"unlimited":true`. La baja responde además
`"released_hold_ids":[...]` con los holds liberados.

### Holds colectivos (meta colectiva, US-9472)

El Banco simulado se comporta como Accounting con los holds que no son de compra directa (por ejemplo
`COLLECTIVE_PURCHASE`, con `order_id` = `goal_ref`):

- **Un hold por alumno:** cada aportante de la misma meta recibe su propio hold
  (`hld-mock-<order_id>-<cuenta>`, con `<cuenta>` un UUID derivado del alumno y el curso para no pasar
  los 100 caracteres de `hold_id`), descontado de su saldo. La compra directa sigue con
  `hld-mock-<order_id>`.
- **Vencimiento:** respeta `ttl_seconds`. Si no viene, o en la compra directa, usa 300 s.
- **Aumento y liberación individual:** `HOLD_INCREASE_REQUESTED` descuenta solo la diferencia, y
  `HOLD_RELEASE_REQUESTED` devuelve el total. Un aumento sobre un hold ya liberado o confirmado responde
  `HOLD_NOT_FOUND`.
- **Baja:** el endpoint `account-deactivation` emite un `HOLD_RELEASED` sin `correlation_id` por cada hold
  liberado, como Accounting con `ACCOUNT_DEACTIVATED`. Las órdenes lo resuelven por `hold_id`. Los aportes
  todavía no: lo agrega la task #9519.
- **Fuera del mock por ahora:** el cobro en lote (`COLLECTIVE_PURCHASE_CONFIRM_REQUESTED`), que espera el
  contrato con Accounting (#9474), y el vencimiento por tiempo de los holds.

### Forzar casos con alumnos reservados

Los escenarios usan UUID en `X-User-Id`; los nombres antiguos como `student-bank-timeout` ya no activan el mock.

| `student_id` / `X-User-Id` | Resultado |
| --- | --- |
| `00000000-0000-4000-a000-000000000001` | La consulta de equipamiento informa que el alumno está en el límite de vidas. |
| `00000000-0000-4000-a000-000000000002` | La consulta de equipamiento informa que puede comprar una vida antes de alcanzar el límite. |
| `00000000-0000-4000-a000-000000000003` | La consulta de equipamiento informa que no hay cuenta. |
| `00000000-0000-4000-a000-000000000004` | La consulta de equipamiento simula un timeout de Accounting. |
| `00000000-0000-4000-a000-000000000011` | El Banco rechaza la reserva por falta de saldo. |
| `00000000-0000-4000-a000-000000000012` | El Banco rechaza con un código que Mercado no reconoce. |
| `00000000-0000-4000-a000-000000000013` | La reserva expira: el Banco no responde a tiempo. |
| `00000000-0000-4000-a000-000000000014` | La reserva se concede, pero el Banco no responde a la confirmación. |
| `00000000-0000-4000-a000-000000000015` | La reserva se concede, pero el Banco rechaza la confirmación del cobro. |
| `00000000-0000-4000-a000-000000000021` | Inventario no responde al acreditar el ítem; la compra se compensa. |
| `00000000-0000-4000-a000-000000000022` | Inventario falla al acreditar el ítem; se liberan las monedas y el stock. |
| `00000000-0000-4000-a000-000000000031` | La revocación del ítem simula un timeout. |
| `00000000-0000-4000-a000-000000000032` | La revocación del ítem falla. |
| `00000000-0000-4000-a000-000000000033` | La revocación informa que no había nada que revocar. |

Para probar la liberación fallida, el `holdId` reservado es `hld-mock-release-unavailable`.

## Resumen de ventas del curso

`GET /api/market/courses/{courseId}/sales/summary?from=2026-09-01&to=2026-09-30`

Le muestra al profesor qué se vendió en el mercado de su curso. Los datos salen de las órdenes que
Mercado ya tiene registradas; no se consulta a ningún otro módulo.

| Parámetro | Efecto |
| --- | --- |
| `from`, `to` | Días del período en formato `yyyy-MM-dd`, ambos inclusivos y opcionales. Sin ellos, cuenta todo el historial. `from` posterior a `to` responde 400. |

Respuesta (agregada por oferta, sin datos de alumnos):

- `total_coins_spent`, `confirmed_orders` y `failed_orders`.
- `offers[]`: `offer_id`, `offer_name`, `units_sold` y `coins_spent`, con las más vendidas primero. Cada compra
  confirmada es una unidad. `offer_name` vuelve `null` si la oferta ya no existe; el cliente debe contemplarlo.
- `failures[]`: compras fallidas por motivo (`INSUFFICIENT_FUNDS`, `ITEM_PROVISION_FAILED`,
  `HOLD_NOT_SETTLED` o `EXPIRED`), con `count`. Un período sin compras vuelve en cero, sin error.

Acceso: un profesor solo consulta los cursos que dicta (si no, 403 `professor-not-assigned`); ADMIN y GESTOR
pueden consultar cualquier curso; los resultados siempre se filtran por la organización del caller.

Las compras que se rechazan al crearse por falta de stock (409) no se guardan como orden, así que no aparecen
en `failures`.

## Gestión del catálogo del curso

Endpoints expuestos bajo `/api/market/courses/{courseId}/catalog/manage` por `CourseCatalogManageController`:
- `GET /api/market/courses/{courseId}/catalog/manage`: consulta el catálogo completo del curso para docentes. Con `purpose=CHEST_PRIZE` o `purpose=GOAL_REWARD` deja solo las ofertas que ese uso acepta al guardar (selectores de premios de cofre y recompensas de meta, tpi-market#353).
- `GET /api/market/courses/{courseId}/catalog/manage/{offerId}`: consulta una oferta para gestión, igual a su fila del listado (incluye pausadas, vencidas y legacy).
- `POST /api/market/courses/{courseId}/catalog/manage`: publica una nueva oferta en el catálogo del curso.
- `PATCH /api/market/courses/{courseId}/catalog/manage/{offerId}`: edita una oferta ya publicada (precio, stock disponible, descripción, estado activa/inactiva, etc.).

Un docente no asignado al curso recibe 403 `professor-not-assigned`. Un docente de solo lectura lee el
catálogo (`GET`), pero en las escrituras recibe 403 `professor-read-only`.

## Créditos de IA (LLM Credit Market - B8)

Mercado permite a los docentes vender paquetes fijos de créditos de Inteligencia Artificial (`ItemType.AI_CREDITS`) a cambio de monedas del curso, bajo el contrato técnico `b8-candidate-1`. En esta integración:
- **`llm-service` (Servicio de LLM / Inteligencia Artificial)** es la autoridad económica: administra los cupos (`capacity_pool_id`), registra las reservas de créditos y acredita la entrega en las cuentas de los alumnos.
- **Accounting (Contabilidad)** es la autoridad monetaria: administra las cuentas de monedas, retiene fondos (`HOLD_CREATED`) y confirma el cobro (`HOLD_CONFIRMED`).
- **Mercado** actúa como orquestador de la venta: coordina la secuencia **reserva (LLM) → hold de monedas (Accounting) → débito (Accounting) → entrega de créditos (LLM) → finalización de la orden**.

### Variables de entorno y propiedades de configuración

Las propiedades se configuran bajo el prefijo `market.ai-credits.*` en `application.properties` (y sus variables de entorno asociadas):

| Propiedad | Variable de entorno | Valor por defecto | Descripción |
|---|---|---|---|
| `market.ai-credits.enabled` | `MARKET_AI_CREDITS_ENABLED` | `false` | Feature flag maestro para créditos de IA. Si está apagado (`false`), la creación o edición de ofertas o premios de tipo `AI_CREDITS` se rechaza con error 400 (`item_type`: "Los créditos de IA todavía no están disponibles."). Mientras está apagado, `GET /api/market/templates` no lista la plantilla `tpl-ai-credits` y `AiCreditDeliveryJob` no corre. |
| `market.ai-credits.auctions.enabled` | `MARKET_AI_CREDITS_AUCTIONS_ENABLED` | `false` | Sub-flag para permitir ítems `AI_CREDITS` en subastas. Si está apagado (`false`), lanzar una subasta con créditos de IA responde 400. |
| `market.ai-credits.chests.enabled` | `MARKET_AI_CREDITS_CHESTS_ENABLED` | `false` | Sub-flag para permitir premios `AI_CREDITS` en cofres (tpi-llm#416). Requiere también el flag maestro. Si está apagado (`false`), crear o editar un cofre con un premio de créditos de IA responde 400 (`prizes[i].source_offer_id`: "Los créditos de IA todavía no pueden ser premio de un cofre.") y una compra de cofre cuyo sorteo resulta en créditos de IA se rechaza (`AI_CREDITS_UNAVAILABLE`) sin reservar en LLM ni pedir el hold de monedas. |
| `market.ai-credits.client` | `MARKET_AI_CREDITS_CLIENT` | `mock` (`gateway` en prod) | Selector de cliente HTTP hacia LLM: `mock` (simulado en memoria con cupo inicial de 1.000.000 de créditos y validación sintética de `COMMITTED`, ideal para desarrollo y tests sin LLM) o `gateway` (`HttpLlmCreditMarketClient`, que envía llamadas reales vía API Gateway). En el perfil `prod` se fuerza a `gateway`. |
| `market.ai-credits.base-path` | `MARKET_AI_CREDITS_BASE_PATH` | `/api/llm/internal/v1/credit-market` | Prefijo de ruta base ruteado por el API Gateway hacia el microservicio `llm-service`. |
| `market.ai-credits.connect-timeout-ms` | `MARKET_AI_CREDITS_CONNECT_TIMEOUT_MS` | `2000` | Timeout de conexión HTTP hacia el Gateway (en milisegundos). |
| `market.ai-credits.read-timeout-ms` | `MARKET_AI_CREDITS_READ_TIMEOUT_MS` | `5000` | Timeout de lectura/respuesta HTTP (en milisegundos). |
| `market.ai-credits.retry.initial-delay` | `MARKET_AI_CREDITS_RETRY_INITIAL_DELAY` | `5s` | Demora inicial antes del primer reintento de acreditación de créditos. |
| `market.ai-credits.retry.max-attempts` | `MARKET_AI_CREDITS_RETRY_MAX_ATTEMPTS` | `5` | Límite de intentos del job por orden: al agotarlos, una acreditación queda `delivery_status = FAILED` y una cancelación o una reserva de resultado desconocido queda `reservation_status = RECONCILIATION_REQUIRED`; ambas requieren conciliación manual. |
| `market.ai-credits.audience` | `MARKET_AI_CREDITS_AUDIENCE` | `llm-service` | Audiencia requerida para solicitar el token de servicio M2M ante el API Gateway. |
| `market.ai-credits.scope` | `MARKET_AI_CREDITS_SCOPE` | `llm.credit-purchase.manage,llm.credit-pool.manage` | Scopes OAuth2/M2M requeridos por LLM para autorizar a Mercado (operaciones de compra y gestión de cupos). |

### Orden seguro de activación en entornos reales

Para encender la funcionalidad de forma segura en un entorno conectado (ej. producción o staging con Gateway y LLM), se deben satisfacer y seguir los siguientes pasos en orden estricto, mitigando los bloqueos abiertos del contrato `b8-candidate-1`:

1. **Aprovisionar la identidad de servicio M2M de Mercado (bloqueo #5):**
   Identity debe dar de alta las credenciales de servicio de Mercado y publicar los scopes correspondientes para el mercado de créditos de LLM. Configurar `APP_CLIENT_ID`, `APP_CLIENT_SECRET`, `MARKET_AI_CREDITS_AUDIENCE` y `MARKET_AI_CREDITS_SCOPE`. Si se enciende el cliente sin scopes autorizados, las llamadas a LLM responderán `403 caller_not_authorized`.
2. **Validar la verificación de `COMMITTED` por Accounting (bloqueo #1):**
   Accounting debe contar con el verificador o endpoint para que `llm-service` compruebe fehacientemente que el hold de monedas está en estado `COMMITTED` al acreditar (`POST /orders/{order_id}/delivery`). Si esto no está disponible en Accounting, LLM no podrá confirmar los pagos y responderá `503 payment_unverifiable`.
3. **Verificar alineación de TTL de compras directas (bloqueo #4):**
   Asegurar que los tiempos de expiración de holds (`ttl_seconds`) y los plazos de confirmación de la saga en Mercado (`purchase.confirmation-deadline.*`) permitan completar la reserva y el débito antes de que el hold venza o la reserva en LLM quede desfasada.
4. **Configurar el cliente Gateway y parámetros de red:**
   Asegurar `MARKET_AI_CREDITS_CLIENT=gateway`, verificar que `MARKET_AI_CREDITS_BASE_PATH` apunte a la ruta correcta en el Gateway, y que los timeouts y reintentos estén acordes a la latencia esperada.
5. **Activar el feature flag principal (`MARKET_AI_CREDITS_ENABLED=true`):**
   Una vez que Servicio de LLM / Inteligencia Artificial haya aprovisionado los cupos en `llm-service`, encender `MARKET_AI_CREDITS_ENABLED=true`. Esto habilitará a los docentes a crear ofertas de créditos asociadas a sus cupos (`capacity_pool_id`), y permitirá a los alumnos adquirir los paquetes desde la vitrina.
6. **Activar subastas de créditos (`MARKET_AI_CREDITS_AUCTIONS_ENABLED=true`) [opcional/fase posterior]:**
   Habilitar únicamente cuando el flujo de compra directa esté estabilizado y el contrato con Servicio de LLM / Inteligencia Artificial ratifique la operatoria de subastas (las cuales reutilizan el cupo de una oferta existente y liquidan reservando para el ganador).
7. **Activar premios de créditos en cofres (`MARKET_AI_CREDITS_CHESTS_ENABLED=true`) [opcional/fase posterior]:**
   Habilitar únicamente cuando Servicio de LLM / Inteligencia Artificial acepte la verificación de pago de los holds de cofres (tpi-llm#416). El hold de un premio de créditos de IA viaja como `DIRECT_PURCHASE` con la misma referencia de compra que una compra en tienda.

**Referencia de compra en el hold (B8, contrato `b8-candidate-2`):** todo hold de créditos de IA de compra directa o de cofre (`HOLD_CREATE_REQUESTED`) lleva `offer_id` (id de la oferta en decimal canónico positivo, ej. `"42"`, el mismo valor enviado a LLM) y `credits_quantity`, ambos tomados de la orden de créditos de IA persistida. Accounting los guarda de forma opaca (tpi-accounting#436) para que Servicio de LLM / Inteligencia Artificial verifique el pago. Los holds de otros ítems y las pujas de subastas no los envían.

## Mensajería y Contratos Asíncronos (AsyncAPI)

La especificación formal de los eventos de dominio emitidos por Mercado hacia Kafka en el tópico `market.events` se encuentra documentada en formato AsyncAPI 3.0.0:
- [Especificación AsyncAPI de Mercado](docs/async_doc/market-asyncapi.yaml)

## Mapa de endpoints

A continuación se detalla la totalidad de los 65 endpoints REST expuestos por los 28 `@RestController` de Mercado, organizados por área temática. Para más información técnica y de configuración, consultar:
- [Configuración y variables de entorno](docs/configuration.md)
- [Códigos de error de la plataforma](docs/error-codes.md)
- [Documentación funcional de la aplicación](docs/app_doc/README.md)

### Auction settlement administration

| Método | Ruta | Descripción |
|---|---|---|
| `POST` | `/api/market/admin/auctions/{auctionId}/settlement/cancel` | Cancel auction settlement |
| `POST` | `/api/market/admin/auctions/{auctionId}/settlement/retry` | Retry auction settlement |

### Auctions

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/courses/{courseId}/auctions` | List the open auctions of a course |
| `POST` | `/api/market/courses/{courseId}/auctions` | Launch a direct-lot auction |
| `GET` | `/api/market/courses/{courseId}/auctions/drafts` | List the draft and scheduled auctions of a course |
| `POST` | `/api/market/courses/{courseId}/auctions/drafts` | Create an auction draft |
| `GET` | `/api/market/courses/{courseId}/auctions/history` | List the ended, closed and cancelled auctions of a course |
| `GET` | `/api/market/courses/{courseId}/auctions/manage` | List every auction of a course for its staff |
| `GET` | `/api/market/courses/{courseId}/auctions/{auctionId}` | Read an auction of a course |
| `PATCH` | `/api/market/courses/{courseId}/auctions/{auctionId}` | Edit a draft or scheduled auction |
| `DELETE` | `/api/market/courses/{courseId}/auctions/{auctionId}/bids` | Retirar una oferta confirmada |
| `GET` | `/api/market/courses/{courseId}/auctions/{auctionId}/bids` | List the bids of an auction |
| `POST` | `/api/market/courses/{courseId}/auctions/{auctionId}/bids` | Registrar una oferta pendiente |
| `GET` | `/api/market/courses/{courseId}/auctions/{auctionId}/bids/mine` | Consultar la propia oferta en una subasta |
| `POST` | `/api/market/courses/{courseId}/auctions/{auctionId}/cancel` | Cancel a draft, scheduled or open auction |
| `POST` | `/api/market/courses/{courseId}/auctions/{auctionId}/close` | Close an open auction before its end |
| `GET` | `/api/market/courses/{courseId}/auctions/{auctionId}/detail` | Read one auction of a course |
| `POST` | `/api/market/courses/{courseId}/auctions/{auctionId}/open` | Open an auction draft now |
| `GET` | `/api/market/courses/{courseId}/auctions/{auctionId}/ranking` | Read the ranking of an auction of a course |
| `POST` | `/api/market/courses/{courseId}/auctions/{auctionId}/schedule` | Schedule an auction draft |

### Base Templates

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/templates` | Listar las plantillas base disponibles |

### Catalog Offers

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/offers/{id}` | Consultar detalle de una oferta |
| `GET` | `/api/v1/market/offers/{id}` | Consultar detalle de una oferta |

### Course Goals

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/courses/{courseId}/goals` | Listar las metas colectivas del curso |
| `GET` | `/api/market/courses/{courseId}/goals/{goalId}` | Ver el detalle de una meta colectiva |
| `GET` | `/api/market/courses/{courseId}/goals/{goalId}/contributors` | Ver los aportantes y no aportantes de una meta colectiva |
| `GET` | `/api/market/courses/{courseId}/goals/{goalId}/contributors/summary` | Ver quién aportó a una meta colectiva y cuánto |

### Course Sales Summary

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/courses/{courseId}/sales/history` | Historial de compras del mercado de un curso |
| `GET` | `/api/market/courses/{courseId}/sales/summary` | Resumen de ventas del mercado de un curso |

### Dev Mock Bank

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/dev/mock-bank/balance` | Consultar mi saldo simulado (solo dev) |
| `PUT` | `/api/market/dev/mock-bank/balance` | Fijar el saldo simulado (solo dev) |
| `POST` | `/api/market/dev/mock-bank/balance/account-deactivation` | Simular la baja de mi cuenta en un curso (solo dev) |
| `POST` | `/api/market/dev/mock-bank/balance/credit` | Acreditar monedas al saldo simulado (solo dev) |

### Market Orders

| Método | Ruta | Descripción |
|---|---|---|
| `POST` | `/api/market/courses/{courseId}/orders` | Iniciar orden de compra en el mercado |
| `GET` | `/api/market/orders/stream/{orderId}` | Seguir el progreso de una orden de compra en tiempo real |

### Platform Sales Summary

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/sales/summary` | Resumen de ventas de toda la plataforma |

### Professor Catalog Management

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/courses/catalog/summary` | Resumen de vitrinas de varias cohortes |
| `GET` | `/api/market/courses/{courseId}/catalog/manage` | Consultar gestión del catálogo completo del curso |
| `GET` | `/api/market/courses/{courseId}/catalog/manage/{offerId}` | Consultar una oferta del catálogo para gestión |
| `POST` | `/api/market/courses/{courseId}/catalog/manage` | Publicar una nueva oferta en el catálogo del curso |
| `PATCH` | `/api/market/courses/{courseId}/catalog/manage/{offerId}` | Editar una oferta ya publicada |

### Professor Chest Management

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/courses/{courseId}/chests` | Listar los cofres del curso |
| `POST` | `/api/market/courses/{courseId}/chests` | Crear un cofre en borrador |
| `DELETE` | `/api/market/courses/{courseId}/chests/{chestId}` | Descartar un borrador de cofre |
| `GET` | `/api/market/courses/{courseId}/chests/{chestId}` | Ver un cofre del curso |
| `PUT` | `/api/market/courses/{courseId}/chests/{chestId}` | Editar un cofre (PUT completo) |
| `POST` | `/api/market/courses/{courseId}/chests/{chestId}/deactivate` | Desactivar un cofre publicado |
| `POST` | `/api/market/courses/{courseId}/chests/{chestId}/publish` | Publicar o reactivar un cofre |

### Professor Goal Management

| Método | Ruta | Descripción |
|---|---|---|
| `POST` | `/api/market/courses/{courseId}/goals` | Crear una nueva meta colectiva para el curso |
| `DELETE` | `/api/market/courses/{courseId}/goals/{goalId}` | Descartar un borrador de meta colectiva |
| `PATCH` | `/api/market/courses/{courseId}/goals/{goalId}` | Actualizar parcialmente una meta colectiva |
| `POST` | `/api/market/courses/{courseId}/goals/{goalId}/cancel` | Cancelar una meta colectiva abierta |
| `POST` | `/api/market/courses/{courseId}/goals/{goalId}/publish` | Publicar una meta colectiva en borrador |

### Student Chests

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/courses/{courseId}/catalog/chests` | Listar los cofres publicados del curso |
| `GET` | `/api/market/courses/{courseId}/catalog/chests/{chestId}` | Ver un cofre publicado del curso |
| `POST` | `/api/market/courses/{courseId}/catalog/chests/{chestId}/orders` | Comprar un cofre del curso |

### Student Goals

| Método | Ruta | Descripción |
|---|---|---|
| `POST` | `/api/market/courses/{courseId}/goals/{goalId}/contributions` | Aportar monedas a una meta colectiva |

### Student Orders

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/orders` | Consultar mis compras del curso |
| `GET` | `/api/market/orders/{orderId}` | Consultar el detalle de una compra propia |
| `POST` | `/api/market/orders/{orderId}/cancel` | Cancelar una compra en curso |

### Student Storefront

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/courses/{courseId}/catalog` | Consultar vitrina de ofertas del curso |
| `GET` | `/api/market/courses/{courseId}/catalog/{itemId}` | Consultar detalle de una oferta del curso |

### gateway-diagnostics-controller

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/internal` | Internal Diagnostics |
| `GET` | `/api/market/public/ping` | Ping (Public) |
| `GET` | `/api/market/whoami` | Who Am I |

### jwks-status-controller

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/market/jwks-status` | JWKS Status |


