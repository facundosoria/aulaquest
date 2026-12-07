#  TPI Backoffice — Guía de Desarrollo

Este documento explica cómo levantar y trabajar con el microservicio **Backoffice** (equipo de Backoffice).  
El microservicio administra la configuración global de la plataforma, la gobernanza de modelos y la consolidación de analítica/reportes.

---

## 🏛️ Contrato de Nombres (según `idea.md` / Identidad)

Siguiendo la convención oficial de arquitectura de cátedra y del API Gateway (Identidad):

| Componente | Convención oficial (`idea.md`) | Valor en nuestro microservicio |
|---|---|---|
| **Nombre del Repositorio** | `tpi-{nombre}` | `tpi-backoffice` |
| **Nombre Eureka (`spring.application.name`)** | `{nombre}-service` | `backoffice-service` |
| **Prefijo de ruteo externo en Gateway** | `/api/{nombre}/**` | `/api/backoffice/**` (y `/api/administration/**`, `/api/reports/**`) |

---

## ⚙️ Delimitación de Parámetros Globales (PAR-01..24)

El catálogo global de la plataforma comprende hasta 24 parámetros, pero **el Backoffice NO gestiona todos**. De acuerdo con el plan canónico (`plan/PARAMETROS.md` y `tareas-sprint1.md`):

### ❌ Parámetros EXTERNOS (NO pertenecen a Backoffice)
Los siguientes parámetros fueron descartados de nuestro dominio y **NO deben existir en nuestro seed de base de datos**:
- **`PAR-03`** (Monedas por desafío obligatorio/opcional): **EXTERNO** gestionado por **Mercado**.
- **`PAR-06`** (Precio de una vida): **EXTERNO** gestionado por **Mercado**.
- **`PAR-07`** (Precio de equipamiento): **EXTERNO** gestionado por **Mercado**.
- **`PAR-12`** (Vidas iniciales y máximo): **EXTERNO** gestionado por **Contabilidad (Banco)**.
- **`PAR-24`** (`session_inactivity_timeout_minutes`): **EXTERNO** gestionado por **Identidad (Usuarios)**.

### ✅ Parámetros gestionados por Backoffice
- **Confirmados (PRD):** `PAR-01`, `PAR-02`, `PAR-04`, `PAR-05`, `PAR-08`, `PAR-09`, `PAR-10`, `PAR-11`, `PAR-13`, `PAR-14`, `PAR-15`, `PAR-16`, `PAR-17`, `PAR-18`.
- **Candidatos deducidos (a validar):** `PAR-19` (penalidad tardía), `PAR-20` (ventana de gracia), `PAR-22` (límite desafíos IA), `PAR-23` (frescura reporting), `PAR-25` (vencimiento de intento). *(PAR-21 suspendido)*.
- **Regla estricta:** En la tarea US-01 T1 (Damian), el seed `V2__global_parameter.sql` se inicializa **sin** PAR-03, 06, 07 ni 12.

---

## 🔄 Escenarios de desarrollo

**H2 ya no se usa en ningún perfil de ejecución** — solo lo usa Maven automáticamente durante `mvn test` / `mvn verify` (vía `src/test/resources/application.properties`), con Flyway deshabilitado ahí a propósito. El perfil `dev` de la aplicación (`application-dev.properties`) se conecta a **PostgreSQL real**, igual que `prod`; la diferencia entre ambos es solo Eureka y algunos timeouts, no el motor de base de datos.

### Perfiles `dev` y `prod`

El perfil **no está hardcodeado** en `application.properties`: lo define el entorno. Sin ningún perfil la app no tiene datasource y no arranca, a propósito.

| | `dev` | `prod` |
|---|---|---|
| Cómo se activa | `-Dspring-boot.run.profiles=dev`, o `SPRING_PROFILES_ACTIVE=dev` en el IDE | `SPRING_PROFILES_ACTIVE=prod` en el compose (nunca dentro del jar) |
| Datasource, Kafka | Defaults a `localhost` (Postgres `5432`, Kafka `9094`) | **Sin defaults**: hay que pasarlos |
| Flyway | `baseline-on-migrate=true` y `out-of-order=true` (comodidad de desarrollo) | Valores estrictos (`false`): una migración con versión menor a las aplicadas falla el arranque en vez de colarse, y un esquema sin historial no se adopta en silencio |

> Los dos compose de este repo (`.compose/` y `.tpi/platform/`) son de desarrollo pero corren el perfil `prod`, así que pasan `SPRING_FLYWAY_OUT_OF_ORDER` y `SPRING_FLYWAY_BASELINE_ON_MIGRATE` en `true` (con PRs en paralelo, V35 desplegada antes que V34 haría fallar el arranque). Un compose de prod real **no** debe pasarlas.
| Datos | Lo que migra Flyway | Lo que migra Flyway (parámetros de plataforma y contratos de fuentes, sin datos de ejemplo); además `spring.sql.init.mode=never` |

**Variables obligatorias en `prod`.** Si falta alguna, o llega vacía, el servicio no arranca y el mensaje nombra la propiedad y la variable (nunca su valor):

| Variable | Propiedad |
|---|---|
| `SPRING_DATASOURCE_URL` (o `DB_URL`) | `spring.datasource.url` |
| `SPRING_DATASOURCE_USERNAME` (o `DB_USER`) | `spring.datasource.username` |
| `SPRING_DATASOURCE_PASSWORD` (o `DB_PASSWORD`) | `spring.datasource.password` |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `spring.kafka.bootstrap-servers` |
| `GATEWAY_URL` | `app.integration.gateway.base-url` |
| `EUREKA_URL` (salvo `EUREKA_CLIENT_ENABLED=false`) | `eureka.client.service-url.defaultZone` |
| `GATEWAY_SHARED_SECRET` | `app.security.gateway.shared-secret` |

`GATEWAY_SHARED_SECRET` es un caso aparte: tiene que **existir**, pero vacío es válido. T01 confirmó (2026-10-06) que el Gateway no envía ningún secreto, así que la confianza hacia él es el aislamiento de red y la verificación de origen queda apagada. Si se le pone un valor se enciende, y desde ese momento el filtro descarta la identidad de toda petición que no traiga el header `X-Gateway-Auth` con ese valor: no ponerlo hasta que el Gateway lo envíe. Si queda vacío, `ProdRequiredSettingsConfig` deja un `WARN` al arrancar avisando que la verificación de origen está apagada y que el puerto no debe exponerse fuera de la red del Gateway. Es una decisión de seguridad del equipo y de T01, no de este servicio.

`APP_URL` es opcional: URL pública para la entrada `servers` de OpenAPI. Vacía (default en `prod`) la deja afuera y Swagger llama al host que lo sirve; en `dev` es `http://localhost:8080`.

Usamos dos escenarios principales de desarrollo:
- 💻 **Desarrollo rápido** (Postgres + Kafka en Docker, app desde el IDE o `mvnw`)
- 🐳 **Entorno completo con Docker** (App + PostgreSQL multi-esquema + Apache Kafka, todo containerizado)

---

### 1️⃣ Desarrollo rápido (Postgres/Kafka en Docker, app en el IDE)

Este es el flujo del día a día: infraestructura liviana en Docker, la app corre nativa para tener hot reload (`spring-boot-devtools`) y debugger.

```bash
# 1. Levantar solo la infraestructura que necesites (Postgres siempre, Kafka si vas a tocar el Outbox/consumers)
docker compose -f .compose/docker-compose.yml up -d postgres
# o, si además necesitás Kafka:
docker compose -f .compose/docker-compose.yml up -d postgres kafka

# 2. Correr la app con el perfil dev, desde el IDE (Run/Debug) o por Maven:
# Windows
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
# Linux / macOS
./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"
```

