# Guía de Uso: Proxy de Desarrollo (`proxy.conf.json`)

En este proyecto **no existe una capa intermedia de BFF**. Para el desarrollo local, el Angular Dev Server utiliza `proxy.conf.json` (cargado por `proxy.conf.cjs`) para redirigir las peticiones HTTP que hace el navegador hacia los microservicios correspondientes.

---

## 🎯 ¿Para qué sirve?

1. **Evita problemas de CORS**: El navegador se comunica siempre con `http://localhost:4200/api/...`. El dev-server de Angular reenvía la petición al backend en el puerto que configures sin que el navegador bloquee la llamada por origen cruzado.
2. **Cumple la Regla de Oro (Prohibido Hardcodear URLs)**: En tu código de Angular siempre llamás a `environment.apiUrl` (`/api`). **Nunca** escribís `http://localhost:8081` ni IPs en los servicios de TypeScript.
3. **Independencia de Equipos**: Permite que un equipo levante **únicamente su propio microservicio** y trabaje en su feature frontend sin tener que levantar el API Gateway ni los otros 11 microservicios de la cátedra.

---

## 🛠️ ¿Cómo usarlo según tu grupo?

Cada grupo tiene asignada una ruta en `proxy.conf.json`. Si tu equipo está desarrollando el microservicio de tu dominio:

1. Abrí `proxy.conf.json` en la raíz del proyecto.
2. Buscá la ruta correspondiente a tu tema (ver tabla abajo).
3. Cambiá el puerto de `"target"` por el puerto donde levantaste tu microservicio local (ejemplo: si tu microservicio de cursos corre en el puerto `8080` o `9001`, poné `"target": "http://localhost:9001"`).
4. Guardá el archivo y reiniciá `npm run dev` (los cambios en `proxy.conf.json` requieren reiniciar el servidor de Angular).

> 💡 **Tip para probar solo**: Si estás en el equipo de **Banco (Contabilidad)**, solo levantás tu backend de Banco en tu máquina. Las rutas `/api/v1/bank` y `/api/v1/ledger` irán a tu microservicio. El resto de las rutas del sistema no te molestarán.

> 💡 **Identidad de la sesión**: `npm run dev` arranca con `proxy.conf.cjs`, que carga `proxy.conf.json` y solo le suma las rutas que tienen que llevar la identidad de quien inició sesión (leída de las cookies `fu_dev_uid` y `fu_dev_roles`): `/api/notifications` y `/api/llm/v1/help`. Así, el Centro de Ayuda muestra el manual del rol con el que entraste y no el docente fijo de `/api/llm`. Los cambios de puerto se siguen haciendo en `proxy.conf.json`.

> 💡 **Tip para Mercado**: `tpi-market` corre en el puerto `8084` bajo la ruta `/api/market` (sin versión `/v1`). En `proxy.conf.json` viene configurado con el rol `STUDENT` para validar el flujo completo de alumno (vitrina de ofertas, stock, compra y manejo de errores de reserva). Si necesitás gestionar el catálogo o plantillas como docente, cambiá `X-User-Roles` a `PROFESSOR` o `PROFESSOR,STUDENT`.

---

## 📋 Mapeo de Rutas por Grupo / Microservicio

