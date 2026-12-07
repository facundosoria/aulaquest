# AulaQuest

Plataforma educativa gamificada: cursos, desafíos prácticos y teóricos, tutor con IA, evaluación automática, mercado de ítems, moderación de chat y más. Es el trabajo integrador de Programación IV de la Tecnicatura Universitaria en Programación (UTN FRC), hecho por varios equipos: **un microservicio por equipo**, más una aplicación web compartida.

> **Trabajo académico de varios equipos, publicado con permiso y sin licencia de uso.** Leé [AVISO-ACADEMICO.md](AVISO-ACADEMICO.md). Los créditos están en [CREDITOS.md](CREDITOS.md) y el commit exacto de cada carpeta en [MANIFEST.md](MANIFEST.md).

## Capturas

Todo con datos de demo.

### Generador de evaluaciones

El docente elige el material, pide las preguntas y revisa el borrador antes de sumarlo al banco. Capturado con la web de la plataforma contra `llm-service` en local, con el proveedor de IA simulado (por eso las opciones de respuesta son palabras sueltas) y el resto de los servicios simulados.

![Generador de evaluaciones: pedido y revisión](docs/media/generador.gif)

| Pedido | Revisión |
|---|---|
| ![Elección del material](docs/media/generador-pedido.png) | ![Borrador para revisar](docs/media/generador-revision.png) |

### Evaluador

![Corrección de un desafío con criterios y uso de la IA](docs/media/evaluador-correccion.gif)

![Detalle de un criterio corregido con IA](docs/media/evaluador-criterio.png)

| Calibración del evaluador (datos simulados) | Demo local del evaluador (proveedor simulado) |
|---|---|
| ![Calibración del evaluador](docs/media/evaluador-calibracion.png) | ![Demo del evaluador](docs/media/evaluador-demo.png) |

### Asistente de IA y tutor

El asistente de IA dentro del editor del desafío práctico:

![Asistente de IA proponiendo un cambio en el editor](docs/media/asistente-ia-editor.gif)

El tutor socrático, en la demo local de `llm-service` (proveedor simulado):

![Demo del tutor socrático](docs/media/tutor-demo.png)

## Arquitectura

![Arquitectura de AulaQuest](docs/media/aulaquest.png)

## Mapa de módulos

| Carpeta | Módulo | Equipo |
|---|---|---|
| `services/llm-service` | **IA: AI Gateway, evaluador, tutor con RAG, moderación** | **Servicio de LLM / Inteligencia Artificial** |
| `services/users` | Cuentas, ingreso, roles y permisos | Identidad |
| `services/api-gateway` | Puerta de entrada: valida el token y rutea | Identidad y Gateway |
| `libs/authz-starter` | Librería de permisos que usan los servicios Java (sacada del servicio de Identidad) | Identidad |
| `services/course` | Cursos, cohortes, matrícula, material | Cursos |
| `services/engine-challenge` | Motor de desafíos: versiones, intentos, correcciones, recompensas | Motor de desafíos |
| `services/theoretical-challenge` | Desafíos teóricos: banco de preguntas, cuestionarios | Desafíos teóricos |
| `services/practical-challenge` | Desafíos prácticos | Desafíos prácticos |
| `clients/practical-challenge-desktop` | Cliente de escritorio del desafío práctico | equipo a confirmar |
| `services/sandbox` | Ejecuta y corrige el código del alumno en contenedores aislados | Sandbox de ejecución |
| `services/accounting` | Monedas, vidas, inventario del alumno | Contabilidad |
| `services/market` | Mercado de ítems y créditos | Mercado |
| `services/roadmap` | Hoja de ruta del alumno | Hoja de ruta |
| `services/notifications` | Notificaciones, chat y el bus de eventos (Kafka) | Notificaciones y chat |
| `services/community` | Comunidad, foros y moderación | equipo a confirmar |
| `services/backoffice` | Parámetros y administración | Backoffice |
| `platform` | Compose de toda la plataforma y registro de servicios | equipo a confirmar |
| `frontend/app` | La aplicación web (Angular), un solo proyecto compartido por todos los equipos | Todos los equipos |
| `frontend/ui-kit` | Librería visual `@2026-p4-fe/ui` | equipo a confirmar |

## El servicio de IA (`services/llm-service`)

Es el módulo del equipo de **Servicio de LLM / Inteligencia Artificial**, y lo que más se muestra acá:

