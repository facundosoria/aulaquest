# Modo de desarrollo (dev mode)

Este documento explica los perfiles de desarrollo del frontend, por qué existen, qué
alcance tienen y cómo se usan. Es documentación de uso interno del equipo de Desafíos prácticos; no
forma parte del código productivo ni del bundle que se despliega.

## Qué es

El frontend se sirve con Angular Dev Server (`ng serve`) y un proxy de desarrollo
(`proxy.conf.json` o `proxy.conf.mock.cjs`) que redirige las llamadas `/api/...` a los
microservicios locales. Para poder probar el flujo de desafíos prácticos sin depender de
todos los servicios de la cátedra existen tres perfiles:

- `npm run dev`: proxy por defecto (`proxy.conf.json`), identidad fija de alumno.
- `npm run dev:mock`: proxy alternativo (`proxy.conf.mock.cjs`) que apunta la ruta de
  Desafíos prácticos al mock local para el tutor.
- `npm run dev:professor`: mismo proxy que `dev`, pero con identidad fija de profesor.

Los tres comparten el mismo código y el mismo build; lo único que cambia es el destino de
`/api/practical-challenge` y el header de rol que el proxy inyecta en cada request.

## Por qué existe

1. **Identidad todavía no existe.** El login se resuelve con el mock server de
   `mock-server/` en `http://localhost:8001`. `proxy.conf.json` ya apunta `/api/users`
   a ese puerto, así que el mock de auth es necesario en los tres modos.
2. **El tutor externo todavía es un fake.** El backend de Desafíos prácticos expone las rutas del
   tutor, pero el proveedor LLM real aún no está integrado. El mock permite simular la
   conversación como alternativa al tutor fake del backend.
3. **El dev-server tiene un único target por ruta.** Como el mock vive en otro puerto
   (`:8001`), para que las respuestas del tutor las sirva el mock hace falta un perfil de
   proxy distinto. De ahí `dev:mock`.
4. **No hay todavía autenticación/autorización real por rol.** Para poder probar los
   endpoints protegidos por rol (alumno vs. profesor) sin depender de Identidad, el proxy
   inyecta un header de rol fijo según el perfil elegido. Esto es lo que separa
   `dev:professor` de los otros dos.

## Los modos

### `npm run dev` (backend real, alumno)

- Proxy por defecto: `/api/practical-challenge` → `http://localhost:8086` (backend real,
  con header fijo `STUDENT`); `/api/users` → `http://localhost:8001` (mock de auth).
- La apertura del intento, el guardado y la entrega se ejecutan contra el backend real y,
  a través de él, contra GitHub con el proveedor configurado.
- El desafío y el intento del launcher son reales (los crea el backend de forma
  descartable y sin contenido de plantilla).
- El archivo que abre el IDE (`template/src/Main.java`) es una semilla que el launcher
  commitea al workspace (vía `POST /workspace/sync`); no proviene del desafío en GitHub.
  El desafío demo no tiene plantilla, así que sin la semilla el proyecto aparecería vacío.
  La semilla es un `Main` ejecutable (lee dos enteros e imprime la suma).
- El demo (algoritmo) reutiliza el desafío `demo-sum`: el backend local sirve su suite
  fija, así que la entrega se evalúa de verdad y llega a una nota sin autorizar tests.
- La entrega commitea el snapshot final y congela el intento. El backend inicia la
  evaluación y el frontend consulta `GET /attempts/{id}/correction` hasta recibir el
  resultado. `POST /engine/evaluate` se usa únicamente para un reintento manual.
- Requiere el backend de Desafíos prácticos corriendo en `:8086` con proveedor Git configurado, con
  `app.engine.sandbox.mode=local` para poder evaluar sin el microservicio de Sandbox
  (Sandbox de ejecución): el backend compila y ejecuta el código con su `LocalRunnerClient`, que **no
  aísla el código** como lo haría un sandbox real. Usalo solo con soluciones controladas;
  si el runner no está disponible o algo falla, la corrección puede quedar
  `PARTIAL_PENDING` o `ERROR`, y el panel lo refleja.

### `npm run dev:mock` (tutor simulado, alumno)

- Proxy alternativo: copia el de `npm run dev` (identidad `STUDENT` incluida) pero apunta
  `/api/practical-challenge` a `http://localhost:8001` (mock).
- El mock reemplaza **únicamente** las respuestas del tutor; reenvía todo lo demás
  (intento, desafío, archivos del workspace, guardado, entrega, evaluación y corrección)
  al backend real en `:8086`.
