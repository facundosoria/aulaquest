# AulaQuest

Plataforma educativa gamificada: cursos, desafíos prácticos y teóricos, tutor con IA, evaluación automática, mercado de ítems, moderación de chat y más. Es el trabajo integrador de Programación IV de la Tecnicatura Universitaria en Programación (UTN FRC), hecho por varios equipos: **un microservicio por equipo**, más una aplicación web compartida.

> **Trabajo académico de varios equipos, publicado con permiso y sin licencia de uso.** Leé [AVISO-ACADEMICO.md](AVISO-ACADEMICO.md). Los créditos están en [CREDITOS.md](CREDITOS.md) y el commit exacto de cada carpeta en [MANIFEST.md](MANIFEST.md).

**En esta página:** [Mi rol](#mi-rol) · [El servicio de IA](#el-servicio-de-ia-servicesllm-service) · [Cómo funciona el AI Gateway](#cómo-funciona-el-ai-gateway) · [Las funciones en imágenes](#las-funciones-en-imágenes) · [Arquitectura](#arquitectura) · [Cómo levantarlo](#cómo-levantarlo)

## Mi rol

- **Tech lead del servicio de IA** (`llm-service`): definí junto al equipo la arquitectura y los contratos, integré y revisé el trabajo de los compañeros y me ocupé de las versiones del servicio.
- **Generador de evaluaciones:** lo diseñé e implementé dentro del servicio de IA.
- **Infraestructura y despliegues de todo el proyecto:** producción en servidores propios conectados con una red mesh de Tailscale, despliegue con Docker Compose y métricas en Prometheus. Eran dos servidores propios para repartir la carga, unidos por la red mesh de Tailscale; los usuarios entraban por un dominio público a Nginx; el despliegue usa imágenes con etiqueta fija, verificación posterior y vuelta atrás.
- **Apoyo a los otros equipos:** acordé contratos de API y de eventos para integrar sus servicios con el de IA, ayudé con la integración entre servicios, revisé código de otros equipos y los acompañé en los despliegues.

El compose de la plataforma (`platform/`) lo escribió otro equipo; ver los créditos.

## El servicio de IA (`services/llm-service`)

Es el módulo del equipo de **Servicio de LLM / Inteligencia Artificial**, y lo que más se muestra acá:

Todas las funciones de IA de la plataforma pasan por este servicio. Los otros módulos no llaman a los modelos directamente: le piden a `llm-service` que corrija, guíe, genere o modere.

**Para el alumno**

- **Tutor socrático:** guía al alumno durante el desafío sin darle la solución, con guardarraíles contra pedidos de la respuesta y contra inyección de instrucciones. Se apoya en el material del curso con **RAG** (ingesta desde Cursos, búsqueda con citas, versiones del material y reindexado), sobre PostgreSQL con pgvector.
- **Cuaderno del alumno:** el alumno suma sus propias fuentes (archivos, PDF, links, videos y notas) y conversa con ellas y con el material del curso. El agente del cuaderno arma resúmenes que citan de qué fuente sale cada cosa. El docente fija los límites de su curso (tamaño y cantidad de fuentes, interacciones por período) dentro de los topes de la institución.
- **Agente del curso:** cada alumno conversa con él en un chat 1 a 1 y responde con citas al material del curso, con cuota diaria y moderación de lo que contesta. Durante el proyecto también respondía cuando lo mencionaban en el canal del curso y en los foros, con protección contra bucles entre agentes; en la versión final esa parte quedó apagada (el código sigue en el servicio, detrás de una opción de configuración).
- **Asistente de IA en el editor** del desafío práctico: propone cambios sobre el código del alumno.
- **Claves propias:** el alumno puede usar su propia clave de un proveedor, o su cuenta de ChatGPT, si el curso lo permite.
- **Manuales de ayuda** con capturas por paso y un chat que responde sobre ellos.

**Para el docente**

- **Evaluador automático** de los desafíos prácticos: corrige con la rúbrica calibrada al cerrarse el intento (evento de Kafka) y publica el puntaje; si el proveedor no responde, difiere y reintenta sin bloquear al alumno. Tiene apelación y revisión del docente.
- **Corrector de preguntas abiertas** de los desafíos teóricos.
- **Golden set, rúbricas y calibración:** rúbricas versionadas por curso y por desafío, calibración contra la corrección humana y corridas en paralelo (*shadow*) antes de activar un evaluador nuevo.
- **Generador de evaluaciones:** arma borradores de preguntas a partir del material; el docente los edita, regenera, descarta o aprueba.
- **Copiloto de autoría:** propone los archivos de un desafío práctico para que el docente los revise.

**Para la plataforma**

- **Moderación del chat** en línea, con políticas versionadas, degradación controlada y re-moderación.
- **AI Gateway:** la única puerta a los modelos. Está explicado en [Cómo funciona el AI Gateway](#cómo-funciona-el-ai-gateway).
- **Economía de la IA:** créditos de IA, presupuesto y cuotas, y registro del consumo y el costo de cada llamada.
- **Cursos con y sin IA:** un curso sin IA no dispara ninguna llamada a un modelo.
- Contratos propios: OpenAPI y AsyncAPI en `services/llm-service/docs/contracts/`.

Las pantallas de IA del front las hizo este mismo equipo: modelos, proveedores, consumo, calibración, créditos, cuaderno del alumno, chat con el agente, claves y manuales de ayuda.

**Stack:** Java 21 y Spring Boot (arquitectura hexagonal), PostgreSQL con pgvector, Kafka, Vault para las claves de los proveedores, almacenamiento compatible con S3, Angular en el front, Docker y Docker Compose, Nginx, Prometheus y Tailscale.

## Cómo funciona el AI Gateway

Ningún módulo de la plataforma llama a un modelo por su cuenta. Le piden algo a `llm-service` (corregir, guiar, generar, moderar) y el gateway resuelve qué modelo usar, con qué clave, cuánto cuesta y qué hacer si el proveedor no responde.

### Un modelo por función

Cada función de IA tiene su propio modelo. La organización define el de cada una y un curso puede reemplazarlo por el suyo; si el curso no eligió nada, vale el de la organización.

| Función | Qué hace | Regla propia |
|---|---|---|
| Tutor | Guía al alumno sin darle la solución | Un modelo principal y hasta dos de respaldo |
| Clasificador del tutor | Revisa el mensaje antes de que llegue al tutor | *Circuit breaker* propio: si falla, no deja sin tutor al alumno |
| Asistente del cuaderno y agente del curso | Responde con citas al material | Sin modelo asignado queda apagado |
| Agente de código | Asistente del editor del alumno | Es la única función que le pasa herramientas al modelo (*tool calling*); hasta dos respaldos |
| Evaluador del trabajo con el tutor | Pone la nota según la rúbrica al cerrarse el intento | Un modelo nuevo tiene que pasar la calibración antes de activarse |
| Segundo evaluador y árbitro | Otro modelo corrige el mismo intento sin ver al primero; el árbitro decide donde difieren | Modelo y presupuesto propios |
| Evaluador práctico | Corrige los desafíos prácticos | Modelo propio, aparte del evaluador del tutor |
| Evaluador teórico | Corrige las preguntas abiertas | Sin modelo propio usa el del evaluador |
| Generador de teóricos | Arma borradores de preguntas con el material | Se configura solo para toda la organización |
| Generador de prácticos | Propone los archivos de un desafío | El docente revisa antes de usarlos |
| Copiloto de calibración | Propone cambios a la calibración del curso | Sin respaldos |
| Búsqueda en el material | Convierte los documentos en vectores para el RAG | Cambiar de modelo obliga a reindexar |
| Moderación del chat | En vivo, con una cola para volver a moderar lo pendiente | Es de toda la plataforma; un curso no la reemplaza |

Cada función se puede dejar en uno de tres modos: con la configuración de la organización, solo con la clave del docente, o apagada. Cada una tiene además su propio presupuesto, así que agotar el de una no deja sin IA a las otras.

![Asignar el modelo del tutor y sumar un respaldo](docs/media/ia-modelos.gif)

![Modelo principal y respaldo de una función](docs/media/ia-modelos-failover.png)

### Proveedores intercambiables

Cada proveedor es un módulo aparte que cumple una misma interfaz (`provider-spi`): compatibles con OpenAI (así entran Groq, OpenRouter, Mistral y otros), Anthropic, Gemini, cuenta de ChatGPT, modelos ONNX que corren dentro del servicio (embeddings y toxicidad) y uno simulado para desarrollo. Sumar un proveedor nuevo es sumar un módulo, sin tocar las funciones.

![Alta de un proveedor y prueba de conexión](docs/media/ia-proveedores.gif)

### Con qué corría en producción

Los modelos se fueron cambiando desde la pantalla de administración a medida que se probaban. Según el registro de los despliegues, en producción corrieron:

| Función | Proveedor y modelo |
|---|---|
| Tutor | Groq, con un segundo modelo de respaldo en otra clave; el respaldo entró de verdad cuando el principal devolvía 429 por cuota |
| Clasificador del tutor | Groq (antes OpenRouter) |
| Evaluador del trabajo con el tutor | Groq, `qwen/qwen3.8-27b` |
| Evaluador teórico | Groq, `openai/gpt-oss-120b` |
| Generador de teóricos | Gemini, `gemini-3.5-flash-lite` (antes Groq, `openai/gpt-oss-20b`) |
| Generador de prácticos | Groq, `openai/gpt-oss-120b` |
| Búsqueda en el material | `multilingual-e5-base` en ONNX, dentro del propio servicio, sin proveedor externo |
| Moderación del chat | Llama Guard en Groq y `omni-moderation` de OpenAI, con un clasificador de toxicidad en ONNX como respaldo sin IA |

### Las claves van a Vault

La clave de un proveedor se carga desde la web en un campo de solo escritura y recorre este camino:

1. El adaptador del proveedor valida los datos; la URL base tiene que ser HTTPS.
2. La clave se escribe en Vault (KV v2). El servicio entra con AppRole, con las credenciales leídas de archivos, por TLS con la CA de la plataforma.
3. En la base de `llm-service` queda solo la ruta, la versión y una máscara. Si falla el guardado en la base, se borra lo que se había escrito en Vault.
4. La API nunca devuelve la clave: las respuestas traen la máscara.
5. El único punto que lee el secreto es el que arma la llamada al proveedor, con una caché en memoria de cinco minutos como máximo.

Rotar una clave crea una versión nueva en la misma ruta y no cambia su identificador, así que no se rompen los modelos asignados ni la calibración. Hay claves de la organización, del curso, del docente y del alumno, y cada organización ve solo las suyas.

![Rotar la clave de un proveedor y probar que la función sigue respondiendo](docs/media/ia-rotar-clave.gif)

En la captura se rota la clave contra el servicio y se prueba el modelo del Tutor contra el proveedor. De la clave solo se ve la máscara.

### Consumo y costo

Cada llamada queda registrada con su costo y a qué funcionalidad, curso y proveedor corresponde. Sobre eso se apoyan el límite mensual, las cuotas y los créditos de IA.

![Consumo de IA de la organización](docs/media/ia-consumo.gif)

| IA del curso, vista por el docente | Claves de los alumnos |
|---|---|
| ![Modelos del curso por función](docs/media/ia-curso.png) | ![Catálogo de proveedores para las claves de los alumnos](docs/media/ia-claves-alumnos.png) |

Estas capturas se grabaron en local con un proveedor real (Groq): la acción que se ve en cada GIF pasó de verdad contra el proveedor (el alta, el «Probar» del modelo), y el resto de los datos que llenan las pantallas son **de demo**. En producción los proveedores se cargaban desde estas mismas pantallas y sus claves quedaban en el Vault de la plataforma.

## Las funciones en imágenes

Todo con datos de demo.

### Generador de evaluaciones

El docente elige el material, pide las preguntas y revisa el borrador antes de sumarlo al banco. Capturado con la web de la plataforma contra `llm-service` en local: los dos apuntes se subieron e indexaron de verdad y las preguntas las escribió un modelo de Groq, sin editarlas. Cada pregunta trae la cita a la página del apunte de donde salió. El resto de los servicios está simulado.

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

El tutor socrático no da la respuesta aunque el alumno la pida: lo guía con preguntas. La captura es de la página de laboratorio de `llm-service`, con la respuesta de un modelo real:

![El alumno pide la respuesta y el tutor lo guía con preguntas](docs/media/tutor-respuesta.png)

### Moderación del chat

Cada mensaje del chat del curso pasa por el servicio antes de publicarse. Primero corre un filtro de reglas y después un clasificador de seguridad; acá el clasificador deja pasar un mensaje normal y bloquea una amenaza. La pantalla es una página de prueba que llama a la API real de moderación, con mensajes inventados.

![Un mensaje publicado y una amenaza bloqueada por el clasificador](docs/media/moderacion.gif)

### Cuaderno del alumno

El alumno suma sus propias fuentes y le pregunta al cuaderno sobre ellas y sobre el material del curso. Cada respuesta cita de qué fuente sale. Capturado con la web de la plataforma contra `llm-service` en local, con un modelo real (Groq) y embeddings locales; el material es de demo.

| Sumar una fuente | Respuesta con citas |
|---|---|
| ![Sumar un PDF propio al cuaderno](docs/media/cuaderno-sumar-fuente.png) | ![Respuesta que cita el apunte del curso y el del alumno](docs/media/cuaderno-respuesta-citas.png) |

![Resumen que combina las dos fuentes](docs/media/cuaderno-resumen.png)

### Agente del curso

El chat 1 a 1 con el agente, que responde con el material del curso y lo cita:

![Agente del curso respondiendo con una cita al apunte](docs/media/agente-chat-citas.png)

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

## Cómo levantarlo

**Lo que sí se puede levantar:** `llm-service`, solo, con datos de demo y un proveedor de IA simulado (sin claves).

```sh
cd services/llm-service
scripts/up.sh local tutor-demo      # demo del tutor en http://localhost:8090
```

Estado verificado (con el proveedor simulado, sin claves): el servicio arranca (base, Kafka, Vault, Garage), aplica las migraciones y queda healthy. En `tutor-demo`, un pedido real al tutor (`POST /api/llm/tutor/interactions`) responde 200 con la respuesta del tutor; en `evaluador-demo`, un intento cerrado produce su puntaje; en `generador-demo`, una solicitud de preguntas termina lista. Las demos traen su propio simulador de Cursos (`courses-mock`), que también entrega un token de servicio de mentira. Las demos de consumo y de RAG, el failover y la moderación no se probaron en este repo.

La primera vez crea `.env` a partir de `.env.demo` (valores de demo generados para este repo, no reales; las demos HTML usan el mismo identificador de organización, así que conviene no cambiarlo) y construye la imagen: compila los módulos Maven y la librería `libs/authz-starter` dentro de Docker, así que tarda. Necesita Docker (con Compose 2.17 o más nuevo) y entre 3 y 5 GB libres. Otras demos: `evaluador-demo`, `generador-demo`, `consumo-ia-demo`, `rag-demo`, `moderacion` (puertos 8091 a 8094 y 8080).

**Lo que no está preparado:** la plataforma completa. Se incluye como código y documentación, pero no está preparada para levantarse desde cero: el compose del sistema espera imágenes de contenedor privadas de la organización original, y el orden de arranque, las redes y los datos iniciales no se verificaron desde estas fuentes. Tampoco hay respuestas reales de un modelo ni embeddings reales sin claves propias. El front (`frontend/app`) usa la librería visual local (`frontend/ui-kit`): hay que construirla primero (`npm run build` en `frontend/ui-kit`) y recién después instalar el front (ver `frontend/app/README.md`). Para las capturas el front se levantó con sus simuladores, pero hizo falta copiar la librería dentro de `node_modules`, instalar a mano sus dependencias y relajar `strictTemplates`.

## Qué se sacó

Claves y contraseñas reales, la plantilla de equipos y el Vault del servidor (`platform/team`, `platform/vault`), nombres y direcciones de servidores y de la red privada (reemplazados por marcadores `*.invalid` y `192.0.2.x`), mails institucionales, legajos y nombres de personas, material de la cátedra (PRD, normativa, consignas, presentaciones), reglas y archivos de trabajo con agentes, documentos de gestión (sprints, historias, planificación), binarios y reportes subidos por error, flujos de CI que apuntan a registros privados y el historial de git original (este repo arranca de cero).

## Aviso y créditos

- [AVISO-ACADEMICO.md](AVISO-ACADEMICO.md): qué es este repo y cómo pedir que algo se retire.
- [CREDITOS.md](CREDITOS.md): equipos por módulo.
- [MANIFEST.md](MANIFEST.md): repo, rama y commit de origen de cada carpeta.