| Tema        | Dominio / Módulo              | Rutas API configuradas en proxy                                                                                                                   | Puerto sugerido                                                                                                |
| :---------- | :---------------------------- | :------------------------------------------------------------------------------------------------------------------------------------------------ | :------------------------------------------------------------------------------------------------------------- |
| **Identidad** | **Identidad y Usuarios**      | `/api/users` (sin versión — ver `core/config/api.config.ts`)                                                                                      | `http://localhost:8001`                                                                                        |
| **Cursos** | **Cursos y Matrícula**        | `/api/v1/courses`<br>`/api/v1/cohorts`                                                                                                            | `http://localhost:8002`                                                                                        |
| **Motor de desafíos** | **Motor de Desafíos**         | `/api/engine-challenge` (por el gateway; el micro no publica puerto propio)                                                                       | `http://localhost:8080`                                                                                        |
| **Desafíos teóricos** | **Teóricos y Encuestas**      | `/api/theoretical-challenge`<br>`/api/v1/surveys`                                                                                                 | `http://localhost:8088`<br>`http://localhost:8004`                                                             |
| **Desafíos prácticos** | **Desafíos Prácticos**        | `/api/v1/practical-challenges`<br>`/api/v1/submissions`                                                                                           | `http://localhost:8005`                                                                                        |
| **Sandbox de ejecución** | **Sandbox / Runtime**         | `/api/v1/sandbox`                                                                                                                                 | `http://localhost:8006`                                                                                        |
| **Servicio de LLM / Inteligencia Artificial** | **Evaluación LLM (Tutor IA)** | `/api/v1/ai-tutor`<br>`/api/v1/ai-eval`                                                                                                           | `http://localhost:8007`                                                                                        |
| **Contabilidad** | **Banco (Gamificación)**      | `/api/v1/bank`<br>`/api/v1/ledger`                                                                                                                | `http://localhost:8008`                                                                                        |
| **Mercado** | **Mercado**                   | `/api/market` (vitrina, detalle, órdenes)                                                                                                         | `http://localhost:8084`                                                                                        |
| **Hoja de ruta** | **Roadmap y Ranking**         | `/api/roadmap` (roadmap y ranking)                                                                                                                | `http://localhost:8010`                                                                                        |
| **Notificaciones y chat** | **Social y Notificaciones**   | `/api/chat` (módulo chat, puerto 8081)<br>`/api/notifications` (campana, puerto 8080 o 8011)<br>`/api/community` (comunidad y foros, puerto 8102) | Chat: `http://localhost:8081`<br>Notificaciones: `http://localhost:8080`<br>Comunidad: `http://localhost:8102` |
| **Backoffice** | **Backoffice y Parámetros**   | `/api/administration`<br>`/api/reports`<br>`/api/backoffice`                                                                                      | `http://localhost:8098`                                                                                        |
| **Global**  | **API Gateway (Fallback)**    | `/api` (cualquier otra ruta)                                                                                                                      | `http://localhost:8080`                                                                                        |

---

## 🌐 Escenario con API Gateway Completo

Si tenés levantado el ecosistema completo con Docker Compose y el **API Gateway** corriendo en el puerto `:8080`:

- La regla general `"/api"` al final de `proxy.conf.json` captura cualquier endpoint que no hayas configurado explícitamente y lo envía al Gateway en `http://localhost:8080`.
- De esta manera, podés usar el Gateway para todo el sistema excepto para tu microservicio, el cual podés apuntar a tu entorno local para debuggear con breakpoints en tu IDE.

---

## 🔒 Backoffice: jar local vs. instancia compartida

**Jar local (`npm run dev`)**: las reglas del Backoffice en `proxy.conf.json` apuntan a `localhost:8098`, el puerto de `backoffice-service` en el registry de la plataforma. El micro arranca en `8080` por defecto, así que levantalo con `SERVER_PORT=8098`. Esas reglas mandan headers de identidad fijos (`X-User-Roles: ADMIN`) porque el micro confía en que los puso el Gateway: sirven **solo** para tu jar personal.

**Instancia compartida** (la de la malla del equipo o cualquier despliegue real): usá `proxy.conf.backoffice-gateway.cjs`, que rutea al API Gateway en vez de al micro directo. Iniciás sesión con una cuenta real del Identidad y el Gateway inyecta tu identidad; nunca se envían headers de identidad fijos.

Contra el Gateway del tailnet del equipo (requiere tener la máquina unida a `nodo-1.red-privada.invalid`), desde Git Bash:

```bash
GATEWAY_URL=http://nodo-2.red-privada.invalid:8080 npx ng serve --port 4200 --proxy-config proxy.conf.backoffice-gateway.cjs
```

Desde PowerShell:

```powershell
$env:GATEWAY_URL="http://nodo-2.red-privada.invalid:8080"; npx ng serve --port 4200 --proxy-config proxy.conf.backoffice-gateway.cjs
```

---

## 🪙 Backoffice: mock del consumo de IA