- Abre el IDE con la misma semilla del launcher (contenido simulado, no de GitHub).
- Permite recorrer el flujo completo incluida la evaluación real, con el tutor simulado.
- Requiere el backend de Desafíos prácticos corriendo en `:8086` (el mock le reenvía las requests).

### `npm run dev:professor` (backend real, profesor)

- Mismo proxy que `npm run dev`, pero con header fijo `PROFESSOR` en lugar de `STUDENT`.
- Sirve para probar creación y autoría de desafíos en `/challenges/practical/authoring`;
  no está pensado para entregar como alumno.
- El launcher del mock (`POST /api/v1/dev/practical-attempt`) también puede fabricar
  headers de desarrollo `PROFESSOR` o `MS` al crear el desafío/intento de prueba; eso es
  independiente de qué usuario inició sesión en el mock de auth, y no valida roles reales
  ni consulta a Motor de desafíos.
- Requiere el backend de Desafíos prácticos corriendo en `:8086`, igual que `npm run dev`.

## Desafíos SQL (`SQL_QUERY`) sin el backend real: `dev:sql`

Para ver y editar la pantalla del alumno de los desafíos SQL sin depender del backend de Desafíos prácticos (ni de
su flag `app.sql.enabled`) hay un mock completo en `mock-server/sql-attempt-api.mjs`.

### Comando exacto

En dos terminales, en la raíz del repo:

```bash
npm run mock:sql   # mock en :8001 (con --watch: se reinicia al editar algo de mock-server/)
npm run dev:sql    # ng serve en :4200, todo /api va al mock (proxy.conf.practical-mock.cjs)
```

No hace falta iniciar sesión: con `mock:sql` el mock abre solo una sesión del alumno demo
(`usuario1@example.com`) en cada request que no traiga una. El front recarga en caliente (`ng serve`);
los JSON de `mock-server/sql-attempt-fixtures/` se leen en cada request, así que editar uno se ve con
solo volver a pedir (sin reiniciar). Los puertos se cambian con `MOCK_SERVER_PORT`, como en los otros
perfiles.

### Intentos (ids fijos)

| URL                                                                           | Qué es                                                                                        |
| ----------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------- |
| `http://localhost:4200/challenges/practical/attempts/sql-query-demo`          | QUERY abierto, con `visible_tables` (department 1-N employee) y un deadline en 5 h 30 min     |
| `http://localhost:4200/challenges/practical/attempts/sql-dml-demo`            | DML abierto, sin starter                                                                      |
| `http://localhost:4200/challenges/practical/attempts/sql-ddl-demo`            | DDL abierto, con starter                                                                      |
| `http://localhost:4200/challenges/practical/attempts/sql-graded-demo`         | QUERY ya entregado, con veredictos de distinto `reason` (visible y ocultos)                   |
| `http://localhost:4200/challenges/practical/attempts/sql-expired-demo`        | QUERY vencido: solo lectura y con su resultado                                                |
| `http://localhost:4200/attempts/sql-graded-demo/review?challengeId=c-sql-001` | Revisión desde "Mis intentos": necesita además los endpoints de Motor, que este mock no sirve |

El mock no ejecuta SQL: "Probar" devuelve un resultado fijo del intento, salvo que el script tenga una
**palabra disparadora** (sin importar mayúsculas):

| Palabra              | Respuesta                                                                               |
| -------------------- | --------------------------------------------------------------------------------------- |
| `ratelimit`          | 429 `sql-rate-limited` con `retry_after_seconds: 10` (cuenta regresiva)                 |
| `busy`               | 503 `sql-busy` (al entregar, también 503 y no cambia nada)                              |
| `syntax`             | `SYNTAX_ERROR` con `params.near` y `position` (marca en el editor)                      |
| `boom`               | `COLUMN_NOT_FOUND` con `suggestion` y `position`                                        |
| `forbidden`          | `STATEMENT_NOT_ALLOWED`                                                                 |
| `unsupported`        | `UNSUPPORTED_SYNTAX` (`FULL_JOIN`)                                                      |
| `constraint`         | `CONSTRAINT_VIOLATION`                                                                  |
| `timeout` / `memory` | `TIMEOUT` / `MEMORY`                                                                    |
| `reject` / `legacy`  | errores **sin `code`** (simulan un back anterior): texto genérico por `kind`            |
| `big`                | más de 200 filas, con `truncated`                                                       |
| `slow`               | la respuesta tarda 3 s (se combina con las demás)                                       |
| `stale`              | el autoguardado responde 409 `stale-answer`                                             |
| `correct`            | al entregar, todo coincide (nota 100); sin la palabra, el ejemplo con razones (nota 25) |

