# TPI

Este proyecto es parte del Trabajo Práctico Integrador (TPI) realizado durante el año 2026, 
de la asignatura Programación IV y Metodología de Sistemas II de la carrera 
"Tecnicatura Universitaria en Programación" de la 
"Universidad Tecnológica Nacional - Facultad Regional Córdoba".

## roadmap-service (el equipo del módulo · Hoja de ruta)

Contexto canónico completo en [AGENTS.md](AGENTS.md) y en el repositorio cerebro [tpi-g10-cerebro](https://github.com/BenjaminPolzoni/tpi-g10-cerebro). Preguntas frecuentes rápidas de integración por microservicio en [docs/](docs/README.md). Roadmap **no calcula XP** ni maneja el ciclo de vida del desafío:
evalúa su Gate y registra el resultado con el XP ya calculado. Accounting es la fuente de vidas e
inventario; Roadmap no envía esos datos a Motor al iniciar (`tpi-g10-cerebro/contratos/accounting-roadmap-v1.md`).

### Correr local

Desde la raíz del repo, con Docker Desktop iniciado:

```bash
docker compose -f docker/docker-compose.yml up --build -d
```

Gate local (una vez por clon, sin costo de CI): `git config core.hooksPath .githooks`.
Cada push corre `mvn verify`; si falla, el push se bloquea. Detalle en `COMMANDS.md`.

Ese comando construye la app y levanta PostgreSQL. La app espera a que la base esté lista;
Flyway crea el esquema al arrancar. No hace falta crear `.env` para usar los valores locales
por defecto. La base queda disponible en `localhost:5432` para el IDE; la app solo es
accesible dentro de la red de Compose (`app:8010`), a través del Gateway cuando esté integrado.

```bash
docker compose -f docker/docker-compose.yml ps
docker compose -f docker/docker-compose.yml logs -f app
docker compose -f docker/docker-compose.yml down
```

Para desarrollar la app desde el IDE, levantar solo la base con
`docker compose -f docker/docker-compose.yml up -d postgres` y ejecutar la app con
`mvn spring-boot:run`. Para comprobar código, usar `mvn verify` (requiere Java 21 y Maven
instalados; el comando de Docker no los requiere). Sin Maven instalado, usar el wrapper del
repo: `.\mvnw.cmd spring-boot:run` (Windows) o `./mvnw spring-boot:run` (Linux/Mac).

Configuración por entorno: ver `.env.example`.
Los parámetros globales PAR se piden a Backoffice por REST y se cachean (`clients/backoffice`, contrato en `tpi-g10-cerebro/contratos/backoffice-par.md`); sin Backoffice, falla cerrado.

### Preparación de Identidad, Permisos y Multi-Organización (Identidad)

La integración de permisos se configura mediante la variable `AUTHZ_MODE` y permanece en `off` por defecto (valores: `off`, `shadow`, `on`). Las solicitudes de personas (`X-Principal-Type: user`) en rutas privadas requieren obligatoriamente el header confiable `X-Organization-Id` inyectado por el API Gateway; un UUID ausente o inválido recibe una respuesta genérica `404 Not Found` en todos los modos. El microservicio no tiene organización por defecto y los volúmenes inician vacíos (no hay backfill).

Una solicitud de servicio M2M (`X-Principal-Type: service`) en una ruta de tenant utiliza el header válido si se envía; cuando no se envía, el filtro `OrganizationContextFilter` acepta exactamente un parámetro de query `organization_id` válido como vía documentada de compatibilidad con el Gateway. Cuando se envían ambos, deben coincidir exactamente (de lo contrario responde `403 organization-mismatch`). Valores mal formados o repetidos se rechazan (`400`), y si no se envía ninguno se devuelve un error controlado `403 organization-required`. Un query param nunca reemplaza el header obligatorio en solicitudes de personas. Los tokens de servicio salientes se solicitan para la organización de la request, evento o fila procesada. No existe un flag de modo de organización: el aislamiento por curso y organización siempre está activo. El outbox, el job de disponibilidad obligatoria y la sincronización del grafo resuelven la organización a partir de las filas que procesan.

El catálogo final de permisos para personas reside en `RoadmapAuthorizationService` y sigue la convención de la plataforma `roadmap.<entidad>.read|write` (ej. `roadmap.graph.read`, `roadmap.graph.write`, `roadmap.student-progress.read`, `roadmap.ranking.read`). `roadmap.cohort.read` solo omite la comprobación de pertenencia en lecturas; las escrituras requieren `roadmap.cohort.write` además del permiso específico de la acción. `roadmap.students-progress.read` aplica al cuerpo docente consultando a otro alumno, `roadmap.student-progress.read|write` es el progreso del propio alumno, y `roadmap.course-roadmaps.read|write` abarca el listado y gestión de múltiples roadmaps. El catálogo debe declararse en `registry/services.yml` de `tpi-system-compose` y sincronizarse con Users antes de pasar a `AUTHZ_MODE=on`.

El job de disponibilidad obligatoria enumera organizaciones con inscripciones locales activas vía JDBC y recalcula cada organización con su contexto asociado antes de que Hibernate abra una sesión. El fallo de una organización no detiene al resto. Las migraciones `V73..V78` agregan `organization_id NOT NULL` sin valor por defecto a las tablas de outbox, disponibilidad obligatoria, roadmap, estado de alumno, estado de nodo y avatar global; `badge.organization_id` es nulo únicamente para insignias del sistema. Dado que estas migraciones se editaron *in situ*, las bases locales creadas con versiones anteriores deben ser recreadas (borrar volumen y migrar nuevamente).

Roadmap emite `organization_id` en el envelope de Kafka y en los headers del mensaje. Los eventos de dominio consumidos que carezcan de dicho valor son reintentados y enviados a la DLT correspondiente. Los eventos globales (`GLOBAL_CONFIGURATION_CHANGED`, `PARAMETER_CATALOG_DECLARED`, `PARAMETER_DEFINITION_CREATED`) se aceptan y procesan sin organización. `USERS_AUTHZ_BASE_URL` debe apuntar siempre al Gateway (`http://localhost:8080/api/users`), nunca directamente a Users.


### Neo4j (estructura del roadmap)

El mismo comando levanta Neo4j 5.26 Community, la base de grafos de la estructura del roadmap
(DEC-016, modelo en `docs/T-16-4-MODELO-GRAFO.md`). El módulo `graph` conecta la app con Neo4j.
La copia y lectura se activan por separado; B4 agrega las reglas del Gate al camino de lectura
protegido. Alcance, fallback y despliegue: [B4 — Gate desde Neo4j](docs/B4-GATE-NEO4J.md).
Para levantar solo Neo4j:

```bash
docker compose -f docker/docker-compose.yml up -d neo4j
```

- Neo4j Browser: `http://localhost:7474`, usuario `neo4j`, clave `demo-fxevCBrq9W`
  (`NEO4J_USER` / `NEO4J_PASSWORD`; la clave tiene que tener al menos 8 caracteres).
- Bolt, para el IDE o los tests: `bolt://localhost:7687`.
- Los datos viven en el volumen `neo4j_data`: sobreviven a `down` y se borran con `down -v`, que
  también borra los de PostgreSQL.

Para comprobar que está sano, que el modelo de ejemplo responde lo esperado y que los datos persisten:

```bash
sh docker/neo4j/verificar-neo4j.sh --persistencia
```

Detalle, decisiones y problemas comunes en `docs/T-16-1-NEO4J-COMPOSE.md`.

### Swagger y OpenAPI

Al ejecutar la aplicación localmente (puerto `8010`, `SERVER_PORT`):

- Swagger UI: `http://localhost:8010/swagger-ui.html` (también `/swagger-ui/index.html`).
- Contrato OpenAPI JSON: `http://localhost:8010/v3/api-docs`.

> **Nota sobre puertos:** El puerto HTTP principal del microservicio es el **8010**. En despliegues integrados o con Docker Compose, el servicio no publica este puerto al host y se accede a través del API Gateway local en `http://localhost:8080` (`GATEWAY_URL`). En el perfil `prod`, Swagger y OpenAPI se deshabilitan por seguridad.

### Salud y Gestión (Actuator en puerto 8011)

Las sondas de gestión y health corren en el puerto de management **8011** (`MANAGEMENT_PORT`, propiedad `management.server.port`):

```bash
curl -i http://localhost:8011/actuator/health/liveness    # 200 {"status":"UP"}: el proceso está vivo
curl -i http://localhost:8011/actuator/health/readiness   # 200 {"status":"UP"}: listo para recibir tráfico
curl -i http://localhost:8011/actuator/health/outbox      # Estado del transactional outbox
```

Para ver que readiness cae y liveness no: `docker compose -f docker/docker-compose.yml stop postgres`;
readiness pasa a `503` y liveness sigue en `200`. Con `docker compose -f docker/docker-compose.yml start postgres` vuelve a `200`.
Readiness también es `503` mientras la app arranca y hasta que Flyway aplicó las migraciones. Los endpoints de Actuator son internos y no se publican a través del Gateway.

### Resumen de Módulos de la API (`/api/roadmap/**`)

El microservicio expone **116 métodos handler** (117 rutas HTTP: `ProfessorCharacterController#cohortProfessorsCharacters` está mapeado a dos rutas) a través de 38 controllers REST (más 3 componentes de envelope y manejo global de errores).
Para el catálogo exhaustivo con parámetros, roles, permisos `@RequirePermission`, DTOs y ejemplos de request/response, consultar el documento canónico:
👉 **[Catálogo Completo de Endpoints (docs/API-ENDPOINTS.md)](docs/API-ENDPOINTS.md)**

| Módulo / Funcionalidad | Controllers Involucrados | Endpoints | Descripción General |
|---|---|:---:|---|
| **Diagnóstico y Ping** | `PingController` | 1 | Ping público sin autenticación (`/public/ping`) |
| **Estructura y Nodos** | `GraphController`, `NodeController`, `GraphAdminController` | 28 | CRUD de unidades y nodos, lectura de contenidos, modo AND/OR de prerrequisitos, obligatoriedad e IA por nodo |
| **Visualización y Layout** | `GraphViewController`, `RoadmapLayoutController` | 5 | Proyección visual del roadmap, biomas, iconos y persistencia de posiciones 2D del canvas |
| **Gestión de Roadmaps** | `RoadmapManagementController` | 9 | Múltiples roadmaps por curso (T-17.1), clonación, activación del principal, grupos y vinculación |
| **Gate de Elegibilidad** | `GateController` | 2 | Evaluación de acceso a desafíos para alumnos (HU-48) y servicio-a-servicio para el Motor (HU-16, v1.19) |
| **Progreso, Salud y XP** | `ProgressController`, `HealthController`, `XpHistoryController` | 11 | Avance del alumno, lectura de teóricos, cálculo de salud/vidas e historial append-only de XP por desafíos |
| **Ranking y Desempate** | `RankingController`, `CourseRankingSettingsController` | 5 | Tabla de posiciones en vivo por XP o score, desempate en 4 criterios (RF-RNK-11), zonas P90/P10 y ajustes de visualización |
| **Insignias y Niveles** | `BadgeController`, `BadgeCatalogController`, `LevelController` | 11 | Catálogo de insignias de sistema y docente, otorgamiento automático y curva de 10 niveles oficial (PAR-09) |
| **Desafíos y Calendario** | `ChallengePoolController`, `ChallengeWindowController`, `ChallengeCalendarController`, `CohortChallengesController`, `CohortChallengeWindowsController`, `UpcomingChallengesController`, `ChallengeCoursesController` | 8 | Catálogo de desafíos disponibles, calendario, ventanas de entrega y próximos desafíos para el Home |
| **Personalización** | `StudentAvatarController`, `CourseMentorController`, `ProfessorCharacterController` | 11 | Avatar global/curso, mascotas, diálogo de mentores y personajes 3D del docente |
| **Minijuego del Cofre** | `ChestGameController` | 8 | Minijuego post-desafío (V92/V97), barajado, selección de cofres y entrega de recompensas con Accounting |
| **Sincronización y Validación**| `SectionSyncController`, `StructureValidationController`, `TypedRelationController`, `BoundaryNodeAdminController` | 10 | Sincronización asíncrona con Courses (HU-36), validación de ciclos, grafo acíclico y relaciones tipadas |
| **Parámetros y Administración**| `CourseParametersController`, `GroupProgressController`, `InventoryController`, `OutboxAdminController` | 5 |
| **Dashboards** | `StudentDashboardController`, `CohortDashboardController` | 3 | Serie semanal de XP del alumno y dashboards de cohorte | Parámetros efectivos, progreso por comisiones (HU-44), inventario local y administración manual del Outbox |

Todas las rutas privadas requieren `X-User-Id` y `X-User-Roles` (inyectados por el Gateway). Los roles admitidos son `ADMIN`, `GESTOR`, `PROFESSOR` y `STUDENT`.

### Consumidor y Productor Kafka (contratos-kafka v8+)

La fuente de verdad para la integración asíncrona es la skill oficial `contratos-kafka` (v8 en adelante; hoy v12) del Skill Hub
(mantenida por Social y Notificaciones). Reemplaza cualquier estándar previo o documento local. Todo mensaje
viaja en texto plano JSON (con `StringSerializer` y `StringDeserializer`) y en **snake_case** (sobre y payload),
respetando estrictamente el sobre canónico obligatorio de 6 campos, más `organization_id` opcional como
séptimo campo en los eventos de dominio:

```json
{
  "event_id": "123e4567-e89b-12d3-a456-426614174000",
  "event_type": "CHALLENGE_COMPLETED",
  "event_version": 1,
  "timestamp": "2026-09-28T04:26:00Z",
  "producer": "tema-03-challenges-service",
  "organization_id": "11111111-1111-4111-8111-111111111111",
  "payload": {}
}
```

- **Validación estricta del envelope**: `EventParser.parse()` valida los 6 campos obligatorios y exige que
  `event_version` sea estrictamente el entero `1` (ausente, decimal o texto `"1"` derivan a DLT). Un sobre en
  camelCase va a la DLT: v8 admite un único nombre por campo. `organization_id` es opcional; si viene en el
  sobre y en el header de Kafka, ambos valores deben coincidir. Los eventos globales
  (`GLOBAL_CONFIGURATION_CHANGED`, `PARAMETER_CATALOG_DECLARED`, `PARAMETER_DEFINITION_CREATED`) no lo llevan.
- **Consumo por dominios**:
  - `challenges.events`: `CHALLENGE_COMPLETED`, `CHALLENGE_ABORTED`, `CHALLENGE_ARCHIVED` y `CHALLENGE_RESULT_RECTIFIED` (dominio Desafíos / Motor de desafíos; key `id_user`; se filtra por `producer = tema-03-challenges-service`).
  - `accounting.events`: `LIFE_CREDITED` y `LIFE_DEBITED` (dominio Contabilidad / Contabilidad); el payload de Accounting sigue en camelCase y se acepta con alias de lectura hasta `tpi-accounting#227`.
  - `courses.events`: `STUDENT_ENROLLED`, `STUDENT_UNENROLLED` y `COURSE_COHORT_ARCHIVED` (dominio Cursos / Cursos).
  - `administration.events`: `GLOBAL_CONFIGURATION_CHANGED` y `PARAMETER_DEFINITION_CREATED` (dominio Administración / Backoffice; key `param_key`).
  - `challenges.results` (**retirado**): no hay consumidor ni flag de compatibilidad v1/v2;
    los cierres vigentes se procesan por `challenges.events` (ver `docs/B10-RETIRO-RESULTADOS-LEGADOS.md`).
- **Consumer Group**: `tema-10-roadmap-service-group` configurado en properties y listeners con `ack-mode: manual`.
- **Resiliencia y DLT**: 3 reintentos con intervalo fijo de 2000 ms (`FixedBackOff`). Los errores no reintentables
  (`NonRetryableEventException`) o eventos que agotan reintentos son derivados a la DLT del dominio emisor
  (`<dominio>.events.DLT`).
- **Productor / Transactional Outbox**: Publicación confiable y atómica en `roadmap.events` (`KAFKA_TOPIC_ROADMAP`, key `student_id`, producer `tema-10-roadmap-service`). Eventos emitidos en la misma transacción: `NODE_COMPLETED`, `NODE_UNLOCKED` y `BADGE_AWARDED`.
  > **Nota sobre eventos no implementados:** `COURSE_LEVEL_UP` y `PERFORMANCE_ZONE_CHANGED` no existen en el código (no hay declaración ni emisión; quedan como propuesta futura). Contratos formales en [docs/contracts/roadmap-events-v1.md](docs/contracts/roadmap-events-v1.md).
- **Disponibilidad obligatoria (#252)**: `ROADMAP_MANDATORY_AVAILABILITY_CHANGED` en `roadmap.events`, key
  `student_id`, con payload snake_case `student_id`, `course_cohort_id`, `mandatory_completed_count`,
  `mandatory_available_count`, `optional_available_count` y `occurred_at`. Se emite solo cuando cambian los
  contadores; el último estado se deduplica en `student_mandatory_availability` por `(course_cohort_id, student_id)`.
  El scheduler es el único backfill: corre una vez después del arranque (`initial-delay`) y luego espera
  `scheduled-delay`; se controla con `app.features.mandatory-availability.*`. Si Courses no responde, el cálculo
  falla cerrado y no emite para ese alumno.
- **Contrato AsyncAPI**: Especificación formal disponible en `tpi-g10-cerebro/contratos/roadmap-service.asyncapi.yaml`.

### Clientes HTTP Externos e Integración (Gateway)

Toda comunicación saliente hacia otros microservicios de la plataforma se canaliza estrictamente a través del API Gateway (`GATEWAY_URL`, por defecto `http://localhost:8080`), nunca de forma directa punto a punto.

Cada cliente HTTP cuenta con interfaces desacopladas en el paquete `clients/` y se parametriza mediante `app.clients.<cliente>.mode` (`http` o `stub`), timeouts dedicados, caché local y circuit breakers:

| Cliente | Servicio Destino (Tema) | Modos Soportados | Audiencia Token / Scope M2M | Funcionalidad Principal |
|---|---|:---:|---|---|
| **Backoffice** | Backoffice | `http` | `backoffice-service`<br>`backoffice.parameters.read` | Consulta de parámetros globales de la plataforma (PAR-xx) y escala oficial de niveles (PAR-09). |
| **Courses** | Courses (Cursos) | `http` / `stub` | `course-service`<br>`course.enrollment.read` | Verificación de matrícula, políticas de IA de cohortes y metadatos de cursos. |
| **Course Sections** | Courses (Cursos) | `http` | `course-service`<br>`course.sections.read` | Lectura de unidades y sincronización del árbol temático con el roadmap. |
| **Course Materials**| Courses (Cursos) | `http` / `stub` | `course-service`<br>`course.activities.read` | Consulta de actividades y materiales pedagógicos asociados a nodos de contenido. |
| **Course Groups** | Courses (Cursos) | `http` | `course-service`<br>`course.enrollment.read` | Comisiones de la cohorte y pertenencia del alumno para el avance por comisión. |
| **Course Restrictions**| Courses (Cursos)| `http` | `course-service`<br>`course.restrictions.read` | Restricciones de fecha y grupo para el Gate de elegibilidad. |
| **Course Participants**| Courses (Cursos)| `http` | `course-service`<br>`course.enrollment.read` | Padrón de inscriptos para el cálculo del ranking de la cohorte. |
| **Motor de Desafíos**| Challenges (Motor de desafíos)| `http` / `stub` | `engine-challenge-service`<br>`challenges.catalog.read` | Catálogo de desafíos disponibles, validación de existencia y consulta de notas (`grades.roster.read`). |
| **Motor Stakes** | Challenges (Motor de desafíos)| `http` | `engine-challenge-service`<br>`engine-challenge.attempt.stakes.read` | Consulta contractual de si el próximo intento arriesga vida (`next-attempt-stakes`, v1.19). |
| **Inventario / Vidas**| Accounting (Contabilidad)| `http` | `accounting-service`<br>`accounting.account.read` | Consulta de vidas disponibles (`lives-availability`) y equipamiento del alumno para el Gate. |
| **Cuentas Ranking** | Accounting (Contabilidad)| `http` | `accounting-service`<br>`accounting.account.read` | Lote de vidas perdidas para el segundo criterio de desempate del ranking (RF-RNK-11). |
| **Cofre Rewards** | Accounting (Contabilidad)| `http` | `accounting-service`<br>`accounting.reward.write` | Acreditación transaccional de gemas/vidas ganadas en el minijuego del cofre. |
| **User Profiles** | Users (Identidad) | `http` | `users-service`<br>`users.profile.read` | Nombres y legajos de alumnos para visualización del ranking y paneles. |
| **Auth Técnico** | Users (Identidad) | `http` | *(emisión client_credentials)* | Generación de tokens técnicos de servicio multi-organización (`OrganizationServiceTokenProvider`). |

Para los detalles de configuración de cada cliente, ver [CONFIGURACION.md](docs/CONFIGURACION.md).

### Perfiles de Ejecución de Spring Boot

El servicio dispone de tres perfiles preconfigurados en `src/main/resources/`:
1. **`dev` (`application-dev.properties`):** Perfil que usa `docker/docker-compose.yml` por defecto (`SPRING_PROFILES_ACTIVE:-dev`); `.tpi/platform/` usa `prod`. Para desarrollo local en IDE o con `docker compose`. Conecta a PostgreSQL local (`5432`), Kafka local (`29092`), Gateway local (`8080`) y habilita `spring.jpa.show-sql=true`.
2. **`integrated` (`application-integrated.properties`):** Para pruebas en el mallado Tailnet o con microservicios compartidos. Activa clientes reales por HTTP hacia Accounting, Courses y Motor con sus scopes definitivos.
3. **`prod` (`application-prod.properties`):** Perfil para despliegues productivos. Aplica política de *fail-fast* (no admite contraseñas por defecto ni URLs a `localhost`), fuerza todos los clientes HTTP a `mode=http`, desactiva logs SQL y apaga Swagger/OpenAPI.

### Levantar el microservicio y conectarlo al API Gateway

El microservicio utiliza la plantilla oficial de integración de la plataforma (`.tpi/platform/`):

#### 1. Modo Mesh (servidor compartido por Tailscale)
Conecta el microservicio al ecosistema compartido (`nodo-2.red-privada.invalid`), registrándose en Eureka y quedando enrutable a través del API Gateway:

```bash
# En Git Bash:
cd .tpi/platform
./up.sh mesh
./verify.sh mesh
```

- Inicia el sidecar Tailscale (`roadmap-service-mesh`), la base de datos PostgreSQL (`roadmap-db`), Neo4j (`demo-fxevCBrq9W`) y el microservicio (`roadmap-service`).
- `verify.sh mesh` valida: healthcheck, resolución de MagicDNS, registro en Eureka y ruteo a través del Gateway (`/api/roadmap/public/ping`).

#### 2. Modo Local (Flow A completo en la PC)
Para correr contra un clon local de `tpi-system-compose`:

```bash
cd .tpi/platform
./up.sh local
./verify.sh local
```

#### 3. Modo Aislado / Standalone local
Para desarrollo puntual sin Gateway:

```bash
docker compose -f docker/docker-compose.yml up -d postgres
./mvnw spring-boot:run
```

### Estado de Implementación y Evolución

El servicio implementa el 100% de los requisitos comprometidos para la versión `2.0.0`:
- **Emisión de Token Técnico M2M:** Implementado y operativo mediante `OrganizationServiceTokenProvider` (implements `TechnicalTokenProvider`) para llamadas inter-servicio autenticadas con `client_credentials` y contexto multi-organización.
- **Ledger de XP y Eventos de Desafíos:** Consumo activo de `challenges.events` (`CHALLENGE_COMPLETED`, `CHALLENGE_ABORTED`, `CHALLENGE_ARCHIVED`, `CHALLENGE_RESULT_RECTIFIED`) con registro idempotente en `xp_movement` (hasta migración `V107`).
- **Niveles Oficiales:** Integración completa con la escala de 10 niveles de Backoffice (PAR-09) y actualización reactiva mediante `administration.events`.
- **Ranking y Desempate:** Cálculo en vivo con corte P90/P10 (`totalEnrolled >= 10`), orden por XP o notas (`LOCAL`/`MOTOR`), y desempate en 4 criterios según `RF-RNK-11` (insignias, vidas perdidas, ejercicios, tiempo).
- **Gate de Elegibilidad:** Integración completa con validación de matrícula, ventanas de Courses, vidas en Accounting y verificación gratuita vía Motor `next-attempt-stakes`.
- **Propuestas Futuras / Fuera de Alcance:** La emisión de eventos `COURSE_LEVEL_UP` y `PERFORMANCE_ZONE_CHANGED` permanece como propuesta arquitectónica futura sin implementación en el código actual.

### Verificación de contratos vigentes

La [guía de verificación de contratos de Roadmap](docs/ROADMAP-CONTRACT-VERIFICATION-MAP.md) relaciona las fuentes actuales con sus tests: organización, prerrequisitos, eventos y límites de cada comando de validación.