Las pantallas de **Consumo de IA** (`/admin/ai-consumption/**`) leen el `llm-service` de Servicio de LLM / Inteligencia Artificial. Para verlas sin Gateway ni Servicio de LLM / Inteligencia Artificial, el `mock-server` sirve `/api/llm/admin/**` con **un único juego de datos**, así todo el equipo ve los mismos números y coherentes entre pantallas (el costo del mes es la suma de los dominios y de la evolución).

```bash
npm run mock:auth      # login + mock de consumo de IA en :8001
npm run dev:ai-mock    # front con proxy.conf.ai-mock.cjs (/api/llm -> :8001)
```

Entrá con `usuario2@example.com` / `admin123` (código 2FA `000000`) y abrí `/admin/ai-consumption`.

- **Datos:** `src/app/features/admin/slices/17-ai-consumption/testing/ai-consumption.dataset.json` (hechos crudos en el formato del contrato: snake_case, montos con 4 decimales). Las respuestas se calculan desde ahí en `mock-server/ai-consumption-api.mjs`.
- **Specs:** importan `testing/ai-consumption.responses.json`, las mismas respuestas que muestra el mock. Si editás el dataset, corré `npm run mock:ai-snapshot` (y `npm run mock:ai-snapshot -- --check` para verificar que esté al día).
- **Estados:** `AI_MOCK_SCENARIO=empty|error503|forbidden npm run mock:auth` muestra vacío, servicio caído (503 con `retry_after`) o sin permiso. `AI_MOCK_DELAY_MS` cambia la demora (400 ms por defecto, para ver la carga).

### Proveedores y modelos LLM (ADR-027)

El mismo `npm run mock:auth` + `npm run dev:ai-mock` sirve también **Proveedores** (`/admin/llm/providers`), **Funciones** (`/admin/llm/models`) e **IA del curso** (`/courses/:cohortId/settings/ai`), desde `mock-server/llm-keys-api.mjs`, con los mismos datos de la maqueta (Groq, Anthropic, OpenAI y Local ONNX). Sirve también "Mis claves" (`/api/llm/me/**`) y "Usar en este curso" (`POST /api/llm/courses/:courseId/ai-setup`), como un único docente.

- Una clave que empieza con `bad` la rechaza el "proveedor" (422) y no se guarda nada.
- Nombre o URL repetidos dan 409 `credential_duplicated`; más de 3 modelos por proveedor, 409 `model_limit`; quitar algo en uso, 409 `credential_in_use`.
- `LLM_KEYS_MOCK_SCENARIO=vault-down npm run mock:auth` simula el vault caído (alta y rotación bloqueadas).
- Las rutas de curso aceptan `ADMIN` y `PROFESSOR` (`usuario3@example.com` / `profesor123`).
- **Escrituras:** cargar fondos y fijar el total de un curso cambian los datos en memoria hasta reiniciar el mock. Respeta el `Idempotency-Key` del contrato (misma clave y cuerpo = mismo resultado; otro cuerpo = `409`).
- **Usuarios** usa el contrato 3.7.0 de Servicio de LLM / Inteligencia Artificial, todavía sin mergear: puede cambiar.

### Calibración del evaluador por curso y por desafío (OpenAPI 3.21.0)

El mismo `npm run mock:auth` + `npm run dev:ai-mock` sirve la **calibración del docente** desde `mock-server/llm-calibration-api.mjs`: la página del curso (`/courses/:cohortId/settings/calibration`, con la rúbrica, el Golden Set y las corridas) y la pestaña **Calibración** del editor de un desafío práctico. Entrá como `usuario3@example.com` / `profesor123` (2FA `000000`).