El estado (script guardado, revisión, entregado) vive en memoria. Para volver al estado inicial:
`GET http://localhost:8001/api/practical-challenge/dev/sql-attempts/reset` o reiniciar el mock. Para
probar el **back anterior** sin `visible_tables`, borrá esa clave de `attempt-view.json`.

### Cómo apagarlo

Cerrá las dos terminales. Sin `--sql-attempts` (`npm run mock:auth` a secas) el mock no registra
nada de esto, y `npm run dev` sigue apuntando al backend real. Nada de esto entra al bundle.

### Para probar contra el back real

Hace falta el backend de Desafíos prácticos con `app.sql.enabled=true` y un desafío SQL de demostración
(los ejemplos `query-join`, `dml-update` y `ddl-create-table` del repo del back). Con `npm run dev`
(proxy a `:8086`) se abre el intento desde "Mis intentos" o desde el hub. Mientras el back no envíe
`visible_tables` ni `code`/`reason`, la pantalla usa el SQL en texto y los textos genéricos.

## Resumen del resultado de un desafío teórico: `dev:theory-attempt-result-mock`

Para ver y probar la pantalla que ve el alumno después de entregar un desafío teórico (el recap de los
ítems y después el resumen: veredicto, nota, número de intento, fecha, duración, lo que ganó o perdió y
los ítems que consumió) sin depender de Motor ni de Accounting, hay un mock en
`mock-server/theory-attempt-result-api.mjs`.

### Comando exacto

En dos terminales, en la raíz del repo:

```bash
npm run mock:auth                       # mock en :8001 (login incluido)
npm run dev:theory-attempt-result-mock  # ng serve en :4200 (proxy.conf.theory-attempt-result-mock.cjs)
```

Iniciá sesión como `usuario1@example.com` / `alumno123` (código 2FA `000000`) y abrí, por ejemplo,
`http://localhost:4200/challenges/theoretical/attempts/00000000-0000-4000-8000-000000000001?courseId=00000000-0000-4000-8000-000000020001&sectionId=00000000-0000-4000-8000-00000000cccc`.
Los parámetros `courseId` y `sectionId` hacen que aparezca el botón "Volver al roadmap". El `courseId` de cada
caso es `00000000-0000-4000-8000-0000000200NN` con `NN` de dos dígitos (caso 07 → `…000000020007`).

### Casos (se eligen por el id del intento, sin tocar código)

El id es `00000000-0000-4000-8000-0000000000NN`; `NN` es el caso. Son ids de prueba, no hay datos de
alumnos reales. Cualquier otro id pasa al resto de los mocks.