**Qué pasa:**
- Arranca el microservicio localmente en tu máquina (Java 21 + Spring Boot 4.0.0), **sin** construir ninguna imagen Docker.
- Se conecta a **PostgreSQL real** en `localhost:5432` (contenedor `backoffice-postgres`) — no hay H2 en este flujo.
- Flyway migra el esquema automáticamente al arrancar (`ddl-auto=validate`: Hibernate valida contra lo que Flyway ya creó, no genera tablas él mismo).
- Eureka Discovery Client queda deshabilitado por defecto en `dev` (`EUREKA_ENABLED=false`) para evitar ruido de conexión.
- Si vas a ejercitar el Transactional Outbox o los consumers, necesitás también el contenedor `kafka` (broker accesible desde el host en `localhost:9094`).

**Accesos en modo rápido:**
- **App:** [http://localhost:8080](http://localhost:8080)
- **Swagger UI:** [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)
- **Ping:** [http://localhost:8080/ping](http://localhost:8080/ping)
- **Healthcheck:** [http://localhost:8081/actuator/health](http://localhost:8081/actuator/health) (Actuator escucha en el puerto de management, `MANAGEMENT_PORT`, por defecto `8081`)

**Cuándo usar:**
- Desarrollo rápido de lógica de negocio y endpoints, con debugger y hot reload.
- Validación real de migraciones Flyway y persistencia (sin eso, `mvn test` con H2 no las ejercita — Flyway está deshabilitado en tests).
- Iteración día a día sin pagar el costo de rebuildear una imagen Docker en cada cambio.

---

### 2️⃣ Entorno completo con Docker (App + PostgreSQL + Kafka, todo containerizado)

```bash
# El Dockerfile NO compila el proyecto (no es multi-stage): copia un jar ya existente.
# Sin este paso, el build de la imagen falla con "lstat /target: no such file or directory".
mvn clean package -DskipTests

docker compose -f .compose/docker-compose.yml up -d --build
```

**Qué pasa:**
- Levanta el contenedor de **PostgreSQL 16** con los esquemas lógicos `administration` y `reporting` inicializados.
- Levanta el broker de **Apache Kafka 7.6.0** (modo KRaft) para eventos asíncronos y Transactional Outbox.
- Construye la imagen de **backoffice-service** copiando el jar de `target/` (por eso el `mvn package` previo es obligatorio) y la levanta como contenedor separado.
- Todos los componentes se comunican por la red interna `backoffice-network`.
- La app arranca con el perfil `${SPRING_PROFILES_ACTIVE:-prod}` conectándose a Postgres y Kafka. Este compose pasa por sí mismo todas las variables que `prod` exige (ver "Perfiles `dev` y `prod`"); si lo copiás a otro entorno, tenés que pasarlas todas.
- `docker compose up` (sin `--build`) **no** vuelve a compilar/reconstruir la imagen si ya existe, aunque hayas cambiado código: para que un cambio se refleje siempre hay que repetir `mvn clean package -DskipTests` + `up --build`.

> [!NOTE]
> **Credenciales de desarrollo:** `postgres/postgres` son defaults de **este compose local** (y del perfil `dev`), para facilitar el desarrollo del equipo. El perfil `prod` de la app no trae ningún valor por defecto: en un despliegue real las credenciales llegan solo por variables de entorno o Vault.

> [!WARNING]
> **Kafka es un servicio externo (a modo de prueba local):**
> La infraestructura central de Apache Kafka, el catálogo de topics y la convención de eventos son administrados por el microservicio externo de **Notificaciones y chat (Social y Notificaciones)**.  
> El broker de Kafka incluido en este compose es **estrictamente a modo de prueba local** (simulador auxiliar) para permitir el testeo desconectado del Transactional Outbox (US-02) y de los consumidores.  
> **Para probar Kafka como corresponde en un entorno integrado real**, se debe hablar y coordinar la actualización de datos, esquemas de eventos y topics directamente con el equipo responsable de Kafka (Notificaciones y chat).

**Accesos:**
- **App:** [http://localhost:8080](http://localhost:8080)
- **Swagger UI:** [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)
- **Healthcheck / Ping:** [http://localhost:8080/ping](http://localhost:8080/ping)
- **PostgreSQL externo (desde host):** `localhost:5432`
- **PostgreSQL interno (desde contenedor):** `postgres:5432`
- **Kafka broker interno (desde contenedor):** `kafka:9092`
- **Kafka broker externo (desde host / IDE):** `localhost:9094`

**Conexión manual a PostgreSQL dentro del contenedor:**

```bash
docker exec -it backoffice-postgres psql -U postgres -d backoffice_db
```

**Conexión desde tu host (DBeaver / DataGrip / pgAdmin / CLI):**
- **Host:** `localhost`
- **Port:** `5432`
- **User:** `postgres`
- **Password:** `postgres`
- **Database:** `backoffice_db`

**Verificar esquemas y tablas una vez levantado (en `psql`):**

```sql
-- Ver los esquemas creados
\dn

-- Ver tablas del esquema administration
\dt administration.*

-- Ver tablas del esquema reporting
\dt reporting.*
```

**Cuándo usar:**
- Testing completo de integración del sistema.
- Validación de persistencia real y migraciones Flyway.
- Pruebas del ciclo Transactional Outbox hacia Kafka y Consumers.
- Demos o despliegues en un entorno reproducible e idéntico a producción.

---

## 🛠️ Comandos útiles

**Ver contenedores activos:**

```bash
docker ps
```

**Ver logs de la aplicación:**

```bash
docker compose -f .compose/docker-compose.yml logs -f backoffice-service
```

**Ver logs de PostgreSQL:**

```bash
docker compose -f .compose/docker-compose.yml logs -f postgres
```

**Ver logs de Apache Kafka:**

```bash
docker compose -f .compose/docker-compose.yml logs -f kafka
```

**Detener todo el entorno:**

```bash
docker compose -f .compose/docker-compose.yml down
```

**Reconstruir desde cero (incluye recreación limpia de base de datos y volúmenes):**

```bash
docker compose -f .compose/docker-compose.yml down -v
mvn clean package -DskipTests
docker compose -f .compose/docker-compose.yml up -d --build
```

---

## 🔧 Configuración de perfiles

| Perfil | Base de datos | Mensajería | Uso |
|---|---|---|---|
| `dev` | PostgreSQL real (`ddl-auto=validate`, Flyway migra) | Kafka en Docker (`localhost:9094` desde el host) | Día a día: app desde el IDE/`mvnw`, infra en Docker |
| `prod` | PostgreSQL (`administration` / `reporting`) | Apache Kafka real | Entorno Docker completo (`docker compose up --build`) y despliegue real |

> H2 en memoria **no es un perfil de la app** — solo lo usa Maven automáticamente durante `mvn test` / `mvn verify`, con Flyway deshabilitado (`src/test/resources/application.properties`). No sirve para validar migraciones ni persistencia real.

### Procesos programados (`@Scheduled`)

Todos los procesos programados comparten un pool de hilos: el publicador del outbox, el proyector del read model y su recálculo de riesgo, la limpieza de exportaciones, el evaluador de alertas de la HU14, la sincronización del resumen de prácticas y los que se agreguen. Spring Boot usa **un solo hilo** por defecto: un proceso lento (por ejemplo, un lote grande del proyector) atrasaba a los demás, y el outbox dejaba de publicar mientras tanto.

| Propiedad | Variable | Por defecto | Para qué |
|---|---|---|---|
| `spring.task.scheduling.pool.size` | `SCHEDULING_POOL_SIZE` | `6` | Hilos del scheduler: uno por proceso programado. Si se agrega un proceso, subir este valor **y** el pool de conexiones |
| `spring.task.scheduling.shutdown.await-termination` / `-period` | — | `true` / `30s` | Al apagar, la corrida en curso (un lote del proyector, una publicación del outbox) termina en vez de cortarse |
| `spring.datasource.hikari.maximum-pool-size` | `DB_POOL_MAX_SIZE` | `34` | Conexiones a PostgreSQL, también en el perfil `prod` |

**Pool de conexiones.** Cada hilo en segundo plano puede tener una conexión tomada al mismo tiempo mientras corre su transacción:
- uno por proceso programado (`@Scheduled`, hoy 6);
- los workers de exportación de HU09 (`AsyncConfig`, hasta 8);
- los 2 hilos de la siembra de vidas de T08 (`LivesSeedExecutorConfig`, `lives-seed-*`);
- uno por consumidor de Kafka (`@KafkaListener`, cada uno con un solo hilo: hoy `ChallengeEventConsumer`, `CourseEventConsumer`, `ReferenceConfigConsumer`, `ParameterCatalogConsumer`, `EconomyTransactionConsumer`, `LlmEventConsumer`, `RoadmapEventConsumer` y `OrganizationLifecycleConsumer`, 8 contando los que están detrás de un flag).

Con el pool anterior de 10, una ráfaga de pedidos HTTP mientras corren los procesos podía quedarse sin conexión y fallar por `connection-timeout`. **Regla: `DB_POOL_MAX_SIZE` ≥ procesos programados + workers de exportación + hilos de la siembra de vidas + consumidores de Kafka + 10 para HTTP** (hoy 6 + 8 + 2 + 8 + 10 = 34). Al agregar un `@Scheduled` o un `@KafkaListener`, o al subir la `concurrency` de un consumidor, hay que revisar el pool. `SchedulingConfigTest` cuenta los procesos y los consumidores del código y falla si la regla no se cumple.

**Apagado.** Docker espera 10 segundos por defecto antes de matar el contenedor. Los dos compose del repo le dan 40 (`stop_grace_period: 40s`) para que entren los 30 de espera del scheduler: el local (`.compose/docker-compose.yml`) y el del despliegue en la plataforma (`.tpi/platform/docker-compose.yml`, servicio `app`). Este último sale de la plantilla de la plataforma: **al sincronizarla con una versión nueva hay que conservar esa línea.** Si se despliega con otra herramienta, darle al menos esos 40 segundos.

Un proceso nunca se solapa consigo mismo: la corrida siguiente se programa recién cuando termina la anterior. Además, `ReadModelProjectionJob.run()` y `refreshRisk()` son `synchronized`, así que no se pisan entre ellos.

---

## 🔒 Seguridad por fila de los reportes (RLS, V20)

Las tablas de `reporting` con `course_id` (`cohort_roster`, `student_activity_summary`, `survey_summary` —V28— y las que se agreguen) tienen Row Level Security con `FORCE`: cada transacción de un reporte solo ve el curso que le asigna `ReportScopeResolver` (o todos, para ADMIN). Sin ese contexto no se ve ninguna fila.

**Requisito del usuario de PostgreSQL de la aplicación.** Un superusuario (por ejemplo `postgres`, el del compose) **ignora RLS aunque haya `FORCE`**. Por eso las lecturas de reportes cambian, dentro de su transacción, al rol `backoffice_rls` (sin `BYPASSRLS`, solo `SELECT` sobre `reporting` y, desde V45, sobre `administration.global_parameter_history` para la exportación `PARAMETERS_AUDIT`) con `set_config('role', 'backoffice_rls', true)`. Para eso el usuario de la aplicación tiene que **tener ese rol concedido**:

| Usuario con el que conecta la app | Qué hace V20 | Qué hay que configurar |
|---|---|---|
| Superusuario, o con `CREATEROLE` (caso del compose) | Crea `backoffice_rls` y lo concede al usuario que migra (`GRANT backoffice_rls TO current_user`) | Nada |
| Dueño de las tablas **sin** `CREATEROLE` | No puede crear el rol: deja un `WARNING` en el log de Flyway y sigue | Opción A: que un administrador de la base ejecute `CREATE ROLE backoffice_rls NOLOGIN NOSUPERUSER NOBYPASSRLS;` y `GRANT backoffice_rls TO <usuario_app>;` (más los `GRANT SELECT` de V20 y, si el rol se creó después de V45, `GRANT USAGE ON SCHEMA administration TO backoffice_rls;` y `GRANT SELECT ON administration.global_parameter_history TO backoffice_rls;`: sin ellos falla la exportación `PARAMETERS_AUDIT`). Opción B: correr con `REPORTING_RLS_ROLE=` (vacío): no se cambia de rol y `FORCE` aplica igual al dueño |
| Usuario que migra distinto del que usa la app | Concede el rol solo al que migra | `GRANT backoffice_rls TO <usuario_app>;` |

Si el rol está configurado pero el usuario no lo tiene concedido, cada reporte falla con `permission denied to set role "backoffice_rls"`. Para verificarlo: `SELECT pg_has_role(current_user, 'backoffice_rls', 'MEMBER');` conectado con el usuario de la app.

**El rol se aplica solo en transacciones de solo lectura.** `backoffice_rls` solo tiene `SELECT`. Por eso una transacción que también escribe conserva el usuario de la aplicación y solo fija el curso; por ejemplo, el pedido de exportación de HU09, que guarda el trabajo. De ahí salen dos reglas:
- **Todo servicio de reportes nuevo declara `@Transactional(readOnly = true)`.** Si no lo hace, igual se fija el curso, pero con un superusuario la RLS no aplica.
- **Los procesos sin request aplican el alcance ellos mismos**, al principio de cada transacción que toca estas tablas, con `TenantContext.apply(...)`. El worker de exportaciones usa el alcance que se autorizó al crear el trabajo, dentro de una transacción de solo lectura. El proyector del read model y su recálculo de riesgo usan `ReportScope.all()`, también cuando escriben: sin alcance, con un usuario que no es superusuario, sus escrituras violan la política y sus lecturas no ven filas. La futura ingesta de las encuestas de T02 (`survey_summary`) sigue la misma regla.

Propiedades: `reporting.access.rls-enabled` (`REPORTING_RLS_ENABLED`, encendida; en los tests con H2 está apagada), `reporting.access.rls-role` (`REPORTING_RLS_ROLE`, por defecto `backoffice_rls`) y `reporting.access.t02-membership-enabled` (`REPORTING_T02_MEMBERSHIP_ENABLED`, apagada por defecto y encendida por entorno; ver la sección siguiente).

### Pertenencia docente con T02 (Cursos)

Un PROFESOR solo lee los reportes de las cohortes donde enseña. Con `reporting.access.t02-membership-enabled=true` (por defecto) responde `T02TeacherMembershipAdapter`, que consulta a T02 (Cursos) por el Gateway. Con `false` responde `FailClosedTeacherMembershipAdapter`: no se confirma ninguna membresía docente y se deniegan las lecturas que la requieren (quien tiene el permiso `backoffice.org-reports.read` no la necesita). Con el flag apagado el arranque lo avisa con un `WARN` y `/actuator/info` muestra `teacher_membership`. El adaptador real consulta:

`GET /api/course/course-cohorts/{id}/teaching-memberships/{userId}` con el token de servicio del Backoffice (audience `course-service`, scope `course.teaching-membership.read`), que asevera la organización del pedido (`OrganizationServiceTokenInterceptor`): el Gateway rechaza con `GATEWAY_ORGANIZATION_REQUIRED` un token de servicio sin organización en una ruta `service-tenant`.

- **Es miembro** solo si T02 responde `200` con `active = true` y un `role` que esté en `teacher-roles` (por defecto `GESTOR`, `PROFESSOR` y `PROFESSOR_READ_ONLY`, los tres roles de staff de `CohortProfessorRole` de T02; el gestor de la cohorte también lee su panel docente, auditoría BO-006). Este endpoint solo conoce asignaciones docentes, así que un alumno nunca llega a ser miembro. T02 responde `404` si la cohorte no existe o está inactiva y si el usuario no tiene asignación activa; las cohortes `ARCHIVED` con asignación activa responden `200`, así que un PROFESOR sigue leyendo una cohorte archivada.
- **Falla cerrada:** un `403`, un `404` (el caso normal de "no es docente de esa cohorte"), un `5xx`, un timeout, un cuerpo ilegible o un token que no se pudo obtener dan `false` (el PROFESOR recibe 403, nunca 500). Un `id` que no sea un UUID canónico se rechaza sin llamar a T02. Solo se reintentan las lecturas (una vez ante 502, 503 o 504).
- **Autorregistro del curso:** el panel solo abre un curso que figura en `reporting.course_organization`, tabla que se llena con los eventos de `courses.events` y `challenges.events`. Una cohorte que nunca emitió un evento hacia el Backoffice no figuraba y daba `404` aunque el docente enseñara ahí. Ahora, si el curso no figura y T02 confirma que el PROFESOR enseña en él, el Backoffice lo registra con la organización del request (`CourseOrganizationRegistrar`, en su propia transacción porque el panel es de solo lectura) y sigue. Detalles:
  - Depende de este adaptador: con la membresía apagada nadie se confirma, así que no se registra nada y el `404` queda como antes. Un curso que T02 no confirma sigue en `404`, y uno ya registrado para otra organización también (gana el primer dueño).
  - **Confianza en T02 (verificada en su código):** la respuesta de `teaching-memberships` no trae la organización, así que el registro se apoya en que T02 resuelve la cohorte dentro de `?organization_id=` y responde `404` si es de otra. Se comprobó en `tpi-course` (commit `159b90309c5c66c2a200b4657a105a9c9a9a81b9`): `OrganizationScope.resolveService` toma `organization_id` del query param, `CourseCohortRepository.findByIdAndActiveTrue` filtra por ella, `CourseCohortProfessorService.getTeachingMembership` usa ese repositorio, y su test `TeachingMembershipApiControllerTest.teachingMembershipScopesServicePrincipalsByOrganization` cubre sin organización → `404`, organización propia → `200` y otra organización → `404`. Del lado del Backoffice, `T02TeacherMembershipAdapterTest` fija que la consulta siempre lleva el `organization_id` del request y que otra organización no resulta miembro. Riesgo residual: si T02 cambiara ese comportamiento, el Backoffice no lo detectaría por sí solo; conviene que T02 mantenga ese test.
  - Solo cubre al PROFESOR. El ADMIN con `backoffice.org-reports.read` sigue pasando por el registro y recibe `404` para un curso que el Backoffice no conoce.
  - Cuando después llega un evento de T02 de ese curso con la misma organización, no cambia nada; con otra, se descarta como `ORGANIZATION_MISMATCH`.
- **Para activarlo** hacen falta cuatro cosas fuera del código. Estado al 12/10:
  1. **`needs` de `backoffice-service` en el registro de la plataforma** (`tpi-integration.yml` ya lo declara): pedido en `tpi-system-compose#208`. Hasta que Identidad dé el alta y vuelva a sembrar el cliente, el token no sale y el PROFESOR sigue en 403.
  2. **Secreto del cliente de servicio provisionado.** La app lo lee de `SERVICE_CLIENT_SECRET` o, si no está, de `APP_CLIENT_SECRET`, que es el nombre que usan el template `.tpi/platform` y su Vault Agent (lo mismo con `SERVICE_CLIENT_ID` y `APP_CLIENT_ID`). Si falta, el arranque falla con el flag en `true`.
  3. ✅ **Endpoint `teaching-memberships` en T02:** ya está en `main` de `tpi-course`. Solo lo alcanzan servicios con rol `MS` y ese scope.
  4. ✅ **T02 ofrece `course.teaching-membership.read`** en el registro de la plataforma.
- **Cómo controlarlo:** el flag viene en `true` por defecto (`application.properties` y los dos compose) y sin el secreto del cliente de servicio el arranque falla. Se apaga por entorno con `REPORTING_T02_MEMBERSHIP_ENABLED=false`, nunca editando el código.
  - **Despliegue de la plataforma** (`.tpi/platform`): el template ya trae `REPORTING_T02_MEMBERSHIP_ENABLED` en `true`; el secreto lo inyecta Vault en `/run/secrets/app.env`. **Al sincronizar el template con una versión nueva hay que conservar ese default.**
  - **Local** (`.compose`): copiá `.compose/.env.example` a `.compose/.env` (ignorado por Git). El ejemplo trae `REPORTING_T02_MEMBERSHIP_ENABLED=false` a propósito, para arrancar sin credenciales, y ese valor del `.env` gana sobre el `:-true` del compose. Así arranca sin T02: el adaptador fail-closed responde y el PROFESOR recibe 403 en las lecturas que requieren membresía. **Para probar la membresía con T02 hacen falta los dos pasos:** cambiar el flag a `REPORTING_T02_MEMBERSHIP_ENABLED=true` en `.compose/.env` y completar `SERVICE_CLIENT_SECRET`. Completar solo el secreto deja el adaptador apagado. El secreto nunca se escribe en un archivo versionado. `GATEWAY_URL` apunta por defecto a `http://host.docker.internal:3000`, el nginx de la plataforma en el host: adentro del contenedor, `localhost` es el propio backoffice. Sin secreto, su línea queda comentada: una variable vacía taparía al secreto de Vault.
- **Al encenderlo,** probá con un docente real de una cohorte: si siempre da 403, mirá primero el `warn` del log (scope o token) y después `T02_BASE_PATH`, porque un 404 del Gateway por una ruta mal puesta se ve igual que un "no es docente".

| Variable | Por defecto | Para qué |
|---|---|---|
| `REPORTING_T02_MEMBERSHIP_ENABLED` | `true` | Con `true` responde el adaptador real de T02; con `false`, el fail-closed |
| `SERVICE_CLIENT_SECRET` (o `APP_CLIENT_SECRET`) | vacío | Secreto del cliente de servicio; por Vault o por un `.env` ignorado, nunca versionado |
| `T02_BASE_PATH` | `/api/course` | Ruta base de T02 detrás del Gateway |
| `T02_AUDIENCE` | `course-service` | Audience del token de servicio |
| `T02_MEMBERSHIP_SCOPE` | `course.teaching-membership.read` | Scope del token |
| `T02_TEACHER_ROLES` | `GESTOR,PROFESSOR,PROFESSOR_READ_ONLY` | Roles de cohorte que cuentan como docente |
| `T02_CONNECT_TIMEOUT_MS` / `T02_READ_TIMEOUT_MS` | `2000` / `2500` | Timeouts de la consulta |
| `T02_MAX_READ_ATTEMPTS` / `T02_RETRY_BACKOFF_MS` | `2` / `200` | Intentos de una lectura y pausa entre ellos |

### `PAR-12` efectivo de la cohorte desde T02 (HU24, S3-34)

El panel docente (`GET .../reports/courses/{courseId}/teacher`) devuelve `lives_config: { initial_lives, max_lives, source }`, una vez por cohorte: el front dibuja `max_lives` corazones por alumno. Lo resuelve `CohortLivesConfigPort`:

- **Flag apagado** (`reporting.access.t02-course-config-enabled=false`, por defecto): responde `GlobalCohortLivesConfigAdapter` con el `PAR-12` global (`source = GLOBAL`). **No se llama a T02.**
- **Flag encendido:** responde `T02CohortLivesConfigAdapter`, que pide la configuración efectiva de la cohorte a T02 por el Gateway con el token de servicio (audience `course-service`, scope propio). Si T02 responde un `PAR-12` válido, `source = COHORT`. Cualquier falla (4xx, 5xx, timeout, cuerpo ilegible, `PAR-12` ausente o inválido, token no disponible, id que no es UUID) cae al `PAR-12` global con un `warn` en el log, nunca en un 500.
- **Validación:** el valor de T02 y el global se leen con un parser propio de `reporting` (`LivesConfigValues`) que copia la regla de `LivesRules` sin importarla: `initial_lives` y `max_lives` enteros (un `3.0` cuenta como `3`), entre `0` y el máximo de un `int`, con `initial_lives <= max_lives`. Cualquier otro campo dentro de `value` se ignora.
- **Sin global usable** (falta, es inválido, la base falla o no se puede abrir la transacción, por ejemplo sin conexión libre en el pool): valor de fábrica `3 / 3` (referencia de Skill Hub) con `source = FACTORY_DEFAULT`.
- **Fuera de la transacción del reporte:** los adaptadores corren con `Propagation.NOT_SUPPORTED`. El rol `backoffice_rls` solo puede leer de `administration` la tabla `global_parameter_history` (V45) y, además, un `PAR-12` faltante dentro de esa transacción la marcaría como rollback-only (500). Mientras dura la consulta a T02 la conexión del reporte queda tomada, acotada por los timeouts.
- **Ruta y scope:** `GET /api/course/course-cohorts/{courseCohortId}/configuration` con `course.parameters.read`, el scope que exige Cursos (`CourseCohortParameterConfigurationController`). Se cambian por variable.
- **Hoy no se puede encender desde los composes.** `REPORTING_T02_COURSE_CONFIG_ENABLED` no está en el bloque `environment` de `.compose/docker-compose.yml` ni de `.tpi/platform/docker-compose.yml` (archivos compartidos), así que no llega al contenedor; se suma cuando T02 confirme el endpoint. El scope `course.parameters.read` está en los `needs` de `tpi-integration.yml`; sin él Identidad no emite el token. Además hace falta el secreto del cliente de servicio: con el flag en `true` y sin secreto, el arranque falla.

| Variable | Por defecto | Para qué |
|---|---|---|
| `REPORTING_T02_COURSE_CONFIG_ENABLED` | `false` | Enciende la lectura del `PAR-12` de la cohorte en T02 |
| `T02_COURSE_CONFIG_PATH` | `/course-cohorts/{courseCohortId}/configuration` | Ruta relativa a `T02_BASE_PATH` (asumida) |
| `T02_COURSE_CONFIG_SCOPE` | `course.parameters.read` | Scope del token |

Usa además `T02_BASE_PATH`, `T02_AUDIENCE`, los timeouts y los reintentos de la tabla anterior.

### Nombres en los exports (HU22, #254)

Con el flag apagado, que es el valor por defecto, los CSV muestran «Alumno N», «Usuario sin nombre» y «Curso sin nombre», y no se llama a nadie. Encendido, `DirectoryExportNameResolver` reemplaza a `NoOpExportNameResolver`:

- **Alumnos y autores de la auditoría de parámetros:** `POST /api/users/by-ids?organization_id=` de Usuarios, con el scope `users.directory.by-ids`, en lotes de hasta 200 ids. Es una ruta por organización: el token de cada llamada afirma la organización del export (`tokenForOrganization`), y un export sin organización no consulta. Solo se mandan UUID canónicos, así que un `alu-*` no sale. El nombre es `first_names` + `last_names`, y un usuario con `found: false` o sin nombre queda con la etiqueta neutra.
- **Cursos:** `GET /api/course/course-cohorts/{id}?organization_id=` de Cursos, con `course.cohorts.read`. Toma `course_base_name`. La organización sale de `reporting.course_organization`, el token la afirma, y un curso que no está registrado ahí no se consulta.
- **Fallas:** un export nunca falla por los nombres. Sin token, con un 4xx, un 5xx o un timeout, quedan las etiquetas neutras. Un 401 o 403, o una caída de Cursos, cortan las consultas siguientes. El POST de Usuarios no se reintenta; el GET de Cursos usa los reintentos de `app.integration.t02`. Los logs llevan el status y la cantidad, nunca un id ni un nombre.
- **Para encenderlo:** los dos scopes ya están en los `needs` de `tpi-integration.yml`, pero tienen que llegar al registro de la plataforma, en `organization_assert` de `users-service` y `course-service` (pedido en `tpi-system-compose#354`), y al grant del cliente en cada entorno. Además hace falta el secreto del cliente de servicio: con el flag en `true` y sin secreto, el arranque falla.

| Variable | Por defecto | Para qué |
|---|---|---|
| `REPORTING_EXPORT_NAMES_ENABLED` | `false` | Enciende la búsqueda de nombres |
| `EXPORT_NAMES_USERS_SCOPE` | `users.directory.by-ids` | Scope del token de Usuarios |
| `EXPORT_NAMES_USERS_BATCH_SIZE` | `200` | Ids por lote (1 a 200) |
| `EXPORT_NAMES_COHORT_SCOPE` | `course.cohorts.read` | Scope del token de Cursos |

Dónde viven Usuarios y Cursos, la audiencia de cada token y los timeouts son los bloques comunes: `app.integration.t01` (abajo) y `app.integration.t02`.

### Cliente común de Usuarios (T01)

Todos los clientes de reportes hacia Usuarios comparten `app.integration.t01`: el nombre de la organización en los PDF (`app.integration.t01-organization`) y los nombres de los exports (`app.integration.export-names`). Cada uso guarda solo su scope, su ruta y, en el de la organización, la caché. Es el mismo criterio que `app.integration.t02` para Cursos.

| Variable | Por defecto | Para qué |
|---|---|---|
| `T01_BASE_PATH` | `/api/users` | Base de Usuarios detrás del Gateway |
| `T01_AUDIENCE` | `users-service` | Audiencia del token de servicio |
| `T01_CONNECT_TIMEOUT_MS` / `T01_READ_TIMEOUT_MS` | `2000` / `3000` | Timeouts (los 3 s de la skill de llamadas entre servicios) |
| `T01_MAX_READ_ATTEMPTS` / `T01_RETRY_BACKOFF_MS` | `2` / `200` | Reintentos de un GET; un POST nunca se reintenta |

### Vidas actuales de cada alumno desde T08 (HU24, C3-03, V51)

El panel docente agrega a cada alumno `current_lives` (aditivo: `lives_exhausted` y `lives_config` no cambian). Es `null` cuando no hay dato, y el front sigue mostrando "veces agotadas". Puede superar `max_lives` del `PAR-12` (si se bajó el máximo, T08 conserva las vidas de más) y se muestra tal cual.

**`reserved_lives` no se expone.** T08 lo devuelve en `lives-availability`, pero los eventos `LIFE_*` no lo traen: quedaría en `null` después de cualquier movimiento, y en las siembras con horas de atraso. Mostrarlo sería engañoso. Si el panel necesita marcar un intento abierto, hay que pedirle a T08 un dato de reserva que se mantenga por evento.

Salen del read model `reporting.student_lives_balance` (V51, misma RLS por curso que el resto del panel; V43 a V45 son de PAR-27, SYS-07 y los formatos de export, V46 de las alertas manuales, V47 de las capacidades del catálogo de parámetros, V48 de los filtros de la exportación y V50 de PAR-16 y PAR-17 para T08). Se llena por dos caminos, como recomendó T08:

- **Eventos** (`INGESTION_T08_ENABLED=true`): `EconomyTransactionConsumer` proyecta `LIFE_CREDITED` y `LIFE_DEBITED` de `accounting.events` en la misma transacción en que guarda el evento crudo. Copia `current_lives` (el saldo **después** del movimiento; nunca suma deltas) y deduplica por `eventId`.
  - Un evento con `course_id` / `student_id` fuera de `[A-Za-z0-9_-]{1,64}` (o `course_id = ALL` en cualquier combinación de mayúsculas), sin `current_lives` entero JSON ≥ 0, sin `timestamp` o con `timestamp` más de 5 minutos en el futuro va al DLT **antes** de reservar su `eventId`. Ese evento inválido tampoco se guarda en crudo: `ingested_event` es único por `topic + event_id` y bloquearía al corregido, y el DLT conserva el registro original.
  - **Esos rechazos van a `accounting.events.DLT`, que es de T08.** El Backoffice no publica en `accounting.events`, así que reinyectar un evento corregido (con el mismo `eventId`, que queda libre) solo lo puede hacer T08. Cuando aparezcan, hay que avisarles con el `eventId` y el motivo: timestamp adelantado, id fuera de patrón o `current_lives` inválido.
  - El resto de los tipos de `accounting.events` se guarda crudo como antes.
- **Siembra por REST en segundo plano** (`REPORTING_T08_LIVES_ENABLED=true`): el panel lee los saldos guardados en una sola consulta, después de validar el acceso y con la transacción del reporte cerrada, y responde con eso. Los alumnos sin fila, o con una fila vencida, se entregan a una siembra **asíncrona**:
  - Corre en el bean `livesSeedTaskExecutor` (`ThreadPoolTaskExecutor` de Spring: 2 hilos daemon `lives-seed-*` y 20 trabajos en espera, constantes; los 2 hilos entran en la cuenta de `spring.datasource.hikari.maximum-pool-size`). Con la cola llena el trabajo se descarta con un `warn`; con el executor apagado, con un `info`. Hay un solo trabajo en vuelo por curso.
  - El panel no suma latencia ni retiene conexión mientras se llama a T08 (con Open Session In View el request conserva su conexión hasta terminar, por eso la llamada no puede ir en el hilo del request). Lo sembrado se ve en el próximo refresco del panel (cada 60 s).
  - El trabajo hereda el MDC del request del panel (`X-Request-Id` y `traceparent`) y **solo** la observación activa (no el `SecurityContext` del docente: la siembra actúa como servicio). La llamada a T08 lleva el mismo `X-Request-Id` y queda en la misma traza que el panel.
  - Cada trabajo pide `GET /api/accounting/courses/{courseId}/accounts/{studentId}/lives-availability` (variables de plantilla) para hasta `REPORTING_T08_LIVES_MAX_SEEDS` alumnos con ids válidos. Un id fuera del patrón se descarta sin pedirlo ni guardarlo. El orden es: primero los que no tienen fila, después las filas vencidas más viejas y al final los **sospechosos** del curso (ver abajo).
  - **Cuándo se vuelve a pedir:** `SEED` y `LOOKUP_FAILED` a las `REPORTING_T08_LIVES_RESEED_AFTER` (6 h); `NO_ACCOUNT` a los `REPORTING_T08_LIVES_NO_ACCOUNT_RETRY_AFTER` (10 min). Las filas `EVENT` nunca.
  - **404:** solo es `NO_ACCOUNT` si el cuerpo es el `ErrorApi` de T08 con `code = ACCOUNTING_ACCOUNT_NOT_FOUND` (o `ACCOUNTING_ACCOUNT_PROVISIONING`, la cuenta todavía se está creando). Cualquier otro 404 (`ROUTE_NOT_FOUND`, cuerpo vacío o que no es JSON, como el del Gateway) es falla de servicio.
  - **Fallas de un alumno** (400, 409, 422, o un 200 sin `current_lives` entero): se guarda `LOOKUP_FAILED` para ese alumno y el trabajo sigue con los demás. Si el alumno ya tenía un `SEED`, conserva sus vidas y solo se mueve el `as_of` (cuándo se lo vuelve a pedir).
  - **Fallas de servicio** (5xx, timeout o error de red, 403, 429, un 401 que sigue después de renovar el token una vez, otro 404, token no disponible; **solo el 401 renueva el token**). La regla final:
    - Si la falla es de la primera llamada que cuenta en el trabajo, o es la segunda seguida, T08 está caído: el trabajo se corta, ese curso no se vuelve a sembrar durante `REPORTING_T08_LIVES_FAILURE_BACKOFF` (5 min) con un solo `WARN` por ventana, y los alumnos que fallaron se suman (unión, no reemplazo) a los **sospechosos** del curso. Si eran dos seguidas, la primera no se guarda como `LOOKUP_FAILED`.
    - Una falla aislada después de una respuesta buena se guarda como `LOOKUP_FAILED` de ese alumno y el trabajo sigue.
    - Los sospechosos van al final de la cola. Si un sospechoso vuelve a fallar, se guarda como `LOOKUP_FAILED` y **no cuenta** ni como primera llamada ni como seguida: ya tuvo su segunda oportunidad. Una respuesta que no sea falla de servicio lo saca de los sospechosos.
    - Resultado: con uno, dos o tres alumnos malos, al cabo de unas pocas corridas (una pausa por alumno malo como mucho) todos tienen fila, los demás quedan sembrados, las filas vencidas se vuelven a pedir aunque haya malos, y un alumno malo solo no genera un `WARN` cada 5 minutos.
  - Los logs del cliente llevan solo el status o la clase de la excepción: nunca el cuerpo de T08 ni la URL con los ids.
- **Quién gana:** una siembra (`SEED`, `NO_ACCOUNT`, `LOOKUP_FAILED`) **nunca** pisa una fila `EVENT`, y entre ellas solo pisa datos más viejos. Un evento siempre pisa una fila que no sea `EVENT`, sin mirar `as_of`. Entre eventos gana el de `timestamp` mayor o igual (orden de la partición, key `studentId:courseId`). Solo las filas `EVENT` tienen `last_event_id` (CHECK de V51).
- **Escritura de una corrida:** las respuestas se validan antes de escribir (ids, vidas ≥ 0), así que una fila inválida se descarta y no revierte las demás.
- **Peor caso real:** un trabajo hace como máximo `REPORTING_T08_LIVES_MAX_SEEDS` llamadas secuenciales de hasta `T08_CONNECT_TIMEOUT_MS + T08_READ_TIMEOUT_MS` (2,5 s) cada una: unos 25 s si T08 responde lento pero bien, y uno o dos timeouts si se cae (primera llamada o dos seguidas). Como mucho 2 cursos a la vez y 20 en espera, todo fuera del request. Una cohorte de 30 alumnos necesita unos 3 refrescos para quedar sembrada.

| Variable | Por defecto | Para qué |
|---|---|---|
| `INGESTION_T08_ENABLED` | `false` (`true` en el perfil `prod` y en `.tpi/platform`) | Consume `accounting.events`; con él, los eventos de vidas mantienen el saldo |
| `REPORTING_T08_LIVES_ENABLED` | `false` | Siembra en segundo plano desde T08. Apagado, nunca se llama a T08 |
| `REPORTING_T08_LIVES_MAX_SEEDS` | `10` | Alumnos pedidos por trabajo |
| `REPORTING_T08_LIVES_RESEED_AFTER` | `6h` | Edad a la que se vuelve a pedir una fila `SEED` o `LOOKUP_FAILED`. Sin los eventos prendidos conviene bajarla |
| `REPORTING_T08_LIVES_NO_ACCOUNT_RETRY_AFTER` | `10m` | Edad a la que se vuelve a pedir una fila `NO_ACCOUNT` |
| `REPORTING_T08_LIVES_FAILURE_BACKOFF` | `5m` | Pausa de un curso cuando T08 se cae |
| `T08_LIVES_PATH` | `/courses/{courseId}/accounts/{studentId}/lives-availability` | Ruta relativa a `T08_BASE_PATH` (`/api/accounting`) |
| `T08_LIVES_SCOPE` | `accounting.account.read` | Scope del token (audience `T08_AUDIENCE`, `accounting-service`) |
| `T08_CONNECT_TIMEOUT_MS` / `T08_READ_TIMEOUT_MS` | `1000` / `1500` | Timeouts de cada llamada |
| `T08_MAX_READ_ATTEMPTS` / `T08_RETRY_BACKOFF_MS` | `1` / `200` | Un solo intento: el reintento es el próximo trabajo |

El scope `accounting.account.read` ya está en los `needs` de `tpi-integration.yml`; falta el PR al registro de `tpi-system-compose` para que Identidad emita el token (sin eso T08 responde 403: falla de servicio y el panel sale sin vidas). Con `REPORTING_T08_LIVES_ENABLED=true` y sin el secreto del cliente de servicio, el arranque falla. `INGESTION_T08_ENABLED` ya no hay que pasarlo: el perfil `prod` lo deja prendido sin variables (y `.tpi/platform/docker-compose.yml` también, con `${INGESTION_T08_ENABLED:-true}`), y se apaga con `INGESTION_T08_ENABLED=false` en el `.env`. **La siembra, en cambio, todavía no se puede encender desde los composes:** `REPORTING_T08_LIVES_ENABLED` (ni las demás `REPORTING_T08_LIVES_*` / `T08_*`) no está en el bloque `environment` de `.compose/docker-compose.yml` ni de `.tpi/platform/docker-compose.yml` (archivos compartidos). Hay que sumarlas ahí antes de prenderlas en un entorno.

**Desde dónde consume al prenderse:** los listeners no fijan `auto.offset.reset`, así que rige el default del cliente de Kafka, `latest`. Un grupo que nunca leyó `accounting.events` arranca en el final de la partición y **no** consume el backlog histórico: solo entran los eventos publicados después de que el contenedor se suscribe. Si el grupo ya tenía offset confirmado en ese topic (un deploy anterior con la ingesta prendida), retoma desde ahí. La regla de no-retroactividad es la misma que para los parámetros, y el saldo previo no se pierde: lo siembra el panel docente por REST (`REPORTING_T08_LIVES_ENABLED`) y un `EVENT` posterior pisa esa fila con el saldo que manda T08.

---

## 🚨 Alertas Internas Configurables (HU14, V23)

El sistema de alertas internas permite a los administradores supervisar métricas e indicadores de las cohortes y disparar advertencias automáticas ante desvíos fuera de rango (según lineamientos de D-08, sin publicación a Kafka).

### 🗄️ Modelo de Datos y Aislamiento RLS
- **`reporting.alert_threshold`**: Umbrales configurables con límites `min_value` y `max_value`. Soporta umbrales globales (`course_id IS NULL`) y específicos por cohorte (`course_id IS NOT NULL`). Cuenta con restricción única sobre `(indicator, COALESCE(course_id, '')) WHERE deleted_at IS NULL`.
- **`reporting.alert`**: Instancias de alertas activas (`ACTIVE`) y resueltas (`RESOLVED`). Tiene restricción única parcial sobre alertas activas `(threshold_id, COALESCE(course_id, '')) WHERE status = 'ACTIVE'`, evitando duplicación y carreras.
- **Fail-closed en PostgreSQL RLS**: La política RLS en `reporting.alert` y `reporting.alert_threshold` fuerza `app.current_course = 'ALL' OR course_id = app.current_course`. Un tenant vacío o no inicializado no puede acceder a filas globales ni de otros cursos. Las transacciones de escritura conservan las credenciales de la aplicación para registrar altas y modificaciones sin cambiar a rol de solo lectura.

### 📊 Indicadores Soportados (`AlertIndicator`)
1. `FAILURE_RATE`: Porcentaje de reprobación sobre desafíos evaluados en la cohorte.
2. `INACTIVITY_DAYS`: Máximo de días sin actividad del alumno más inactivo de la cohorte.
3. `HIGH_RISK_STUDENTS_RATE`: Porcentaje de estudiantes clasificados en riesgo alto dentro de la cohorte.
4. `DROPOUT_RATE`: Porcentaje de alumnos sin intentos ("nunca empezó") dentro de la cohorte.
5. `CSAT_SATISFACTION`: Porcentaje de satisfacción de encuestas CSAT para la cohorte.
6. `CSAT_DETRACTORS`: Porcentaje de detractores de encuestas CSAT para la cohorte.

### ⏱️ Evaluación Periódica Automática
- Se ejecuta mediante `@Scheduled` gobernado por la propiedad `app.reports.alert-evaluator-cron` (`ALERT_EVALUATOR_CRON`, por defecto `0 */15 * * * *`, cada 15 minutos).
- Evalúa los read models (`student_activity_summary`, `cohort_roster`, etc.) en transacciones independientes (`PROPAGATION_REQUIRES_NEW`), actualizando alertas existentes o creando nuevas si se exceden los límites, y resolviendo automáticamente alertas activas cuando los valores regresan al rango tolerable.

### 🌐 Endpoints REST (ADMIN, salvo donde se indica)
| Método | Endpoint | Descripción |
|---|---|---|
| `POST` | `/api/reports/alert-thresholds` | Crea un nuevo umbral configurable |
| `GET` | `/api/reports/alert-thresholds` | Lista umbrales configurados (filtro opcional `courseId`, excluye bajas lógicas) |
| `GET` | `/api/reports/alert-thresholds/{id}` | Obtiene detalle de un umbral específico |
| `PUT` | `/api/reports/alert-thresholds/{id}` | Modifica límites o estado (habilitado/deshabilitado) de un umbral |
| `DELETE` | `/api/reports/alert-thresholds/{id}` | Baja lógica: asigna `deleted_at` y resuelve alertas activas asociadas |
| `GET` | `/api/reports/alerts` | Consulta historial de alertas (filtros `status`, `courseId`). Rol `ADMIN` o `PROFESSOR`. **Deprecado**: sin paginar; usar `/api/reports/alerts/paged` |
| `GET` | `/api/reports/alerts/paged` | Reemplazo del anterior, paginado (`page`, `size` 1–100, filtros `status`, `courseId`). Rol `ADMIN` o `PROFESSOR`, mismo permiso `backoffice.alerts.read` |
| `GET` | `/api/reports/alerts/manual` | Lista las alertas manuales (filtro `courseId`). Rol `ADMIN` o `PROFESSOR`. Sin paginar a propósito: su historial administrativo está paginado en `/api/reports/alerts/manual/page` y ningún consumidor conocido necesita una versión paginada para docentes (ver `docs/backend/docs/05-endpoints.md`, «Listas sin paginar») |
| `POST` | `/api/reports/alerts/{id}/resolve` | Resuelve manualmente una alerta activa |
| `POST` | `/api/reports/alerts/evaluate` | Dispara evaluación síncrona manual de todos los umbrales |

---

## 📊 Proyector del read model y frescura de los reportes (#305, HU10)

El proyector (`ReadModelProjectionJob`) lee `reporting.ingested_event` y actualiza el read model de V19 (`student_activity_summary` y `cohort_roster`). Cada proyección guarda en `reporting.projection_checkpoint` (V26) hasta qué evento avanzó:

| Proyección | Lee | Escribe |
|---|---|---|
| `cohort-read-model` | T03 `CHALLENGE_COMPLETED` y `CHALLENGE_ABORTED` | Contadores y última actividad por alumno; si el padrón de T02 está apagado, también deriva `cohort_roster` (`source = T03_DERIVED`) |
| `cohort-roster` | T02 `ROSTER_UPDATED` (solo con `t02-roster-enabled`) | `cohort_roster` (`source = T02_SYNC`) |

Cada lote, sus contadores y su checkpoint se confirman en la misma transacción, así que un evento se cuenta una sola vez aunque una corrida falle a la mitad. Cuando las dos proyecciones se ponen al día se recalcula el riesgo de los alumnos que cambiaron, y cada `risk-refresh-ms` se recalcula el de todos los cursos (es lo único que pasa a un alumno inactivo a YELLOW o RED).

### Propiedades (`reporting.projection.*`)

| Propiedad | Por defecto | Para qué |
|---|---|---|
| `enabled` (`REPORTING_PROJECTION_ENABLED`) | `true` | Apaga el job programado |
| `fixed-delay-ms` (`REPORTING_PROJECTION_FIXED_DELAY_MS`) | `60000` | Pausa entre corridas. Validada en 5 minutos como máximo, para quedar siempre por debajo de PAR-23 (15 min) |
| `batch-size` / `max-batches-per-run` | `500` / `20` | Eventos por transacción y lotes por corrida |
| `safety-lag-ms` | `5000` | Los eventos recibidos en esta última ventana esperan a la próxima corrida (su consumidor puede seguir confirmando) |
| `max-consecutive-failures` | `3` | Fallos seguidos antes de pasar a un evento por vez; esa misma cantidad de fallos sobre un evento lo saltea y lo deja en el log (`skips ... eventId=...`) |
| `risk-refresh-ms` (`REPORTING_RISK_REFRESH_MS`) | `3600000` | Recálculo periódico del riesgo de todos los cursos |
| `t02-roster-enabled` (`REPORTING_PROJECTION_T02_ROSTER_ENABLED`) | `false` | Activa la proyección del padrón de T02 cuando cierre el contrato C3. Como tiene su propio checkpoint, al encenderla proyecta también las matrículas recibidas mientras estuvo apagada |

### Frescura de los reportes

- **`DataFreshnessProvider`**: para los reportes que leen la ingesta directo (por ejemplo, los KPIs de HU13). Mide cada fuente por su último evento ingerido contra PAR-23.
- **`ReadModelFreshnessProvider`**: para los reportes que leen el read model (panel docente, riesgo). Parte de la frescura de ingesta y además fecha cada fuente proyectada (T03, y T02 con el padrón encendido) por el evento más viejo que todavía no se proyectó. Si el proyector se atrasa más que PAR-23, está apagado o se trabó, el reporte figura desactualizado aunque la fuente siga publicando. Usar **`freshness()`**, sin parámetros: toma las fuentes que alimentan el read model (T03, y T02 solo con `t02-roster-enabled`). Pasar `T02` a mano mientras el padrón está apagado deja el reporte siempre desactualizado, porque T02 no alimenta el read model y figura `NO_EVENTS`.

### 🔁 Reproceso de read models (Replay HU10/HU11)

El proyector opera de forma **estrictamente incremental**: acumula contadores (`attempts += 1`, `passed += 1`) a medida que consume eventos `CHALLENGE_COMPLETED` y actualiza la última actividad con `CHALLENGE_ABORTED` (que no suma intentos), avanzando los checkpoints descriptos arriba (`cohort-read-model` y `cohort-roster`).

El proyector **no** almacena una bitácora granular de IDs de eventos en `reporting.student_activity_summary`. Por lo tanto, si se reinicia un checkpoint sin limpiar previamente el read model, los eventos reprocesados **duplicarán los contadores** (validado en `ReadModelProjectorReprocessingTest`).

#### Procedimiento operativo para replay completo:

1. **Detener el proyector en todas las instancias:** Establecer `reporting.projection.enabled=false` (`REPORTING_PROJECTION_ENABLED=false`) y reiniciar o detener las instancias de la aplicación para asegurar que ningún lote esté en ejecución concurrente.
2. **Ejecutar la limpieza y reseteo en una sola transacción:**
   Debido a que `student_activity_summary` y `cohort_roster` tienen RLS forzada (V20), un `DELETE` requiere establecer el contexto de todos los cursos (`app.current_course = 'ALL'`) para visualizar y purgar todas las filas (salvo conexión como superusuario). Se eliminan los resúmenes agregados, el roster derivado (`source = 'T03_DERIVED'`), y se devuelven los checkpoints a su posición inicial:

```sql
BEGIN;
-- Habilitar visibilidad de todos los cursos bajo RLS
SELECT set_config('app.current_course', 'ALL', true);

-- Limpiar resúmenes agregados y padrón derivado
DELETE FROM reporting.student_activity_summary;
DELETE FROM reporting.cohort_roster WHERE source = 'T03_DERIVED';

-- Reiniciar checkpoints de las proyecciones a su estado inicial de semilla (V26)
UPDATE reporting.projection_checkpoint
   SET last_received_at = TIMESTAMPTZ '1970-01-01 00:00:00+00',
       last_event_row_id = '00000000-0000-0000-0000-000000000000';
-- (Alternativamente, `DELETE FROM reporting.projection_checkpoint WHERE projector = 'cohort-read-model';` permite que el proyector arranque desde ProjectionCheckpoint.initial)
COMMIT;
```

3. **Reanudar la ejecución:** Reactivar `REPORTING_PROJECTION_ENABLED=true` e iniciar las instancias. El proyector procesará secuencialmente el histórico de eventos desde el principio sin duplicar registros.
4. **Impacto en alertas de riesgo:** Como el estado de riesgo vive en `student_activity_summary`, durante el reproceso las alertas se recalculan como primera evaluación de los alumnos y no se reemiten duplicados de eventos `STUDENT_AT_HIGH_RISK`.
5. **Eventos de Desafíos (T03) guardados antes de v8:** `ChallengeOutcomeParser` y `AttemptFactParser` leen los nombres de `contratos-kafka` v8 (`id_user`, `id_course`, `challenge_id`, `result.completed_at`, etc.). Las filas de `ingested_event` guardadas con los nombres viejos (`userId`, `courseId`, `completedAt`, `resultado`...) solo se proyectan si se define `ingestion.challenge.v8-cutover` (ISO-8601) con el instante en que el Motor empezó a publicar v8: los eventos con `occurred_at` anterior también se leen con los nombres viejos, que viven únicamente en `ChallengeField`. Sin la propiedad, esas filas se omiten (se registra un warning por cada una).

---

## 🌿 Flujo de ramas (GitFlow obligatorio)

```
feature/<algo> o fix/<algo>  (desde develop)
      │ PR con ≥1 review
      ▼
   develop   ← integración del sprint
      │ (release)
      ▼
release/* / hotfix/*  →  main
```

- Todo trabajo se realiza en ramas `feature/*` o `fix/*` que parten de `develop` y abren PR hacia `develop`.
- Commits bajo estándar de **Conventional Commits** (`feat:`, `fix:`, `chore:`, etc.), sin atribución de co-autoría AI.
- Prohibido el push directo a ramas protegidas.

---

## 🛡️ Controles de Calidad y Verificación

Antes de enviar un Pull Request o solicitar revisión:

```bash
# Correr tests unitarios
.\mvnw.cmd test

# Verificación completa (incluye PMD, Checkstyle y JaCoCo >= 90%)
.\mvnw.cmd verify

# Linter y análisis estático individual
.\mvnw.cmd pmd:check
.\mvnw.cmd checkstyle:check
```

---

## 🚀 Inicio rápido para nuevos desarrolladores

**Requisitos:**
- Docker Desktop
- Java 21
- Maven 3.9+ (o usar los wrappers `./mvnw` / `.\mvnw.cmd`)

**Primeros pasos:**

```bash
# 1. Clonar el repositorio
git clone <url-repo>
cd tpi-backoffice

# 2. Opción A – Desarrollo rápido (Postgres/Kafka en Docker, app en el IDE)
docker compose -f .compose/docker-compose.yml up -d postgres kafka
# Windows
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
# Linux / macOS
./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"

# 2. Opción B – Todo en Docker (App + PostgreSQL multi-esquema + Kafka KRaft)
mvn clean package -DskipTests
docker compose -f .compose/docker-compose.yml up -d --build
```

---

## 🐛 Troubleshooting

**Puerto 5432 ocupado (PostgreSQL local en el host):**

Si ya tenés un servicio de PostgreSQL corriendo en tu máquina física:

```bash
# Windows
netstat -ano | findstr :5432
taskkill /PID <PID> /F

# Linux / macOS
sudo lsof -ti:5432 | xargs kill -9
```
*Alternativa recomendada:* Configurar `POSTGRES_PORT=5433` en `.compose/.env` para mapear a otro puerto en el host sin cerrar tu base de datos local.

**Puerto 8080 ocupado (App):**

```bash
# Windows
netstat -ano | findstr :8080
taskkill /PID <PID> /F

# Linux / macOS
sudo lsof -ti:8080 | xargs kill -9
```
*Alternativa recomendada:* Configurar `BACKOFFICE_PORT=8081` en `.compose/.env`.

**Puerto 9092 o 9094 ocupado (Kafka):**

```bash
# Windows
netstat -ano | findstr :9092
# Linux / macOS
sudo lsof -ti:9092 | xargs kill -9
```

**Errores de conexión a PostgreSQL:**

```bash
# 1. Verificar estado y healthcheck de los contenedores
docker ps

# 2. Revisar logs del contenedor postgres
docker compose -f .compose/docker-compose.yml logs postgres

# 3. Probar conexión manual con psql dentro del contenedor
docker exec -it backoffice-postgres psql -U postgres -d backoffice_db
```

**`docker compose up --build` falla con `lstat /target: no such file or directory`:**

El `Dockerfile` no es multi-stage: no compila el proyecto, solo copia un jar ya existente (`COPY target/*.jar /app.jar`). Corré `mvn clean package -DskipTests` antes de `docker compose up --build` para que `target/*.jar` exista.

**La app arranca contra Postgres real pero falla con `Schema-validation: missing table [administration.<algo>]`:**

Significa que **Flyway nunca corrió** — no es un problema de la migración en sí. Confirmalo entrando al contenedor y chequeando si existe el historial:

```bash
docker exec backoffice-postgres psql -U postgres -d backoffice_db -c "SELECT version, description, success FROM administration.flyway_schema_history;"
```

Si la tabla ni existe, revisá que el `pom.xml` tenga la dependencia `org.springframework.boot:spring-boot-flyway` (Spring Boot 4 movió `FlywayAutoConfiguration` a ese módulo separado — solo con `flyway-core` + `flyway-database-postgresql` en el classpath, Flyway queda inactivo sin ningún error visible).