- **Rúbrica:** una plantilla institucional publicada con las cinco dimensiones. Guardar exige `If-Match` con la `revision` (otra da 409); publicar valida pesos > 0 que sumen 100 y anclas completas y crecientes (422).
- **Golden Set:** un Golden Set base de la plataforma con 3 casos para "copiar del base"; publicar exige entre 3 y 5 casos (409). Los casos se agregan, editan y quitan solo en un borrador.
- **Calibración:** iniciar crea un grupo de 3 corridas que avanzan solas (en cola 1 s y corriendo hasta los 10 s, `LLM_CALIBRATION_MOCK_RUN_MS` lo cambia). Activar pide primero la vista previa: dos desafíos migrables y uno bloqueado; un token inválido o vencido da 409 `CALIBRATION_PREVIEW_INVALID`. `active-calibration` da 404 hasta activar.
- **Historial y detalle:** `calibration-history` pagina todas las corridas del curso, de la más nueva a la más vieja (`/courses/:cohortId/settings/calibration/history`). El detalle de una corrida (`/courses/:cohortId/settings/calibration/runs/:runId`) la sigue hasta que termina y permite corregir puntajes de referencia: publica la versión siguiente del Golden Set con los motivos.
- **Asignaciones y pendientes:** `/courses/:cohortId/settings/calibration/assignments` lista la corrida que corrige cada desafío y los intentos que esperan una calibración (dos hasta activar una).
- **Importar casos:** el editor de un Golden Set borrador importa casos desde CSV o JSON (`golden-set-imports`: crear, `validate` y `commit`). El front revisa cada fila con las reglas del servicio antes de enviar; el mock aplica las mismas y no deja pasar de 5 casos.
- **Skills y contexto:** en el formulario de inicio, `evaluator-skills` del curso lista tres skills (una activa); guardar otra selección hace `PUT` (una clave inexistente da 422 `UNKNOWN_SKILL_KEY`). La estimación (`evaluator-skill-context/estimate`) cuenta unos 4 caracteres por token contra un límite de 8192. Lo sirve `mock-server/llm-calibration-catalog-api.mjs`.
- **Catálogos:** desde la pestaña Rúbrica se llega a los **presets** (`/courses/:cohortId/settings/calibration/presets`: dos públicos; clonar uno crea un pack en borrador y, si trae casos, un Golden Set en borrador) y a los **packs** (`.../rubric-packs`: crear, editar con `If-Match`, publicar con un Golden Set publicado que puntúe cada clave del pack, preparar un Golden Set para el pack, nueva versión y retirar). Desde Calibración se llega a las **corridas shadow** (`.../shadow-runs`: piden una calibración activa, si no dan 409; una candidata igual a la rúbrica activa da 422; un pack como candidata termina `FAILED` con `UNSUPPORTED_MODULAR_RUBRIC`, como hoy en llm-service) y al **catálogo de skills** (`.../skills`, filtrable por etiqueta).
- **Desafío:** sin calibración activa del curso, `governing` responde `NONE`. Con una activa, crear el borrador, elegir un Golden Set publicado, calibrar (una corrida) y activarla deja `CHALLENGE`; volver a heredar deja `COURSE`.
- **Escenarios** (`LLM_CALIBRATION_MOCK_SCENARIO=<valor> npm run mock:auth`): `fail` (la tercera corrida de cada grupo queda fuera de tolerancia, y la del desafío también), `no-model` (iniciar da 409 `CALIBRATION_MODEL_NOT_SELECTED`), `estimate-fail` (la estimación del contexto da 503 y el inicio sigue habilitado).
- Los errores traen `code` como el servicio real; los datos viven en memoria hasta reiniciar el mock y respetan el `Idempotency-Key` (misma clave, misma respuesta).

## 🧩 Rúbrica del desafío práctico: mock de la pestaña "Plan de evaluación"

Para ver la pestaña **Rúbrica** del editor de desafíos prácticos sin backend, el `mock-server` sirve la rúbrica interna (documento, catálogo de criterios, niveles y validación en vivo), la lectura del curso que decide si hay IA y la rúbrica LLM (evaluador, rúbrica y plantilla). Todo en memoria, con datos de Java; se reinicia al apagar el mock (`mock-server/practical-rubric-api.mjs`).

```bash
PRACTICAL_AUTHORING_MOCK=1 npm run mock:auth   # login + desafío demo + rúbrica en :8001
npm run dev:sql                                # front con proxy.conf.practical-mock.cjs (/api -> :8001)
```