| NN  | Qué muestra                                                                                                                       |
| --- | --------------------------------------------------------------------------------------------------------------------------------- |
| 01  | Aprobado, 3 de 4, intento 2: +50 monedas, +120 XP; consumió un potenciador de XP (+20 XP de bonus en el recap)                    |
| 02  | Desaprobado, 1 de 4: perdió una vida; sin ítems                                                                                   |
| 03  | Desaprobado, 0 de 4: el escudo se consumió y protegió la vida                                                                     |
| 04  | Desaprobado sin vida en juego ni rastro de ella: a los 15 s dice que no se pudo confirmar qué pasó con tus vidas                  |
| 05  | Nota parcial, 2 de 4, aprobado: +20 monedas, +40 XP y un ítem que perdió una carga (quedan 2/3)                                   |
| 06  | Corrección diferida: aviso "En corrección por el profesor", sin nota ni tarjeta, recompensas pendientes                           |
| 07  | Motor anuncia monedas que nunca llegan: queda en "calculando" y a los 15 s muestra el aviso de demora                             |
| 08  | Liquidación lenta: Motor tarda 4 s y Accounting 9 s (spinner, recap del ítem y "Corrigiendo…" / "Calculando…")                    |
| 09  | Falla el resumen de Motor (`attempts/{id}/summary`, 500): sin recap, y la columna de ítems dice que no pudo leerlos               |
| 10  | Motor responde 403 (la nota se ve; sin veredicto, recompensas ni ítems)                                                           |
| 11  | Motor responde 404                                                                                                                |
| 12  | Motor responde 409                                                                                                                |
| 13  | Motor responde 500                                                                                                                |
| 14  | Accounting responde 500 en `coins-movements`                                                                                      |
| 15  | Intento de recuperatorio: `attempt_number` null (no muestra "Nº de intento") y sin `time_limit_minutes` (solo el tiempo)          |
| 16  | El resultado del intento responde 500: error de carga de la pantalla                                                              |
| 17  | `student-view` responde 404: el intento no existe                                                                                 |
| 18  | Muchas preguntas: 8 de 10 correctas, aprobado, +120 monedas, sin ítems ("No se consumieron ítems en este intento.")               |
| 19  | Cuatro ítems consumidos: dos agotados, uno que perdió una carga con nombre largo y uno de un efecto desconocido (cofre)           |
| 20  | Intento viejo reabierto, con 120 movimientos más nuevos: se lee una sola vez, sin esperar, sin recap, y muestra +50 y el ítem     |
| 21  | Motor nombra el escudo recién cuando Accounting liquida (3 s): la liquidación relee a Motor y dice que el escudo protegió la vida |
| 22  | Los ítems se liquidan a los 2 s y las monedas llegan a los 6 s: espera las monedas y muestra +50                                  |
| 23  | La vida se descuenta a los 20 s: a los 15 s dice "no pudimos confirmar"; al recargar, "Perdiste una vida"                         |
| 24  | Roadmap nombra otro curso: sin `?courseId=` se usa la cohorte de Motor (`course_id`), nunca la de roadmap (que da 404)            |
| 25  | Falla solo `lives-movements` (500): las monedas (+50) y el ítem igual se ven                                                      |
| 26  | Aprobado con escudo: Motor lo lista consumido, pero se conservó; el recap dice que se conservó y la columna no lo lista           |
| 27  | Accounting nunca liquida los ítems: a los 15 s el recap lo marca pendiente y la columna dice que todavía se están confirmando     |
| 28  | El inventario no trae el ítem gastado: se nombra y se dibuja por su efecto ("Potenciador de XP")                                  |
| 29  | Falla el inventario (500): el ítem se ve por su efecto y dice "Se usó en este intento.", sin cargas                               |

El mock modela la demora: Motor corrige y Accounting escribe sus movimientos y liquida los ítems unos
segundos después de la **primera** vez que el front pregunta por ese intento. Motor nombra los ítems
consumidos (`consumed_item_ids`) recién cuando Accounting liquida, como el real, y `attempts/me` dice
desde entonces que el intento está liquidado (`accounting_settlement`). Esa primera pregunta es también
la fecha de entrega que informa Motor: si recargás la página antes de 15 s, el front sigue esperando;
después lee una sola vez, como un intento viejo. Cada parte se puede atrasar por separado (casos 21 a 23)
y los historiales respetan `page`, `size`, `from` y `to` como Accounting. El inventario (`/me/items`) da el
nombre, el ícono elegido en Mercado y las cargas que le quedan a cada ítem. El caso 20 manda
`submitted_at` sin zona, como Motor real, que usa la hora local de Buenos Aires (UTC-3). Motor real
todavía no manda `time_limit_minutes`; el mock manda 20 minutos en todos los casos menos el 15, para
ver el "de 20 min 0 s" del tiempo.
Para repetir la espera sin reiniciar el mock:
`POST http://localhost:8001/api/theoretical-challenge/attempts/__mock/reset`.

Rutas que responde (mismas del backend, en snake_case y con `problem+json` con `code` en los errores):

- `GET /api/theoretical-challenge/attempts/{id}/student-view` y `/result`
- `GET /api/engine-challenge/challenges/{challengeId}/intentos/{attemptId}`, `GET /api/engine-challenge/attempts/{attemptId}/summary` y `GET /api/engine-challenge/attempts/me`
- `GET /api/accounting/courses/{courseId}/accounts/me`, `.../accounts/me/items` y `.../accounts/me/{coins,lives}-movements`
- `GET /api/roadmap/challenges/{challengeId}/world`

### Cosas para tener en cuenta

- El perfil de proxy manda al mock por **prefijo** (`/api/theoretical-challenge/attempts`,
  `/api/engine-challenge/challenges`, `/api/engine-challenge/attempts`, `/api/accounting/courses`,
  `/api/roadmap/challenges`), no por ruta exacta. Lo que no es de prueba lo recibe el resto de los mocks del
  mismo servidor (`server.mjs` registra este módulo antes que los demás y llama a `next()` con ids ajenos),
  pero nada de eso llega al backend real mientras el perfil está activo.
