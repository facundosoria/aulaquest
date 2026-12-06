# 🏛️ Backoffice (Tema 12) — Plataforma Gamificada de Programación

> **Trabajo Práctico Integrador (TPI 2026)**  
> **Cátedra:** Programación IV / Metodología de Sistemas II  
> **Institución:** Universidad Tecnológica Nacional — Facultad Regional Córdoba (UTN · FRC)  
> **Equipo:** Grupo 2W2-G06 · Tema 12 (Backoffice)  
> **Tecnologías:** `Java 21` · `Spring Boot 4.0.0` · `PostgreSQL Multi-Schema` · `Apache Kafka` · `Maven Mono-Módulo`

---

> [!TIP]
> ### 🌟 ¿Buscás la Guía Visual e Interactiva?
> El proyecto cuenta con un portal visual interactivo en HTML con diagramas de flujo, explorador de pantallas y arquitectura viva:  
> 👉 Abrí [`docs/guia-backoffice/index.html`](docs/guia-backoffice/index.html) en tu navegador o leé la [`Guía Funcional Completa`](docs/guia-backoffice/README.md).

---

## 🧭 Índice Rápido de Navegación

1. [¿Qué es el Backoffice? (Visión en una frase)](#1-qué-es-el-backoffice-visión-en-una-frase)
2. [Arquitectura del Sistema](#2-arquitectura-del-sistema)
3. [Mapa del Repositorio: «¿Dónde está cada cosa?»](#3-mapa-del-repositorio-dónde-está-cada-cosa)
4. [Los Dos Bounded Contexts (Esquemas de Base de Datos)](#4-los-dos-bounded-contexts-esquemas-de-base-de-datos)
5. [Patrones de Diseño y Decisiones Clave](#5-patrones-de-diseño-y-decisiones-clave)
6. [Contratos de Integración Cross-Team](#6-contratos-de-integración-cross-team)
7. [Cómo levantar el proyecto (Quickstart)](#7-cómo-levantar-el-proyecto-quickstart)
8. [Comandos de Calidad y Verificación](#8-comandos-de-calidad-y-verificación)
9. [Flujo de Trabajo y Convenciones Git](#9-flujo-de-trabajo-y-convenciones-git)

---

## 1. ¿Qué es el Backoffice? (Visión en una frase)

> **En una frase:** El Backoffice es el **centro de gobernanza, configuración global y observabilidad analítica** de la plataforma gamificada: configura las reglas del juego, gobierna la inteligencia artificial y consolida métricas de rendimiento y riesgo sin ser dueño operativo de alumnos ni cursos.

### Las 3 Grandes Responsabilidades:

```mermaid
flowchart LR
    subgraph BO["🏛️ Backoffice (Tema 12)"]
        A["⚙️ 1. Configurar"]
        B["🤖 2. Gobernar IA"]
        C["📊 3. Observar & Alertar"]
    end

    subgraph EXT["🌐 Plataforma & Otros Microservicios"]
        D["Demás Equipos (T01..T11)"]
        E["Motor LLM (T07)"]
        F["Cursos, Desafíos, Banco..."]
    end

    A -->|"Outbox + Kafka"| D
    B <-->|"REST M2M"| E
    F -->|"Ingesta de Eventos"| C

    style A fill:#e1f5fe,stroke:#0288d1,stroke-width:2px;
    style B fill:#f3e5f5,stroke:#7b1fa2,stroke-width:2px;
    style C fill:#e8f5e9,stroke:#388e3c,stroke-width:2px;
```

1. **Configurar (`administration`):** Administra los parámetros globales asignados al dominio Backoffice, según el alcance documentado en [`DEVELOPMENT.md`](DEVELOPMENT.md). Ante cualquier cambio, genera una versión inmutable y emite eventos transaccionales vía Kafka a los microservicios consumidores.
2. **Gobernar la IA (`administration` ⇄ T07):** Coordina la gestión de proveedores LLM, modelos evaluadores y calibración institucional frente al Golden Set. Las credenciales se envían a T07 como datos *write-only*; el contrato de T07 indica que se cifran en su propia base de datos con AES-256-GCM. La integración con Vault sigue como hoja de ruta diferida, no como funcionalidad vigente del Backoffice.
3. **Observar y Alertar (`reporting`):** Consume asíncronamente eventos de negocio de toda la plataforma (`challenges.events`, `courses.events`, `accounting.events`, etc.), proyecta modelos de lectura optimizados (*Read Models*), detecta alumnos en riesgo académico y expone reportes analíticos con seguridad por fila (**RLS**) para docentes y administradores.

> [!IMPORTANT]
> **Consumidor Puro y Desacople Absoluto:**  
> El Backoffice **NO** administra altas de usuarios (T01), ni inscripciones a cursos (T02), ni ejecuta código de desafíos (T03/T05), ni cobra monedas (T08). Los datos analíticos se obtienen **escuchando eventos de Kafka y persistiendo réplicas de lectura locales**, evitando acoplamientos síncronos y consultas directas a bases de datos ajenas.

---

## 2. Arquitectura del Sistema

```mermaid
flowchart TD
    subgraph CLIENTES["Canales de Usuario"]
        FE["Frontend Angular 22 (Zoneless + Signals)<br/>features/admin"]
    end

    subgraph GATEWAY_LAYER["Capa de Entrada & Seguridad"]
        GW["API Gateway (T01)<br/>Validación JWT + Inyección X-User-*"]
    end

    subgraph BACKOFFICE["Microservicio Backoffice (Tema 12)"]
        direction TB
        subgraph ADM["Bounded Context: administration"]
            CTRL_ADM["Controllers REST (Admin)"]
            SRV_ADM["Servicios de Parámetros & IA"]
            OUTBOX["Transactional Outbox Pattern"]
            DB_ADM[("Esquema PostgreSQL<br/>'administration'")]
        end

        subgraph REP["Bounded Context: reporting"]
            KAFKA_IN["Kafka Listeners (Multi-Topic)"]
            PROJ["Projectors & Ingesta Idempotente"]
            SRV_REP["Servicios Analíticos & Alertas"]
            CTRL_REP["Controllers REST (Docente / Admin)"]
            DB_REP[("Esquema PostgreSQL<br/>'reporting' (con RLS)")]
        end
    end

    subgraph ECOSYSTEM["Ecosistema de Microservicios TPI"]
        KAFKA["Bus Apache Kafka"]
        T01["T01 Usuarios"]
        T02["T02 Cursos"]
        T03["T03 Desafíos"]
        T07["T07 Motor LLM"]
        T08["T08 Banco"]
        T10["T10 Roadmap y Progreso"]
        T11["T11 Notificaciones"]
    end

    FE -->|"HTTP REST (/api/...)"| GW
    GW -->|"Proxy con Headers de Identidad"| CTRL_ADM
    GW -->|"Proxy con Headers de Identidad"| CTRL_REP

    CTRL_ADM --> SRV_ADM
    SRV_ADM --> DB_ADM
    SRV_ADM --> OUTBOX
    OUTBOX -->|"Publica administration.events"| KAFKA

    KAFKA -->|"challenges, courses, accounting, llm"| KAFKA_IN
    KAFKA_IN --> PROJ
    PROJ --> DB_REP
    CTRL_REP --> SRV_REP
    SRV_REP --> DB_REP

    SRV_ADM <-->|"REST M2M (X-Delegated-User)"| T07
    KAFKA -.-> T02 & T03 & T08 & T10 & T11
```

---

## 3. Mapa del Repositorio: «¿Dónde está cada cosa?»

La siguiente tabla interactiva te permite ubicar rápidamente cualquier componente dentro de la base de código:

| Carpeta / Archivo | Bounded Context | Propósito y Contenido |
| :--- | :---: | :--- |
| [`src/main/java/.../administration/`](src/main/java/ar/edu/utn/frc/tup/p4/administration/) | `administration` | **Gobernanza y Parámetros**: controladores, lógica de negocio, validadores dinámicos de parámetros (`ParameterValidationService`), versionado histórico y catálogo. |
| [`src/main/java/.../administration/services/llm/`](src/main/java/ar/edu/utn/frc/tup/p4/administration/services/llm/) | `administration` | **Clientes de IA (T07)**: integración M2M con `llm-service`, factoría de clientes HTTP (`T07RestClientFactory`), gestión de credenciales seguras y calibración. |
| [`src/main/java/.../reporting/`](src/main/java/ar/edu/utn/frc/tup/p4/reporting/) | `reporting` | **Analítica y Observabilidad**: controladores de reportes, cálculo de indicadores de retención/riesgo pedagógico, gestión de alertas y CSAT. |
| [`src/main/java/.../reporting/consumers/`](src/main/java/ar/edu/utn/frc/tup/p4/reporting/consumers/) | `reporting` | **Consumidores Kafka**: listeners de `challenges.events`, `courses.events`, `accounting.events`, `llm.events` y `roadmap.events`. |
| [`src/main/java/.../common/`](src/main/java/ar/edu/utn/frc/tup/p4/common/) | Transversal | DTOs compartidos de error (`ErrorApi`), utilitarios de conversión y componentes comunes. |
| [`src/main/java/.../configs/`](src/main/java/ar/edu/utn/frc/tup/p4/configs/) | Transversal | Configuraciones de Spring: seguridad (`SecurityConfig`), Kafka (`KafkaConsumerConfig`), Swagger/OpenAPI y serializadores Jackson. |
| [`src/main/resources/db/migration/`](src/main/resources/db/migration/) | Infra / BD | **Scripts Flyway**: migraciones SQL versionadas (`V1__...`) para la creación y evolución de los esquemas `administration` y `reporting`. |
| [`src/test/`](src/test/) | Testing | Tests unitarios, de integración con **Testcontainers** (PostgreSQL y Kafka) y bases WireMock para simular dependencias externas. |
| [`docs/Contracts/`](docs/Contracts/) | Contratos | **Registro de Contratos Cross-Team**: solicitudes, respuestas oficiales y firmas técnicas con los demás equipos (`CONTRATOS.md`). |
| [`docs/guia-backoffice/`](docs/guia-backoffice/) | Guías | **Portal interactivo y guía funcional**: contiene el `index.html` visual y el `README.md` explicativo pantalla por pantalla. |
| [`DEVELOPMENT.md`](DEVELOPMENT.md) | Dev / Ops | Guía técnica para levantar `dev` con PostgreSQL local o `prod` con PostgreSQL y Kafka, configurar variables de entorno y resolver problemas. |
| [`COMMANDS.md`](COMMANDS.md) | Calidad | Comandos para ejecutar tests, el quality gate y generar reportes HTML de diagnóstico de calidad. |

---

## 4. Los Dos Bounded Contexts (Esquemas de Base de Datos)

El microservicio utiliza **una única conexión a base de datos (PostgreSQL)** pero separa estrictamente sus dominios mediante **dos esquemas lógicos**:

```
                       PostgreSQL: 'backoffice_db'
                     ┌─────────────────────────────┐
                     │                             │
    ┌────────────────┴──────────────┐   ┌──────────┴──────────────────┐
    │  Esquema 'administration'     │   │  Esquema 'reporting'        │
    │  - global_parameter           │   │  - source_contract          │
    │  - global_parameter_history   │   │  - ingested_event           │
    │  - parameter_definition       │   │  - processed_event          │
    │  - system_setting             │   │  - cohort_roster            │
    │  - outbox_message             │   │  - student_activity_summary │
    │  - idempotency_key            │   │  - student_challenge_outcome│
    │  - git_integration            │   │  - report_template          │
    │                               │   │  - survey_summary, alert     │
    └───────────────────────────────┘   └─────────────────────────────┘
```

*Se muestran ejemplos de tablas creadas por las migraciones Flyway; no es un inventario exhaustivo.*

* **`administration`:**  
  Datos maestros de alta consistencia transaccional. Es la fuente de la verdad de los parámetros del juego. Escribe en la tabla `outbox_message` para notificar al resto del sistema.
* **`reporting`:**  
  Datos derivados y analíticos de alta velocidad de lectura. Es alimentado exclusivamente por los *consumers* de Kafka. Cuenta con políticas de **Row-Level Security (RLS)** en PostgreSQL para garantizar que un docente jamás acceda a métricas de cohortes que no le pertenecen.

---

## 5. Patrones de Diseño y Decisiones Clave

### 🔁 Transactional Outbox Pattern (Garantía At-Least-Once)
Para evitar inconsistencias entre la base de datos y el broker de Kafka, los cambios de parámetros **no publican directo a Kafka en la transacción HTTP**. En su lugar:
1. El cambio de parámetro y el evento correspondiente se guardan **en la misma transacción SQL** en `outbox_message`.
2. Un proceso programado (*Outbox Poller*) lee los mensajes pendientes, los emite a Kafka y marca el mensaje como enviado.
3. Si Kafka se cae, ningún evento se pierde.

### 🛡️ Ingesta Idempotente
Cada evento recibido en `reporting` se registra en `processed_event`, cuya restricción única `(consumer, event_id)` evita procesar dos veces el mismo evento para el mismo consumidor. También se guardan `aggregate_key` y `event_version` para descartar versiones obsoletas cuando corresponde.

### 🔒 Autorización Basada en Headers Confiables (Anti-Spoofing)
El microservicio **no valida contraseñas ni firma tokens directamente**; esa responsabilidad recae en el API Gateway (T01). El Backoffice confía en las cabeceras canónicas inyectadas por el Gateway:
* `X-Principal-Type: user` | `service`
* `X-User-Id: <UUID>`
* `X-User-Roles: ADMIN,PROFESOR,ALUMNO`
* `@PreAuthorize` a nivel método en los controladores de Spring Security.

---

## 6. Contratos de Integración Cross-Team

El Backoffice coordina interfaces con los equipos de la plataforma listados abajo. La fuente única de verdad del estado de cada contrato vive en [`docs/Contracts/CONTRATOS.md`](docs/Contracts/CONTRATOS.md):

| Tema | Nombre | Tipo de Integración | Estado | Documento de Referencia |
| :---: | :--- | :--- | :---: | :--- |
| **T01** | Usuarios e Identidad | HTTP (Roles, Auditoría) + Gateway | ✅ **CERRADO** | [`CONTRATOS_T01_SOLICITUD.md`](docs/Contracts/CONTRATOS_T01_SOLICITUD.md) |
| **T02** | Cursos y Matrícula | Kafka (`courses.events`) + HTTP Pertenencia | 🟡 **ACUERDO** | [`CONTRATOS_T02_SOLICITUD.md`](docs/Contracts/CONTRATOS_T02_SOLICITUD.md) |
| **T03** | Motor de Desafíos | Kafka (`challenges.events`) + Reglas XP | 🟡 **ACUERDO** | [`CONTRATOS_T03_RESPUESTA.md`](docs/Contracts/CONTRATOS_T03_RESPUESTA.md) |
| **T05** | Desafíos Prácticos | Kafka (`challenges.events`) | 🟡 **SOLICITUD** | [`CONTRATOS_T05_SOLICITUD.md`](docs/Contracts/CONTRATOS_T05_SOLICITUD.md) |
| **T07** | Motor LLM (IA) | HTTP: administración M2M desde Backoffice; consumos y presupuesto desde Frontend vía Gateway | ✅ **CERRADO (HTTP); E2E PENDIENTE** | [`CONTRATOS_T07_RESPUESTA.md`](docs/Contracts/CONTRATOS_T07_RESPUESTA.md) · [preparación de pruebas E2E (#223)](https://github.com/2026-P4-BE/tpi-llm/pull/223) |
| **T08** | Banco y Monedas | Kafka (`accounting.events`) + Vidas | ✅ **CERRADO** | [`CONTRATOS_T08_RESPUESTA.md`](docs/Contracts/CONTRATOS_T08_RESPUESTA.md) |
| **T10** | Roadmap y Progreso | Kafka (`roadmap.events`) | 🟡 **EN CURSO** | [`CONTRATOS_T10_SOLICITUD.md`](docs/Contracts/CONTRATOS_T10_SOLICITUD.md) |
| **T11** | Notificaciones | Kafka (`notifications.events`) + Avisos | ✅ **CERRADO** | [`CONTRATOS_T11_RESPUESTA.md`](docs/Contracts/CONTRATOS_T11_RESPUESTA.md) |

---

## 7. Cómo levantar el proyecto (Quickstart)

> Para una guía completa paso a paso con configuración de puertos, bases de datos y solución de problemas, revisá [`DEVELOPMENT.md`](DEVELOPMENT.md).

### Opción A: Modo Rápido / Desarrollo Local (`dev` — PostgreSQL local)
Requiere PostgreSQL local; Kafka solo es necesario para ejercitar los consumers y el Outbox. H2 se usa durante `mvn test` / `mvn verify`, no como perfil de ejecución de la aplicación:

```bash
./mvnw spring-boot:run "-Dspring-boot.run.profiles=dev"
```

* **Swagger UI:** [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)
* **Health Check:** [http://localhost:8081/actuator/health](http://localhost:8081/actuator/health) (`MANAGEMENT_PORT`, por defecto `8081`)

### Opción B: Modo Producción / Integrado (`prod` — PostgreSQL + Kafka)
Requiere PostgreSQL y Apache Kafka activos vía variables de entorno. El perfil no está hardcodeado en `application.properties`; se selecciona desde el entorno (por ejemplo, `SPRING_PROFILES_ACTIVE=prod`). Son obligatorias `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `GATEWAY_URL`, `EUREKA_URL` (salvo `EUREKA_CLIENT_ENABLED=false`) y `GATEWAY_SHARED_SECRET` (debe existir; puede estar vacío). Consultá la [lista y el detalle de perfiles](DEVELOPMENT.md#perfiles-dev-y-prod).

```bash
./mvnw spring-boot:run "-Dspring-boot.run.profiles=prod"
```

---

## 8. Comandos de Calidad y Verificación

Antes de enviar cualquier Pull Request, se debe validar que el código cumpla con los estándares de la cátedra:

#### ▶️ Quality gate recomendado antes de enviar un PR
```bash
./mvnw clean verify
```

Este comando ejecuta las verificaciones asociadas al ciclo Maven del proyecto. Para generar reportes HTML de diagnóstico de Checkstyle, PMD y CPD (no sustituyen al quality gate), consultá [`COMMANDS.md`](COMMANDS.md).

---

## 9. Flujo de Trabajo y Convenciones Git

### Flujo de ramas (obligatorio)

```text
feature/<algo> o fix/<algo>  (desde develop)
      │ PR con ≥1 review
      ▼
   develop   ← se integra el trabajo del sprint
      │ (release)
      ▼
release/* / hotfix/*  →  main
```

* **Branching Model:**  
  `feature/<nombre>` o `fix/<nombre>` siempre creadas a partir de `develop`.
* **Convención de Commits:**  
  Estricto cumplimiento de **Conventional Commits**:
  * `feat(...)`: Nueva funcionalidad.
  * `fix(...)`: Corrección de un defecto.
  * `docs(...)`: Cambios exclusivos en documentación o contratos.
  * `test(...)`: Incorporación o refactor de pruebas.
  * `refactor(...)`: Cambios en código sin alterar comportamiento.
* **Integridad de Commits:**  
  Prohibido incluir líneas de coautoría (`Co-Authored-By`) o firmas de IA.

---

### 👥 Equipo Responsable — UTN FRC (2W2-G06)
* **Tema 12:** Backoffice, Analítica y Gobernanza.
* **Integrantes:** 10 desarrolladores con división funcional de responsabilidades (Backend, Frontend, Testing, Review y Documentación).