1. Entrá a `http://localhost:4200` como `usuario3@example.com` / `profesor123` (código 2FA `000000`).
2. Abrí `/challenges/practical/edit/demo-ready?origin=course&courseCohortId=11111111-1111-4111-8111-111111111111` y elegí la pestaña **Rúbrica**.
3. Con IA habilitada (por defecto) aparece "¿Quién corrige?" arriba del plan. Para ver el editor sin esa opción: `PRACTICAL_RUBRIC_AI=off PRACTICAL_AUTHORING_MOCK=1 npm run mock:auth`.

Qué probar: elegir un nivel, mover pesos, abrir los criterios de estilo, prender criterios y poner un parámetro fuera de rango (por ejemplo 999 sentencias) para ver la marca "Revisar". En LLM, revisá y guardá la rúbrica: el mock solo acepta el evaluador LLM cuando ya hay una rúbrica guardada.

### Plan híbrido (`/grading-plan`) detrás del flag `gradingPlanEnabled`

Con el flag **apagado** (`gradingPlanEnabled: false` en todos los `src/environments/environment*.ts`, el valor commiteado) la pestaña usa la rúbrica de arriba. Con el flag **prendido** edita el plan híbrido del backend: un solo plan con lo que corrige el sistema y lo que corrige la IA, pesos absolutos que suman 100 %, nota para aprobar, mínimo por evaluación, versión candidata/activa y aprobación del prompt de cada evaluación de IA.

```bash
PRACTICAL_AUTHORING_MOCK=1 npm run mock:auth   # el mock sirve también las rutas del plan (en memoria)
npm run dev:grading-plan                       # front en :4201 con environment.ts reemplazado por src/environments/grading-plan.preview.ts (flag en true)
```

`dev:grading-plan` usa la configuración `grading-plan` de `angular.json` (proxy `proxy.conf.practical-mock.cjs`, /api -> :8001). Si el mock corre en otro puerto, pasá `MOCK_SERVER_PORT`. Para la misma pantalla con el flag apagado seguí usando `npm run dev:sql`.

Qué probar: agregar una dimensión, un criterio del catálogo o un criterio de IA; "Ajustar a 100 %"; elegir un nivel como punto de partida; guardar un plan con un criterio de IA (queda como candidato) y aprobar su prompt (se activa). El mock responde 409 si el candidato cambió, 400 `VALIDATION_ERROR` con el campo si un peso está fuera de rango y un 400 genérico si los pesos no suman 100.

## ⚙️ Desafío práctico: pestaña "Ejecución y límites" (auto-grading) con mocks

La pestaña **Ejecución y límites** (perfil, límites, pruebas, importar desde archivo) solo aparece si el profesor tiene el permiso `sandbox.grading-profile.read`, y el desafío tiene que traer un `tests/grading.yml`. El mock lo sirve desde `mock-server/auto-grading-authoring-api.mjs` (perfil, destino de ejecución y validación del `grading.yml`, en memoria).

```bash
PRACTICAL_AUTHORING_MOCK=1 npm run mock:calibration   # login de plataforma + permisos de profesor con sandbox en :8001
npm run dev:sql                                       # front con proxy.conf.practical-mock.cjs (/api -> :8001)
```

1. Entrá a `http://localhost:4200` como `usuario3@example.com` / `profesor123` (código 2FA `000000`).
2. Abrí `/challenges/practical/edit/demo-auto-grading?origin=course&courseCohortId=11111111-1111-4111-8111-111111111111` y elegí la pestaña **Ejecución y límites**.

Qué hay que saber:

- Usá `mock:calibration` (`--calibration`): con `mock:auth` a secas el login de plataforma responde 404, y con `CREATE_CHALLENGE_PREVIEW=1` el profesor no tiene `sandbox.grading-profile.read`, así que la pestaña no aparece.
- `demo-auto-grading` es el desafío con `tests/grading.yml` y dos clases de test (`BasicGraphTest`, `CyclesTest`). En `demo-ready` la pestaña dice "Configuración no disponible" porque no tiene ese archivo.
- La flecha azul junto a "Agregar prueba" abre "Una por cada clase del repo…" e "Importar desde archivo…" (`.json` o `.csv`, hasta 1 MB); el ⋮ de la tarjeta "Ejecución" solo abre "Ver YAML y cambios".
- Guardar pide el mensaje del commit; el borrador de cambios sin guardar queda en el navegador (`localStorage`) hasta que se guarda.