- "Ver mis respuestas" (`/review`) no lo sirve este mock: arrancá `mock:auth` con
  `THEORY_CORRECTIONS_MOCK=1` y responde cualquier id.
- `attempts/me` se contesta mirando el `Referer` de la página (ahí viaja el id del intento): así lo
  leen el título y la espera de la liquidación de los ítems.
- Nada de esto entra al bundle: `mock-server/` y los `proxy.conf.*` son herramientas de desarrollo.

## Alcance

- Solo afecta al dominio de Desafíos prácticos (desafíos prácticos). No cambia producción ni otros
  temas.
- `proxy.conf.mock.cjs`, `mock-server/` y el launcher son herramientas de desarrollo:
  no se importan desde `src/` y no entran al bundle.

## Limitaciones

- En `dev:mock` las respuestas del tutor son simuladas; no validan el contrato real con el
  LLM externo.
- Los headers de rol que inyecta el proxy (`STUDENT` / `PROFESSOR`) permiten probar
  endpoints protegidos por rol, pero **no son autenticación ni autorización real** y no
  deben tomarse como medida de seguridad.
- El login siempre pasa por el mock de auth (Identidad pendiente).
- Los desafíos e intentos que crea el launcher son descartables.
- El contenido que se ve en el IDE es una semilla del launcher, no contenido real del
  desafío en GitHub.

## Requisitos previos

- Node.js y npm instalados (ver `package.json` para las versiones recomendadas).
- Dependencias del FE instaladas, incluida la librería visual local `@2026-p4-fe/ui` (primero `npm run build` en `../ui-kit`, después `npm install`; ver el README).

- Puertos libres: `4200` (FE), `8001` (mock) y `8086` (BE).

## Cómo se usa

1. Levantá el backend de Desafíos prácticos en `:8086` con su proveedor Git configurado (ver la
   documentación del backend).
2. En otra terminal, levantá el mock de auth (necesario en los tres modos):

   ```bash
   npm run mock:auth
   ```

3. Elegí el modo:

   ```bash
   npm run dev          # backend real (incluye la evaluación), alumno
   npm run dev:mock     # tutor simulado, resto contra el backend real, alumno
   npm run dev:professor # backend real, identidad de profesor
   ```

4. Para el flujo de alumno: abrí el launcher en `http://localhost:8001/dev` y usá
   **Demo (algoritmo)**: reutiliza el desafío `demo-sum` y crea un intento nuevo para cada
   ejecución, y abre el IDE con un archivo semilla (inyectado por el launcher, no traído
   de GitHub) para editar, guardar, entregar y ver la nota.
5. Para el flujo de profesor: con `npm run dev:professor` levantado, ingresá directamente
   a `/challenges/practical/authoring`.

Credenciales del mock de auth: **usuario2@example.com / admin123**. El usuario que inicia
sesión en el mock no determina los headers de rol enviados al backend; esos los fija el
perfil (`dev`, `dev:mock` o `dev:professor`).

## Build y verificación

```bash
npm run build   # compila el frontend
npm run verify  # lint, formato y pruebas
```

## Referencia rápida

| Ruta                                                                  | `npm run dev`                                | `npm run dev:mock`               | `npm run dev:professor`       |
| --------------------------------------------------------------------- | -------------------------------------------- | -------------------------------- | ----------------------------- |
| `/api/users`                                                          | mock `:8001`                                 | mock `:8001`                     | mock `:8001`                  |
| `/api/practical-challenge` (intento, desafío, archivos, sync, submit) | backend `:8086` (`STUDENT`)                  | mock `:8001` → reenvía a `:8086` | backend `:8086` (`PROFESSOR`) |
| `/api/practical-challenge/engine/evaluate` (solo reintento manual)    | backend `:8086`                              | mock `:8001` → reenvía a `:8086` | backend `:8086`               |
| `/api/practical-challenge/attempts/{id}/correction`                   | backend `:8086`                              | mock `:8001` → reenvía a `:8086` | backend `:8086`               |
| `/api/practical-challenge/.../tutor/*`                                | backend `:8086`                              | mock `:8001` (simulado)          | backend `:8086`               |
| `/api/v1/dev/practical-attempt`                                       | llamado directo desde el launcher en `:8001` | igual                            | igual                         |