- **AI Gateway** con proveedores intercambiables (compatibles con OpenAI, Anthropic, Gemini, modelos ONNX locales, cuenta de ChatGPT y uno simulado para desarrollo), con failover, presupuesto, cuotas y claves por organización, docente, curso y alumno.
- **Evaluador automático** con rúbricas, golden set y calibración.
- **Generador de evaluaciones** con revisión del docente.
- **Tutor socrático** con guardarraíles y **RAG** sobre pgvector.
- **Moderación del chat** hecha por IA y manuales de ayuda.
- Contratos propios: OpenAPI y AsyncAPI en `services/llm-service/docs/contracts/`.
- Las pantallas de IA del front (modelos, proveedores, consumo, calibración, créditos, cuaderno del alumno, claves, manuales de ayuda) las hizo este mismo equipo.

**Stack:** Java 21 y Spring Boot (arquitectura hexagonal), PostgreSQL con pgvector, Kafka, Vault para las claves de los proveedores, almacenamiento compatible con S3, Angular en el front, Docker y Docker Compose, Nginx, Prometheus y Tailscale.

## Mi rol

- **Tech lead del servicio de IA** (`llm-service`): definí junto al equipo la arquitectura y los contratos, integré y revisé el trabajo de los compañeros y me ocupé de las versiones del servicio.
- **Generador de evaluaciones:** lo diseñé e implementé dentro del servicio de IA.
- **Infraestructura y despliegues de todo el proyecto:** producción en servidores propios conectados con una red mesh de Tailscale, despliegue con Docker Compose y métricas en Prometheus. Eran dos servidores propios para repartir la carga, unidos por la red mesh de Tailscale; los usuarios entraban por un dominio público a Nginx; el despliegue usa imágenes con etiqueta fija, verificación posterior y vuelta atrás.
- **Apoyo a los otros equipos:** acordé contratos de API y de eventos para integrar sus servicios con el de IA, ayudé con la integración entre servicios, revisé código de otros equipos y los acompañé en los despliegues.

El compose de la plataforma (`platform/`) lo escribió otro equipo; ver los créditos.

## Cómo levantarlo

**Lo que sí se puede levantar:** `llm-service`, solo, con datos de demo y un proveedor de IA simulado (sin claves).

```sh
cd services/llm-service
scripts/up.sh local tutor-demo      # demo del tutor en http://localhost:8090
```

Estado verificado (con el proveedor simulado, sin claves): el servicio arranca (base, Kafka, Vault, Garage), aplica las migraciones y queda healthy. En `tutor-demo`, un pedido real al tutor (`POST /api/llm/tutor/interactions`) responde 200 con la respuesta del tutor; en `evaluador-demo`, un intento cerrado produce su puntaje; en `generador-demo`, una solicitud de preguntas termina lista. Las demos traen su propio simulador de Cursos (`courses-mock`), que también entrega un token de servicio de mentira. Las demos de consumo y de RAG, el failover y la moderación no se probaron en este repo.

La primera vez crea `.env` a partir de `.env.demo` (valores de demo generados para este repo, no reales; las demos HTML usan el mismo identificador de organización, así que conviene no cambiarlo) y construye la imagen: compila los módulos Maven y la librería `libs/authz-starter` dentro de Docker, así que tarda. Necesita Docker (con Compose 2.17 o más nuevo) y entre 3 y 5 GB libres. Otras demos: `evaluador-demo`, `generador-demo`, `consumo-ia-demo`, `rag-demo`, `moderacion` (puertos 8091 a 8094 y 8080).

**Lo que no está preparado:** la plataforma completa. Se incluye como código y documentación, pero no está preparada para levantarse desde cero: el compose del sistema espera imágenes de contenedor privadas de la organización original, y el orden de arranque, las redes y los datos iniciales no se verificaron desde estas fuentes. Tampoco hay respuestas reales de un modelo ni embeddings reales sin claves propias. El front (`frontend/app`) usa la librería visual local (`frontend/ui-kit`): hay que construirla primero (`npm run build` en `frontend/ui-kit`) y recién después instalar el front (ver `frontend/app/README.md`); esto no se probó en este repo.

## Qué se sacó

Claves y contraseñas reales, la plantilla de equipos y el Vault del servidor (`platform/team`, `platform/vault`), nombres y direcciones de servidores y de la red privada (reemplazados por marcadores `*.invalid` y `192.0.2.x`), mails institucionales, legajos y nombres de personas, material de la cátedra (PRD, normativa, consignas, presentaciones), reglas y archivos de trabajo con agentes, documentos de gestión (sprints, historias, planificación), binarios y reportes subidos por error, flujos de CI que apuntan a registros privados y el historial de git (este repo tiene un solo commit).

## Aviso y créditos

- [AVISO-ACADEMICO.md](AVISO-ACADEMICO.md): qué es este repo y cómo pedir que algo se retire.
- [CREDITOS.md](CREDITOS.md): equipos por módulo.
- [MANIFEST.md](MANIFEST.md): repo, rama y commit de origen de cada carpeta.