## 💬 Comunidad (Notificaciones y chat): navegar bajo la pestaña del curso solo con mocks

Para ver la comunidad sin users-service, community-service, docker ni gateway:

```bash
npm run mock:auth      # terminal 1: login/me + mocks de curso y comunidad (:8001 y :8102)
npm run dev:community  # terminal 2: usa proxy.conf.community-local.cjs
```

Abrí `http://localhost:4200/o/tup/courses/c-active/community` e ingresá con `usuario3@example.com` / `profesor123` (ve la comunidad como docente, con moderación) o `usuario1@example.com` / `alumno123` (alumno sin moderación). El código del 2FA es `000000`.

- **Lo sirve el mock-server:** login, `/me`, cohorte, membresía, foros, feed, hilos, votos y encuestas pendientes.
- **Lo responde el propio perfil:** organización `tup`, campos de organización de `/me`, `/me/capabilities` (snapshot vacío: rige la tabla de roles), rol docente/alumno según la cuenta, tags, resumen, reportes vacíos y campana/chat vacíos.
- **Límites:** solo existe la cohorte `c-active` (otros ids devuelven el mismo mock; `archived`/`readonly`/`409` en el id activan esos escenarios); las pestañas Participantes, Calificaciones, IA y el chat no tienen datos; los cambios viven en memoria y se pierden al reiniciar `mock:auth`.

## 🧪 Probar contra una variante de un backend

Una **variante** es tu propia versión de un micro, levantada al lado de la estable. Sin header ni cookie, todo va a la estable.

**Requisitos:** el API Gateway con variantes habilitadas (`GATEWAY_VARIANTS_ENABLED=true` y `GATEWAY_VARIANTS_HINTS=*`, que lo pone quien gestiona el Gateway una sola vez; no hay que agregar a cada persona). `users-service` no admite variantes en esta versión. El nombre (hint) son de 1 a 5 identificadores separados por coma, cada uno con minúsculas, números y guiones internos, hasta 24 caracteres (`alumno1`, `alumno1,alumno2`).

**Lo más simple: la skill `levantar-segunda-instancia`** (repo `tpi-system-compose`), de cero hasta tu front local pegándole a tu versión del micro, pidiéndote las claves de Tailscale que hagan falta. Te propone el nombre ("Tu variante se llama X"), levanta tu micro y deja tu front local mandando solo tu variante: sin cookie, sin consola y sin editar `proxy.conf.json`. Si ya tenés el front local levantado, alcanza con `.tpi/platform/front-variant.sh <carpeta-del-front-local> on` (y `off` para sacarla). Para sumar otro micro a tu camino, su dueño lo levanta con el mismo nombre.

**Front servido por el borde de la plataforma** (el del servidor, o uno local sin la skill): activá la variante por cookie desde la consola del navegador, en una página del mismo origen, una línea por vez:

```js
const h = { 'X-Tpi-Variant-Set': '1' };
await fetch('/api/__variant/tu-hint', { method: 'POST', headers: h }); // activa (cookie por 1 hora)
console.log(await (await fetch('/api/__variant/status')).text()); // muestra el hint activo
await fetch('/api/__variant/clear', { headers: h }); // lo saca
```

Un link, un formulario o un `GET` no activan la variante, a propósito: el header `X-Tpi-Variant-Set` es la protección.

**Con `npm run dev`, sin la skill:** el header `X-Tpi-Variant` lo aplica el Gateway, así que la request tiene que pasar por él. La regla `/api` de `proxy.conf.json` es el fallback y casi todos los prefijos tienen una regla propia que va directo a un micro local. Se usa **la primera regla que matchea** tu ruta (por ejemplo `/api/course/enrollments` gana sobre `/api/course`): apuntá esa regla al Gateway y agregale el header (cambio local, no se commitea), o borrala para que caiga en `/api`:

```json
"/api/course": {
  "target": "http://localhost:8080",
  "headers": { "X-Tpi-Variant": "tu-hint" }
}
```

Reiniciá el dev server. Ojo: `/api/users` está declarada dos veces en `proxy.conf.json` y vale la última.

**Perfil Backoffice** (`proxy.conf.backoffice-gateway.cjs`, `GATEWAY_URL=...`): manda `/api/users`, `/api/administration`, `/api/reports`, `/api/backoffice` y `/api/llm` (consumo de IA, Servicio de LLM / Inteligencia Artificial) al Gateway. Agregá el header en `toGateway()` (cambio local) y reiniciá. De esas, hoy solo `/api/backoffice` es una ruta con variantes: `/api/users` está excluida y `/api/administration` y `/api/reports` no son rutas del Gateway.

**Cómo saber que funcionó:** la respuesta trae `X-Tpi-Served-By: <instancia>`, la tuya cuando el nombre coincide.

## Gateway compartido: subir archivos desde el front local (#2739)

Para probar el flujo que integra Roadmap con los contenidos de Courses contra el
gateway compartido, usá el perfil versionado:

```powershell
$env:NODE_OPTIONS='--max-old-space-size=6144'
$env:NG_BUILD_MAX_WORKERS='1'
$env:NG_BUILD_PARALLEL_TS='0'
$env:VITEST_MAX_WORKERS='1'
npx ng serve --proxy-config proxy.conf.gateway.cjs
```

El destino predeterminado sale de `proxy.remote.json`. Podés seleccionar otro
**origen HTTP(S)** con `GATEWAY_URL` antes de iniciar; no admite credenciales,
subrutas, query ni fragmento. Reiniciá `ng serve` después de cambiar el perfil.
La sesión se inicia normalmente contra ese gateway. No crea cuentas ni inyecta
roles y no requiere levantar contenedores locales.

Este perfil envía `/api` y `/_s3` al mismo gateway. En las respuestas JSON exitosas
del `POST /api/course/course-cohorts/{id}/contents`, convierte exclusivamente
`upload.upload_url` a relativa cuando su origen coincide exactamente con el del
gateway y su ruta empieza por `/_s3/`. El navegador sube los bytes al mismo origen
local y el proxy reenvía el PUT con el Host del gateway, sin cookies ni
Authorization. La ruta escapada, el query de la firma, el Content-Type y los bytes
no se modifican. El helper de subida y el bundle de producción no cambian.

Las URLs de almacenamiento de otro origen quedan intactas: requieren CORS de ese
almacenamiento. No se desactiva CORS, no se relaja TLS ni se debe usar un navegador
con protecciones deshabilitadas. Las respuestas de error, las lecturas normales,
la confirmación y el rollback de Courses conservan su flujo existente. El perfil
no corrige permisos, firmas vencidas, errores del gateway ni acceso al bucket.
No compartas URLs firmadas completas, cookies ni credenciales en capturas o logs.

### Comprobación

Las pruebas del proxy usan servidores descartables en loopback y el proxy real de
Vite, sin autenticación real ni datos compartidos:

```powershell
node --test scripts/dev/gateway-upload-proxy.spec.mjs
```

Cubren el contrato `upload.upload_url`, coincidencia estricta del origen/prefijo,
conservación exacta de la firma y de bytes UTF-8, PDF/Markdown/HTML, aislamiento de
credenciales, respuestas comprimidas y errores. No prueban el despliegue real ni
una firma emitida por S3.

Para completar la aceptación, usá un curso de prueba autorizado: publicá Archivo,
Texto/Markdown y página HTML. En Network, el PUT debe ir al origen local bajo
`/_s3/`, conservar Content-Type y terminar en 2xx; luego debe completarse la
confirmación del contenido sin DELETE de rollback. Comprobá que el material se
puede abrir. No repitas subidas en cursos ajenos ni publiques trazas con firmas.
Registrá la versión del frontend y del gateway: una prueba en la demo ya desplegada
no demuestra este perfil local. Estos pasos quedan pendientes hasta ejecutarse.
