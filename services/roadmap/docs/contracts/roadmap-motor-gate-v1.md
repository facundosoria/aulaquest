# Acta del contrato del Gate Roadmap ↔ Motor

| Dato | Valor |
|---|---|
| Tarea | T-15.5 — Acta y publicación OpenAPI; T-44.3 — `group_restricted` (v1.1); T6-HU48 — `challenge_id` y `attempt_type` (v1.2); restricciones `DATE` (v1.3); HT-31/T-31.1; HT-32/T-32.1; HT-20/T-20.1 (#9030, v1.6); #332 — `ai_allowed` (v1.8); #269 — ventana por desafío y `node_id` (v1.9); T-22.4 — scope del Gate (v1.10); dificultad dinámica (v1.12); examen sin vidas (v1.13); overrides de IA e ítems del nodo (v1.15); #396 — `course_section_id` (v1.16); #377 — `challenge_type` (v1.17); #443 — recuperación con cero vidas actuales (v1.18); #438 — intentos que no arriesgan una vida (v1.19); política de IA por nodo — `ai_policy` (v1.20) |
| Versión | **1.24 — Sprint 3** (1.23; 1.22; 1.21; 1.20; 1.19; 1.18; 1.17; 1.16; 1.15; 1.14; 1.13; 1.12; 1.11; 1.10; 1.9; 1.8; 1.7; 1.6; 1.5; 1.4; 1.3; 1.2; 1.1; 1.0) |
| Fecha | 2026-11-20 (v1.24; v1.19: 2026-11-08; v1.18: 2026-11-08; v1.17: 2026-11-07; v1.16: 2026-11-02; v1.15: 2026-10-31; v1.13: 2026-10-30; v1.12: 2026-10-27; v1.8: 2026-10-24; v1.7: 2026-10-23; v1.3: 2026-10-12; v1.2: 2026-10-11; v1.1: 2026-10-09; v1.0: 2026-09-26) |
| Estado | **Acordado por el equipo responsable de Roadmap; v1.10 exige `roadmap.gate.read` en el Gate, coordinado con Motor.** v1.19: campos de `next-attempt-stakes` tomados del contrato del Motor (tpi-engine-challenge#538, en su `develop`); el orden de su apertura se confirma con el equipo del Motor antes del despliegue (§5.1) |
| Equipos | Roadmap (Hoja de ruta) y Motor de Desafíos |

Este documento es la fuente vigente del contrato funcional del Gate de Roadmap. La política de elegibilidad
la define Roadmap; Motor consume la decisión y reenvía `reason` como texto.
La especificación ejecutable se publica también en `/v3/api-docs` y
[`docs/api_doc/swagger.json`](../api_doc/swagger.json).

## Historial de versiones

| Versión | Fecha | Cambio |
|---|---|---|
| 1.0 | 2026-09-26 | Contrato de Sprint 1: cinco motivos, orden de evaluación y degradación ante Accounting. |
| 1.1 | 2026-10-09 | T-44.3 (HU-44): se agrega el motivo `group_restricted` (§4 y §5), un `403` para la unidad cuya sección Courses no encuentra y el `503` cuando Courses no responde (§6). Cambio aditivo: no cambia la ruta, el envelope ni los motivos existentes. |
| 1.2 | 2026-10-11 | T6 (HU-48): el `data` del gate suma `challenge_id` y `attempt_type` (§3). Cambio aditivo: el Motor ignora los campos que no conoce; no cambia la ruta, el envelope, `eligible` ni `reason`. |
| 1.3 | 2026-10-12 | T-10.1 §3.6: se agrega el motivo `date_restricted` (§4 y §5) y el Gate evalúa las condiciones `DATE` de Courses. Cambio aditivo: en esa versión solo con el flag `ROADMAP_BY_GROUP_ENABLED` encendido (flag **retirado** en v1.11, ver más abajo); no cambia la ruta, el envelope, `eligible` ni ninguno de los motivos existentes. |
| 1.4 | Sprint 3 | HT-31/T-31.1: incorpora `origin_unavailable` para expresar una indisponibilidad de origen en las consultas funcionales del Gate. Reemplaza al `503` que antes devolvía el Gate cuando caían Accounting o Courses (DEC-003, falla cerrada): hoy el Gate responde `200` con `eligible=false` y `reason=origin_unavailable` (ver §6). |
| 1.5 | Sprint 3 | HT-32/T-32.1: incorpora `challenge_unavailable` cuando Motor dio de baja el desafío asociado al nodo. |
| 1.6 | 2026-10-23 | HT-20/T-20.1 (#9030): separa obligatoriedad de unidad y acceso al nodo. La obligatoriedad cuenta para completar la unidad; el Gate usa prerrequisitos explícitos para desbloquear nodos. No cambia ruta, envelope ni tipos de campo. |
| 1.7 | 2026-10-23 | DEC-019 formaliza la propiedad de Roadmap sobre la regla de elegibilidad y confirma que no requiere aprobación de implementación de Motor: el consumidor sigue reenviando `reason` como texto opaco y el contrato de cable permanece compatible. |
| 1.8 | 2026-10-24 | #332: el `data` suma `ai_allowed`, el permiso efectivo de IA del nodo (cohorte en Courses + marca del nodo). Cambio aditivo: no altera `eligible`, `reason`, `attempt_type` ni `custom_parameters`. Se agrega la consulta de autoría `GET /courses/{courseId}/nodes/{nodeId}/ai-policy`. |
| 1.9 | 2026-10-25 | #269: documenta el endpoint de ventana de fechas (§2.1), el `node_id` opcional y la semántica de `until`: se conserva el cierre global de sección/nodo aunque la unidad tenga condiciones por comisión. Aditivo: no modifica el endpoint ni el contrato del Gate. |
| 1.10 | 2026-10-25 | T-22.4: el Gate exige el scope `roadmap.gate.read` en la identidad de servicio. Motor ya lo solicita en su token técnico (`app.roadmap.scope`); ADMIN/GESTOR y el alumno-propio conservan sus rutas. |
| 1.11 | 2026-10-27 | Se elimina el flag `ROADMAP_BY_GROUP_ENABLED`: el control por comisión (`group_restricted`) y por fecha (`date_restricted`) queda siempre activo. No cambia ruta, envelope ni vocabulario. |
| 1.12 | 2026-10-27 | Dificultad dinámica: `custom_parameters.difficulty` opcional con la clave de `PAR-01` del nodo (incluidas claves custom). Aditivo: Motor actual lo ignora hasta aplicar la issue de el equipo del módulo. |
| 1.13 | 2026-10-30 | Examen sin vidas: `attempt_type` suma `EXAM` para los nodos de tipo examen, que se rinden siempre y para los que el Motor no reserva vida. Un examen deja de bloquearse con `no_lives`. Aditivo: no cambia la ruta, el envelope ni los demás motivos, y requiere que Motor cree el intento `EXAM` sin reservar vida. |
| 1.14 | 2026-10-30 | `ai_roles`: asistentes que pide el nodo (`TUTOR`, `CORRECTOR`); `null` = hereda los del desafío, lista vacía = ninguno. Aditivo: viaja también en `GET /courses/{courseId}/nodes/{nodeId}/ai-policy`, y el Motor lo ignora hasta que lo consuma. |
| 1.15 | 2026-10-31 | El nodo viaja con sus overrides de IA e ítems en `custom_parameters` (`uses_ai`, `ai_roles`, `items_allowed`), los de reintentos y tiempo dejan de reemplazarse por defaults locales, y se aclara que `attempt_type=LLM` designa el perfil de vidas que no consume una vida. `allowed_item_types` se **intersecta** con los efectos de la versión: sólo restringe, nunca amplía. Aditivo: no renombra ningún valor del vocabulario. |
| 1.16 | 2026-11-02 | #396: el `data` suma `course_section_id` (uuid, opcional), la sección de Cursos a la que está anclada la unidad del nodo; `null` en unidades manuales. Cambio aditivo e informativo: no altera `eligible`, `reason` ni ninguna regla. Lo usa el tutor para acotar el material a la unidad del desafío y a las anteriores. |
| 1.17 | 2026-11-07 | #377: el `data` suma `challenge_type` (`THEORETICAL`, `PRACTICAL` o `null`), la modalidad del desafío que abre el nodo, para que el alumno elija la pantalla del intento sin leer el desafío en el Motor. Solo la resuelve la consulta del alumno (`GET /courses/{courseId}/nodes/{nodeId}/eligibility`); en el gate del Motor viaja `null`. Un nodo de desafío la toma de su tipo; un examen la lee del catálogo del Motor. Cambio aditivo e informativo: no altera la decisión y, si el Motor no responde, viaja `null` (§3.5). |
| 1.18 | 2026-11-08 | [#443](https://github.com/2026-P4-BE/tpi-roadmap/issues/443): RECOVERY exige cero vidas totales al abrir. Con saldo positivo, incluso totalmente reservado, devuelve `lives_available` (§5). |
| 1.19 | 2026-11-08 | #438: un nodo `STANDARD` sin vidas libres deja de bloquearse con `no_lives` cuando su próximo intento no arriesga una vida. El gate del alumno, este gate y el mapa se lo preguntan al Motor (tpi-engine-challenge#538) y fallan cerrado; el progreso de la cohorte no pregunta (§5.1). |
| 1.20 | 2026-11-09 | Política de IA por nodo: el `data` suma `ai_policy` (`NONE`, `SOCRATIC_TUTOR`, `ASSISTED`, `AGENT`), calculada con el modo (`ai_mode`) y el nivel (`agent_level`) que el docente fija en el nodo (V104). Aditivo: `ai_allowed` no cambia de cálculo ni de semántica y el Motor que no conozca `ai_policy` la ignora. Nunca se omite; un nodo apagado, una cohorte sin IA o una política de Courses inaccesible dan `NONE`. |
| 1.21 | 2026-11-13 | IA por nodo, modelo heredar/override: `ai_policy` pasa a ser `null` cuando el nodo hereda (`uses_ai` nulo) y la cohorte permite IA; el Motor lo resuelve con el `tutor_mode` del desafío. Antes se derivaba `SOCRATIC_TUTOR`. Además, una aprobación del Gate con identidad de servicio registra que el alumno inició el nodo (tabla `node_attempt_started`, V109), lo que congela la IA del nodo. Compatible: un Motor que ignore el campo nulo cae a su propia regla; `ai_allowed`, `eligible` y `reason` no cambian. |
| 1.22 | 2026-11-13 | Query opcional `intent` en `GET /courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility`: `START` (valor por defecto si se omite, compatible hacia atrás) registra el inicio del intento al aprobar; `PREVIEW` es una consulta de solo lectura (p. ej. la política de ítems del alumno) y **nunca** registra ni congela la IA. El valor no distingue mayúsculas; un valor desconocido se trata como `PREVIEW` (no responde 400): el Gate no debe fallar ni bloquear a un alumno por un parámetro, y un error de tipeo nunca debe congelar un nodo por equivocación. Solo `START` (o ausente), identidad de servicio, `eligible=true` y nodo de desafío o examen registran. La decisión (`eligible`, `reason`, campos) es idéntica con cualquier `intent`. |
| 1.24 | 2026-11-20 | Consistencia de excepciones por alumno: progreso, calendario, próximos desafíos, disponibilidad obligatoria y consulta por lote de intentos gratuitos aplican la misma fila viva que el Gate. No cambia el wire ni se levantan restricciones de Courses. |
| 1.23 | 2026-11-13 | Excepciones por alumno: el `data` suma `student_exception` (`available_until` y `allowed_retries` de la excepción viva del alumno en el nodo, o `null`) y `effective_until` (fin efectivo de la ventana del alumno, o `null` = sin cierre). Con excepción con fin propio, ese fin reemplaza al corte de sección y nodo; con intentos permitidos propios, `custom_parameters.allowed_retries` los toma (reemplazan los del nodo, no se suman). Cambio aditivo en ambas rutas de eligibility (§3.6). |

Desde la v1.11 el control por comisión y por fecha (v1.1 y v1.3) está siempre activo; ya no hay flag
que lo apague. La v1.2 es aditiva para todos los
consumidores: agrega dos campos al `data` y no altera la decisión funcional.

## 1. Objetivo y ownership

Motor consulta el Gate antes de crear un intento. Roadmap evalúa únicamente si el alumno puede
iniciar el nodo y no crea intentos ni modifica progreso. Único efecto (v1.21): cuando el Gate
**aprueba** (`eligible=true`) una consulta con identidad de servicio sobre un nodo de desafío o
examen, Roadmap deja registrado, de forma idempotente (una fila por nodo y alumno, también en
reintentos y recuperación), que el alumno inició ese nodo; eso congela la IA del nodo (ver
[`roadmap-node-ai-policy.md`](roadmap-node-ai-policy.md) §6). El registro es de mejor esfuerzo: si
falla, se loguea y la respuesta del Gate no cambia. Con `?intent=PREVIEW` (consulta de solo lectura, v1.22) no se registra nada; sin `intent` equivale a `START`. La consulta del alumno (`/courses/{courseId}/nodes/{nodeId}/eligibility`)
y la de una persona nunca registran.

Una respuesta `eligible=true` termina la participación de Roadmap en el inicio. El flujo posterior
es responsabilidad exclusiva de Motor y Accounting:

```text
Motor → ATTEMPT_INIT → Accounting
      → reserva vida/ítems
      → RESERVATION_CREATED o RESERVATION_REJECTED
```

Roadmap no reserva vidas o ítems, no participa de Hold/Commit/Release, no envía equipamiento a
Motor y no interviene en `challenges.reservations` ni `accounting.holds`. Esta acta no define ni
implementa los payloads o el transporte de ese flujo posterior.

## 2. Endpoint e identidad

```http
GET /api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility
```

- `courseId`, `studentId` y `nodeId` son UUID.
- `studentId` es un dato funcional del path; no viaja en `X-User-Id`.
- La llamada es servicio a servicio mediante API Gateway.
- Roadmap confía en la identidad de servicio validada e inyectada por Gateway y no parsea el JWT.
- El Gate exige el scope `roadmap.gate.read`. Motor ya lo solicita en su token técnico
  (`app.roadmap.scope=roadmap.gate.read`); el `serviceId` nominal queda como dato informativo.
- Las credenciales nominales de Motor las emite Users/Gateway; esta acta no las inventa.

### 2.1 Endpoint de ventana de fechas (v1.9)

```http
GET /api/roadmap/courses/{courseCohortId}/challenges/{challengeId}/window?node_id={nodeId}
```

- `courseCohortId` y `challengeId` son UUID; `node_id` es opcional y también UUID.
- Lo consume Motor como servicio con el scope `roadmap.restrictions.read` (o un profesor/admin de la
  cohorte) a través del Gateway.
- Sin `node_id`, resuelve el primer nodo del roadmap principal. Si el desafío está vinculado a más de
  un nodo de la cohorte, usa ese nodo y registra un warning; el llamante puede eliminar la ambigüedad
  enviando `node_id`.
- Con `node_id`, exige que el nodo exista, tenga ese desafío y pertenezca a la cohorte pedida. Si no,
  responde `404` Problem Details con código `ROADMAP_NODE_NOT_FOUND`. Sin `node_id`, un desafío sin
  nodo en la cohorte responde el mismo `404` con el `challengeId` como parámetro.
- `from` (inclusivo) y `until` (exclusivo) son ISO-8601 en UTC y pueden ser `null` (extremo abierto).
  `until` indica el momento desde el cual nadie de la cohorte puede iniciar un nuevo intento.
- El cierre global de sección/nodo se conserva aunque la unidad tenga condiciones `GROUP`: esas
  condiciones se evalúan por alumno en el Gate (§5) y no anulan el `until` de la unidad. Con una
  condición `ANY` que combina comisión y fechas, Courses no impone un cierre global y se conserva el
  `until` propio de la sección o del nodo; `until` es `null` solo si el roadmap tampoco tiene cierre.
- La consulta es de solo lectura: no crea intentos ni modifica progreso.

## 3. Respuesta exitosa

El endpoint conserva el envelope global de Roadmap. Respuesta habilitada (se muestran solo algunos campos de `custom_parameters`/IA por brevedad; ver las tablas siguientes para el conjunto completo, que incluye `custom_parameters`, `ai_policy` y `ai_roles`):

```json
{
  "data": {
    "eligible": true,
    "reason": null,
    "challenge_id": "3f2504e0-4f89-11d3-9a0c-0305e82c3301",
    "attempt_type": "NORMAL",
    "is_mandatory": true,
    "course_cohort_id": "8c8b51c8-3b4d-4aeb-b86f-023fc6e7c12d",
    "is_exam": false,
    "ai_allowed": false,
    "course_section_id": "b1e2c3d4-0005-4a00-8000-000000000005",
    "challenge_type": null
  },
  "message": null,
  "success": true,
  "timestamp": "2026-09-26T18:00:00Z"
}
```

Respuesta con bloqueo funcional:

```json
{
  "data": {
    "eligible": false,
    "reason": "no_lives",
    "challenge_id": "3f2504e0-4f89-11d3-9a0c-0305e82c3301",
    "attempt_type": "NORMAL",
    "is_mandatory": true,
    "course_cohort_id": "8c8b51c8-3b4d-4aeb-b86f-023fc6e7c12d",
    "is_exam": false,
    "ai_allowed": false
  },
  "message": null,
  "success": true,
  "timestamp": "2026-09-26T18:00:00Z"
}
```

Los bloqueos funcionales responden HTTP 200. Cuando `eligible=true`, `reason` siempre es `null`.

### 3.1 Campos `challenge_id` y `attempt_type` (v1.2)

Además de `eligible` y `reason`, y con el mismo casing `snake_case`, el `data` incluye:

| Campo | Tipo | Descripción |
|---|---|---|
| `challenge_id` | UUID o `null` | Desafío del Motor asociado al nodo. Es `null` cuando el nodo no tiene desafío (por ejemplo, `CONTENT` o `UNIT`). |
| `attempt_type` | `NORMAL`, `LIVES`, `LLM` o `EXAM` | Tipo de intento derivado del nodo: un nodo de tipo examen es `EXAM` y se rinde siempre, sin vida y sin bloquearse por vidas; el Motor no le reserva vida. En los demás nodos sale de `node.livesPolicy`: `STANDARD → NORMAL`, `RECOVERY → LIVES`, `LLM → LLM`. `LLM` es el perfil de vidas que no consume una vida; **no** indica que el desafío sea asistido por IA (eso viaja aparte, en `llm_allowed`). |

Campos del nivel superior de `data` que completan la respuesta (`GateDtos.GateEvaluation`, siempre presentes):

| Campo | Tipo | Descripción |
|---|---|---|
| `eligible` | booleano | Decisión. |
| `reason` | texto o `null` | Motivo del bloqueo (§4); `null` con `eligible=true`. |
| `is_mandatory` | booleano | Si el nodo es obligatorio en ese curso; el Motor lo usa para el fallback de monedas y el flag `mandatory` de `CHALLENGE_COMPLETED`. |
| `course_cohort_id` | UUID | Cohorte autorizada por Roadmap para la evaluación. |
| `is_exam` | booleano | `true` si el nodo es de tipo examen. |
| `custom_parameters` | objeto o `null` | Parámetros efectivos del nodo (§3.3). |
| `ai_allowed`, `ai_policy`, `ai_roles` | - | Política de IA del nodo (§3.2, §3.2.1). |
| `course_section_id`, `challenge_type` | UUID / texto o `null` | Informativos (§3.4, §3.5). |

Ambos campos acompañan a `eligible` tanto en las respuestas habilitadas como en los bloqueos funcionales.
Son **aditivos**: un consumidor que no los conozca los ignora y la decisión funcional (`eligible`,
`reason`) no cambia. `challenge_id` y `attempt_type` no reservan vidas ni crean intentos; solo informan
al Motor qué desafío y qué clase de intento corresponde al nodo consultado.

`LLM` describe **qué** intento se crea (uno que no consume una vida), no **por qué**: recuperación y
examen también se inician sin vidas. El vocabulario completo es `NORMAL | LIVES | LLM | EXAM` desde la
v1.15: `EXAM` lo emite Roadmap para el nodo de examen (lo rinde siempre y no reserva vida) y sigue
mandando además su marca `is_exam` en `custom_parameters` (§3.3) para un Motor que todavía no conozca
el tipo.

### 3.2 Campo `ai_allowed` (v1.8)

| Campo | Tipo | Descripción |
|---|---|---|
| `ai_allowed` | booleano | Permiso efectivo de IA del nodo. Es `true` si la cohorte tiene `ai_enabled=true` en Courses **y** el nodo no la apaga: `uses_ai=true` o `null` (heredar) la habilitan, `uses_ai=false` explícito la apaga. Solo un desafío o un examen pueden reclamarla. |
| `ai_roles` | lista o `null` | Asistentes que pide el nodo (`TUTOR`, `CORRECTOR`). Siempre viaja: `null` = hereda los del desafío; lista vacía = ninguno. |

- **Nunca se omite.** Para un nodo y una cohorte válidos siempre viaja un booleano explícito.
- **Política ausente o inaccesible = `false`.** Si Courses no responde, el campo queda en `false` y la
  decisión funcional (`eligible`, `reason`) no cambia: la IA se deniega, el intento no se bloquea.
- **No viaja en `custom_parameters`:** el permiso efectivo es una política de plataforma, no un
  parámetro configurable. Lo que sí viaja en `custom_parameters` es la configuración del nodo que lo
  origina (`uses_ai`, `ai_roles`, §3.3); Motor combina ambos y nunca reemplaza `ai_allowed` con lo que
  mande el navegador.
- **Owner del dato:** Courses es dueño de `ai_enabled`; Roadmap es dueño de `uses_ai`. Roadmap combina
  ambos y es el único que responde el permiso efectivo.
- **Frescura:** Roadmap cachea `ai_enabled` por cohorte (`COURSES_AI_POLICY_CACHE_TTL`, 60 s por defecto);
  un cambio de política se aplica como máximo al vencer ese TTL.
- **Uso del Motor:** al abrir un intento que no consume vidas (`LLM`), el Motor aplica
  `AttemptOpeningRules.requireCategoryAllowed`, que exige las tres condiciones: `llm_allowed=true` en la
  versión fijada del desafío, IA habilitada en la cohorte y que el nodo no la apague
  (`ai_allowed != false`). Un `ai_allowed=false` nunca se compensa con un valor enviado por el navegador
  ni con `custom_parameters.uses_ai`. Resultados: cohorte sin IA o nodo apagado → no hay intento LLM;
  `llm_allowed=false` en la versión → no hay intento LLM aunque la cohorte la habilite; las tres en
  `true` → el intento abre con IA.
- **Consulta de autoría:** el flujo de creación/edición consulta
  `GET /api/roadmap/courses/{courseId}/nodes/{nodeId}/ai-policy`, documentado en
  [`roadmap-node-ai-policy.md`](roadmap-node-ai-policy.md). No requiere `studentId` ni evalúa elegibilidad.


### 3.2.1 Campo `ai_policy` (v1.20)

| Campo | Tipo | Descripción |
|---|---|---|
| `ai_policy` | enum o `null` | `NONE`, `SOCRATIC_TUTOR`, `ASSISTED` o `AGENT` cuando el nodo fija su propia política (override); `null` (la clave viaja con valor nulo) = el nodo **hereda** y el Motor resuelve con el tutor del desafío (v1.21). |

Regla del nodo (se aplica sobre el `ai_allowed` ya calculado, sin modificarlo):

| Condición | `ai_policy` |
|---|---|
| `ai_allowed=false` (cohorte sin IA, `uses_ai=false`, nodo que no es desafío, Courses sin respuesta) | `NONE` |
| `uses_ai` nulo (hereda) y `ai_allowed=true` | `null`: Roadmap no deriva ninguna política (v1.21) |
| `ai_mode=TUTOR` | `SOCRATIC_TUTOR` |
| `uses_ai=true` sin `ai_mode` (nodo anterior a V104) | `SOCRATIC_TUTOR` |
| `ai_mode=AGENT` y `agent_level=ASSISTED` | `ASSISTED` |
| `ai_mode=AGENT` y `agent_level=AGENTIC` | `AGENT` |

- **Regla efectiva en el Motor:** `ai_policy` del nodo si viene, y si no el `tutor_mode` del desafío. Con
  `ai_allowed=false` no hay IA aunque el desafío defina un tutor.

- **Falla cerrada:** si Courses no responde, `ai_allowed=false` y `ai_policy=NONE`; la decisión
  funcional (`eligible`, `reason`) no cambia.
- `ai_mode` y `agent_level` los fija el docente con `PATCH /nodes/{nodeId}/ai` (ver
  [`roadmap-node-ai-policy.md`](roadmap-node-ai-policy.md)). Describen CÓMO ayuda el tutor; los
  asistentes que existen siguen en `ai_roles`.

### 3.3 `custom_parameters`: overrides del nodo (v1.15)

`data.custom_parameters` es `null` solo cuando la decisión no pasó por el resolver (por ejemplo, un
bloqueo de lectura). En una respuesta del Gate viaja siempre, con `null` explícito en cada campo sin
override:

| Campo | Tipo | Semántica |
|---|---|---|
| `allowed_retries` | entero o `null` | Override del nodo, acotado por el tope PAR-13 de la cohorte. Sin override propio viaja **`null`** y decide la versión anclada del desafío; el Motor aplica PAR-13 como techo aparte (`Math.min`), así que el techo nunca reemplaza al valor del desafío. El nodo sólo manda un número cuando pide un valor propio, y ese valor se acota a PAR-13 cuando la cohorte lo informa. |
| `time_limit_minutes` | entero o `null` | Override del nodo. `null` = decide el desafío. |
| `allowed_item_types` | lista o `null` | Override de ítems del nodo (`ABSORB_FAILURE`, `XP_MULTIPLIER`, `COIN_MULTIPLIER`). Se **intersecta** con los efectos de la versión anclada: el nodo sólo puede restringir, nunca habilitar un efecto que la versión no permita. `null` = hereda el desafío; `[]` = no se permite ningún ítem. |
| `is_exam` | booleano | `true` solo para `NodeType.EXAM`. Se deriva del tipo y no tiene columna propia. |
| `difficulty` | texto o `null` | Clave de dificultad de PAR-01 del nodo (incluye claves custom). `null` = decide el desafío. |
| `uses_ai` | booleano o `null` | Marca de IA del nodo: `true` la habilita, `false` la apaga, `null` = hereda la del desafío. |
| `ai_roles` | lista o `null` | Asistentes que el nodo habilita (`TUTOR`, `CORRECTOR`). `[]` = ninguno; `null` = hereda los del desafío. |
| `items_allowed` | booleano o `null` | Bandera de plataforma sobre el uso de ítems en el intento: `false` lo apaga, `null` = hereda el del desafío. Roadmap todavía no la persiste por nodo, así que **hoy siempre viaja `null`**; el override de ítems del nodo es `allowed_item_types`. |

Precedencia (v1.15):

1. Los overrides del nodo ganan sobre la **versión anclada del desafío** en Motor.
2. Los overrides del nodo **nunca** ganan sobre los límites de la cohorte ni sobre las claves PAR:
   `allowed_retries` se acota al tope PAR-13 y el XP base sigue saliendo de PAR-01.
3. Roadmap ya no completa los parámetros con sus defaults locales: un nodo sin override de tiempo o de
   reintentos viaja con `null` y el desafío conserva su valor. El techo PAR-13 no viaja como valor del
   nodo: el Motor lo aplica aparte con `Math.min` sobre la versión anclada, así que un desafío con 1
   reintento y PAR-13=3 sigue abriendo con 1, no con 3.

Ítems (v1.15): `allowed_item_types` es el override de ítems del nodo y se **intersecta** con los
efectos de la versión fijada, nunca los reemplaza: el intento reserva únicamente los efectos que
habilitan **ambos**, así que un nodo mal configurado sólo puede restringir más. `null` hereda los
efectos del desafío y `[]` prohíbe todos los ítems del intento. `items_allowed` no compite con esa
lista: es una bandera de plataforma que Roadmap no persiste por nodo y que hoy viaja siempre `null`;
`false` apaga los ítems y `true` nunca habilita uno que la versión no permita. La garantía de «sólo
restringir» es la misma que publica el contrato de elegibilidad (`docs/contracts/roadmap-eligibility.yaml` del repo **`tpi-engine-challenge`**, versión 1.4.0),
que es el que aplica el Motor.

Los tres campos nuevos son **aditivos**: un consumidor que no los conozca los ignora y sigue aplicando
la versión fijada del desafío. `ai_allowed` (§3.2) conserva su semántica: es el permiso efectivo de la
plataforma, no se reemplaza con `uses_ai` y sigue denegando la IA aunque el nodo la habilite.

### 3.4 Campo `course_section_id` (v1.16)

| Campo | Tipo | Descripción |
|---|---|---|
| `course_section_id` | uuid o `null` | Sección de Cursos a la que está anclada la unidad del nodo (`section.course_section_id`). `null` si la unidad es manual de Roadmap. |

- **Solo informativo:** no interviene en ninguna regla de elegibilidad y viaja también en las decisiones bloqueadas.
- **Alcance:** la misma respuesta de `GET /courses/{courseId}/nodes/{nodeId}/eligibility` (consulta del alumno) también lo incluye.

### 3.5 Campo `challenge_type` (v1.17)

| Campo | Tipo | Descripción |
|---|---|---|
| `challenge_type` | `THEORETICAL`, `PRACTICAL` o `null` | Modalidad del desafío que abre el nodo. Un nodo `THEORETICAL_CHALLENGE` o `PRACTICAL_CHALLENGE` la toma de su tipo, tenga o no el desafío vinculado, y también cuando es de recuperación (rota entre desafíos de su mismo tipo). Un nodo `EXAM` no la lleva en su tipo: Roadmap la lee del catálogo del Motor (`GET` del desafío por id). `null` en una lectura, en un examen sin desafío o si el Motor no informó la modalidad. |

- **Solo para el alumno:** la resuelve únicamente `GET /courses/{courseId}/nodes/{nodeId}/eligibility`, la consulta
  del alumno con su sesión. En el gate servicio-a-servicio de este documento viaja siempre `null`: el Motor ya
  conoce la modalidad de su desafío, y leerla para un examen volvería a llamarlo mientras espera esta respuesta.
- **Uso:** el front del alumno elige con este campo la pantalla del intento (teórico o práctico) sin
  leer el desafío, que en el Motor es una lectura de staff (`engine-challenge.challenge.read`).
- **Informativo:** no cambia `eligible`, `reason`, `attempt_type` ni `is_exam`. Cualquier falla del Motor
  (caído o con una respuesta inesperada) no bloquea el intento: el campo viaja `null` y el front no adivina.
- **Costo:** solo un examen con desafío consulta el Motor, y solo al armar una decisión: un nodo apagado
  (`403`) no paga la lectura.
- **Aditivo:** un consumidor que no lo conozca lo ignora.

### 3.6 Excepciones por alumno: `student_exception` y `effective_until` (v1.23)

Roadmap es el dueño de la excepción (`student_node_exception`, endpoints `/api/roadmap/nodes/{nodeId}/student-exceptions`
del profesor). El gate la lee por (nodo, alumno) en ambas rutas de eligibility.

| Campo | Valor | Regla |
|---|---|---|
| `student_exception` | `{ "available_until": Instant\|null, "allowed_retries": int\|null }` o `null` | `null` si no hay fila viva para el (nodo, alumno). Solo trae los dos valores que deciden ventana y reintentos: la nota y la auditoría no viajan. |
| `effective_until` | `Instant` (ISO-8601 UTC con `Z`) o `null` | `available_until` si la excepción lo trae; si no, el corte de sección y nodo que usa `DATE_RESTRICTED`. `null` = sin cierre. Se informa siempre, con o sin excepción. |

Reglas:

- Con `available_until` no nulo, la ventana del alumno es `available_until` **en lugar de** la intersección de sección y
  nodo. La ventana local efectiva queda `(from=null, until=available_until)`, conservando la semántica existente del Gate.
  Se reemplazan ambos extremos locales; las ventanas remotas de Courses se siguen evaluando y pueden impedir la apertura.
  Un `available_until` más corto que la sección la restringe cuando vence.
- Con `available_until` nulo, la ventana sigue siendo la de sección y nodo.
- `custom_parameters.allowed_retries` toma el valor de la excepción si no es nulo; si no, el del nodo (como antes).
- El resto de los motivos no cambia: curso archivado, no matriculado, prerrequisitos y restricción por comisión siguen igual.
- Sin fila viva, el bloque es `null` y el Motor hace lo de hoy.
- Desde v1.24, progreso del alumno, calendario, próximos desafíos y disponibilidad obligatoria leen la misma excepción
  viva por cohorte, alumno y nodo. Una excepción revocada deja de aplicarse en la siguiente lectura.
- La consulta al Motor de intentos sin riesgo de vida usa el mismo `allowed_retries` individual del Gate; reemplaza
  el valor del nodo, no se suma ni se comparte con otros nodos que usen el mismo desafío. El Motor sigue aplicando PAR-13.
- La excepción no evita archivo, falta de matrícula, nodo apagado, borrador, comisión ajena, restricciones de Courses,
  prerrequisitos ni la regla de vidas. Un nodo completado mantiene su estado en el progreso y calendario.
- Guardar o revocar una excepción solicita el recálculo de disponibilidad después del commit, mediante el mecanismo
  existente. No se crea un topic ni evento externo nuevo.

Ver [Acceso y progreso del alumno](../STUDENT-ACCESS-PROGRESS.md) para límites, carga por lote y pruebas.

Los endpoints del profesor (`GET`, `PUT` y `DELETE` bajo `/nodes/{nodeId}/student-exceptions[/{studentId}]`) usan el
mismo guard que `PUT /nodes/{nodeId}` (`roadmap.graph.write`, dueño de la cohorte). El `PUT` responde 400 si ambos
valores son nulos o si `available_until` no es futuro, y 422 si el alumno no está en la cohorte. La baja es lógica e
idempotente.

## 4. Vocabulario (v1.1)

`reason` admite exclusivamente:

| Valor | Condición |
|---|---|
| `not_enrolled` | El alumno no tiene matrícula activa en el curso-cohorte. |
| `course_archived` | El curso o roadmap está archivado. |
| `content_not_read` | Motivo histórico conservado por compatibilidad; desde v1.6 no se emite solo porque quede contenido obligatorio de la unidad sin leer. |
| `prerequisite_pending` | No se cumplen los prerrequisitos AND/OR del nodo. |
| `unit_prerequisite_pending` | No se cumplen los prerrequisitos explícitos de la unidad. |
| `no_lives` | Un nodo `STANDARD` no tiene vidas libres disponibles. Un nodo de tipo examen nunca se bloquea con este motivo. Desde la v1.19, tampoco se bloquea un nodo cuyo próximo intento no arriesga una vida (§5.1). |
| `group_restricted` | **v1.1.** La unidad del nodo está limitada a comisiones a las que el alumno no pertenece. |
| `date_restricted` | **v1.3.** La unidad del nodo tiene una condición `DATE` que no se cumple en el instante de la consulta (acta T-10.1 §3.6). |
| `origin_unavailable` | **v1.4.** No hay información vigente de un origen externo requerido por la evaluación (Accounting, Courses o la consulta `next-attempt-stakes` del Motor caídos o sin respuesta). Se responde `200` con `eligible=false`, no un `503` (§6). |
| `challenge_unavailable` | **v1.5.** El desafío asociado dejó de estar disponible en Motor. |
| `lives_available` | El nodo de recuperación exige `currentLives == 0`. Con vidas actuales, aunque todas estén reservadas, se bloquea. |

El vocabulario sigue siendo cerrado: Roadmap no emite ningún valor fuera de esta tabla. `content_not_read`
se conserva para compatibilidad de lectura, pero desde v1.6 la obligatoriedad no es una condición implícita
de acceso a desafíos. El Motor trata `reason` como texto y reenvía el motivo recibido (§9).

Los valores históricos `recovery_pending` y `already_passed` quedan retirados del contrato activo.
Roadmap no sustituye ninguno de ellos por otra razón. Haber completado el nodo no agrega un
bloqueo del Gate: Motor es responsable del ciclo de vida de intentos y reintentos.

## 5. Orden y reglas funcionales

Roadmap devuelve el primer bloqueo aplicable en este orden:

1. `course_archived`;
2. `not_enrolled`;
3. `group_restricted` o `date_restricted` (v1.1/v1.3, restricción de la unidad; siempre activas desde la v1.11, sin flag);
4. `unit_prerequisite_pending` (regla explícita de la unidad);
5. `prerequisite_pending` (regla explícita del nodo);
6. `no_lives` o `lives_available` según la política de vidas del nodo.

Excepción de entrada puntual: un nodo cuya regla vigente consiste exactamente en una hoja activa
de nodo de otra unidad raíz puede admitir al alumno que ya superó esa hoja aunque la unidad siga
bloqueada. Cuando esa hoja está satisfecha, `unit_prerequisite_pending` no se emite para ese nodo;
la excepción no abre la unidad ni habilita sus nodos hermanos. El carácter cross-unit se determina
por la unidad raíz actual y por la forma actual de la regla, no por una causa de acceso persistida;
esto solo describe la decisión de entrada al nodo. Para mantener la unidad abierta a sus hermanos,
`gapOf` sí consulta la marca persistida `entered_via_cross_unit_exception`: un completado marcado
como excepción no abre la unidad. La marca se conserva aunque el docente cambie después la regla
del nodo; no se recalcula retroactivamente.

Desde v1.6, la marca de obligatoriedad define qué nodos cuentan para completar una unidad; no crea una
dependencia implícita entre nodos. Si una lectura debe desbloquear un desafío, el profesor configura ese
nodo de contenido como prerrequisito. Una lectura satisface un prerrequisito de tipo `CONTENT`; la
finalización de un desafío satisface un prerrequisito de desafío. El progreso obligatorio de unidad se
consulta por separado mediante `SectionReadingProgressService` (HU-19/T-19.1, #4282).

La restricción de la unidad se evalúa antes que las condiciones de progreso, para no revelar lecturas
ni prerrequisitos de una unidad a la que el alumno no accede, y después de la matrícula: sin matrícula
activa la respuesta es `not_enrolled` y no se consultan comisiones ni fechas.

Regla de `group_restricted` y `date_restricted` (HU-44, T-44.3; T-10.1 §3.6):

- Se consideran **todas** las comisiones del alumno, no la que tenga elegida en el frontend: el
  Motor no envía comisión.
- Una unidad sin condiciones en su sección de Courses, o sin sección asociada, es general
  y no bloquea. Una cohorte sin comisiones se comporta como en la v1.0.
- La restricción de la **sección** se evalúa primero y la de la **actividad/nodo** después (acta
  T-10.1 §3.6). El nodo se mapea a `courseActivityId` por su `content_id`; un nodo sin actividad
  vinculada no suma una segunda restricción.
- Una unidad o actividad con condiciones `GROUP` exige pertenecer a alguna de esas comisiones; con
  operador `ALL`, a todas (acta T-10.1 §4). La regla es la de `GroupVisibilityRules`, la misma de la
  vista por comisión.
- Las condiciones `GROUP` y `DATE` se combinan con el **mismo operador** `ALL`/`ANY` de la unidad
  (acta T-10.1 §4): `ALL` exige cumplirlas todas y `ANY` alcanza con una.
- Una condición `DATE` se cumple con **apertura inclusiva y cierre exclusivo**, en la zona
  configurada (`app.clients.course-restrictions.date-zone`, default `America/Argentina/Buenos_Aires`,
  acta T-10.1 §3.6); un extremo ausente es abierto. Una fecha-hora **sin offset** se asume en esa
  zona. Un **cierre con fecha sola** abarca ese día completo: el fin exclusivo se corre al día
  siguiente. Una ventana **vacía o invertida** (`from >= until`) se informa como indisponibilidad
  (en el Gate, `origin_unavailable`; en los endpoints de ventana, `503`), nunca como un bloqueo permanente.
- La restricción `DATE` aplica también a la **lectura** de un nodo de contenido: un contenido fuera
  de su ventana no se puede leer antes de tiempo (mismo `date_restricted`).
- Cuando la unidad queda bloqueada, un incumplimiento `DATE` informa `date_restricted`; si ninguna
  condición `DATE` falla, informa `group_restricted`. Las condiciones `SECTION_COMPLETED` siguen sin
  evaluarse en el Gate.

La evaluación de prerrequisitos reutiliza `PrerequisiteService`; el controller no implementa
AND/OR. El resumen de lectura obligatoria de unidad reutiliza `SectionReadingProgressService`, sin
convertirse en un gate implícito de los nodos de esa unidad.

Para vidas, Roadmap consulta `InventoryClient` y trabaja con:

```text
freeLives = currentLives - reservedLives
```

- `STANDARD` con `freeLives <= 0`: `eligible=false`, `reason=no_lives`, salvo cuando el Motor confirma que el próximo intento no arriesga una vida (§5.1).
- `RECOVERY` consulta las vidas de Accounting y solo se habilita si `currentLives == 0`
  y cumple las demás condiciones del gate (#443). Las reservas no se restan para esta regla.
  Por ejemplo, con `currentLives = 2` y `reservedLives = 2`, responde `lives_available`
  aunque `freeLives = 0`.
- El chequeo de recuperación se hace al abrir. Si el alumno llega al máximo durante el
  intento, Accounting aplica el tope al liquidarlo.
- Un nodo de tipo examen se rinde siempre: no se bloquea por vidas y su `attempt_type` es `EXAM` (v1.13).
- La elegibilidad no reserva ni consume vidas.

### 5.1 Intentos que no arriesgan una vida (v1.19)

Un intento `NORMAL` arriesga una vida solo cuando ya no entra en los reintentos (`attempt_number >= 1 + effective_retries`)
y el alumno todavía no aprobó el desafío; los anteriores son los "intentos que no consumen vidas" de la introducción.
Solo el Motor sabe en qué intento está el alumno, así que Roadmap se lo pregunta. Esta regla siempre está activa:

| Consulta | Nodo `STANDARD` con `freeLives <= 0` |
|---|---|
| Del alumno (`GET /courses/{courseId}/nodes/{nodeId}/eligibility`) y este gate (servicio-a-servicio) | Pregunta al Motor (`POST /api/engine-challenge/courses/{courseId}/students/{studentId}/next-attempt-stakes`). `life_at_stake: false` habilita el nodo; `true` o `null` lo dejan en `no_lives`. Si el Motor no responde, el motivo es `origin_unavailable`, como cualquier origen caído (DEC-003). Si igual se abre un intento que arriesga una vida, Accounting rechaza la reserva (`409 INSUFFICIENT_LIVES`). |
| Mapa del progreso del alumno | La misma pregunta, por lote. `false` habilita el nodo; `true`, `null` o una falla del Motor lo dejan en `no_lives`. |
| Progreso de la cohorte (`GET /courses/{courseId}/progress`) | No pregunta: serían llamadas al Motor por cada alumno de la página. El nodo sigue en `no_lives`. |

Las consultas individual y por lote incluyen `organization_id` como query parameter, obtenido del
`OrganizationContext` de la petición de Roadmap. El Gateway elimina `X-Organization-Id` para tokens de servicio; por eso
Roadmap debe propagar `?organization_id=` explícitamente al Motor.

- Un intento activo se reanuda y no arriesga una vida nueva: el Motor responde `false` y el alumno puede volver a él.
- El mapa pregunta solo por los nodos que quedarían bloqueados únicamente por vidas, en una consulta de a 100 y fuera de la
  transacción del progreso. Nodos con el mismo desafío y los mismos reintentos comparten la pregunta.
- El gate y el lote del mapa usan breakers distintos (`motor-attempt-stakes` y `motor-attempt-stakes-batch`): un lote
  lento no corta el gate.
- El Motor llama a este gate antes de crear el intento y solo si no hay uno activo para retomar
  (`AttemptOpeningService.start` en tpi-engine-challenge: `findCurrent` → `checkEligibility` → `requireOpeningRules`),
  así que la consulta de vuelta no ve un intento propio en curso ni espera por sus filas. Es una lectura de ese repo:
  hay que confirmarlo con el equipo del Motor antes del despliegue, y si cambia el orden queda el `409` de Accounting.
- La consulta de vuelta tiene un timeout de 2 s (`MOTOR_ATTEMPT_STAKES_TIMEOUT`) dentro del presupuesto de la pata
  Motor → Roadmap: un Motor lento convierte un gate respondible en `origin_unavailable`.
- Campos y semántica según el contrato del Motor (`docs/integration/next-attempt-stakes.md` del repo **`tpi-engine-challenge`**, tpi-engine-challenge#538; ese archivo no se encontró en el checkout local de `tpi-engine-challenge/engine` al redactar esto: **pendiente de confirmar** su ubicación con el equipo del Motor):
  pedido `{challenges: [{challenge_id, allowed_retries}]}`, de 1 a 100 entradas, una respuesta por entrada (también los
  duplicados) en el orden del pedido, `data.challenges[].{challenge_id, life_at_stake}`; `allowed_retries: null` deja a
  cargo la versión anclada con el tope PAR-13; `life_at_stake: null` para un desafío desconocido, que no se puede abrir
  o de una serie antigua sin reintentos congelados.
- Lo que se manda como `allowed_retries` es el mismo valor que este gate pone en `custom_parameters.allowed_retries`,
  para que la respuesta coincida con lo que el Motor decide al abrir.
- La consulta se realiza cuando quedan cero vidas libres y el nodo es un desafío `STANDARD`. Si falta el cliente, el
  contexto de organización, el token o la respuesta del Motor, se falla cerrado: el gate informa
  `origin_unavailable` y el mapa mantiene `no_lives`. El scope técnico requerido es
  `engine-challenge.attempt.stakes.read`.
Con las demás condiciones del gate cumplidas y para un intento que requiere vidas en
`STANDARD`, estos son los resultados esperados:

| `currentLives` | `reservedLives` | `freeLives` | `STANDARD` | `RECOVERY` |
| --- | --- | --- | --- | --- |
| 2 | 0 | 2 | Habilitado | `lives_available` |
| 2 | 1 | 1 | Habilitado | `lives_available` |
| 2 | 2 | 0 | `no_lives` | `lives_available` |
| 0 | 0 | 0 | `no_lives` | Habilitado (`LIVES`) |

El prechequeo del alumno y la consulta del Motor aplican la misma condición de
saldo para `RECOVERY`. Con un saldo positivo devuelven `eligible=false`,
`reason=lives_available` y `attempt_type=LIVES`. Con saldo cero y los demás
requisitos cumplidos, devuelven `eligible=true` y `attempt_type=LIVES`.
La consulta de progreso refleja ese mismo bloqueo en `block_reason`. La proyección
`recovery_pending` de progreso y salud usa también cero vidas totales y se
actualiza al procesar movimientos de Accounting. La decisión al abrir la toma el Gate.

## 6. Degradación y errores reales

**Un origen caído no es un `503` del Gate.** Si Accounting, Courses o la consulta de vidas al Motor
(`next-attempt-stakes`, §5.1) no responden y no hay dato vigente, `GateService` captura el `503`
(`ApiException` con `SERVICE_UNAVAILABLE`, por ejemplo `InventoryUnavailableException`) y responde
**HTTP 200** con un bloqueo funcional (DEC-003, falla cerrada):

```json
{
  "data": {
    "eligible": false,
    "reason": "origin_unavailable",
    "challenge_id": "3f2504e0-4f89-11d3-9a0c-0305e82c3301",
    "attempt_type": "NORMAL",
    "is_mandatory": true,
    "course_cohort_id": "8c8b51c8-3b4d-4aeb-b86f-023fc6e7c12d",
    "ai_allowed": false
  },
  "message": null,
  "success": true,
  "timestamp": "2026-10-16T18:00:00Z"
}
```

La indisponibilidad:

- **no** se convierte en `no_lives` ni en ningún otro motivo de negocio;
- **nunca** devuelve `eligible=true`;
- **no** usa caché vencida para decidir el Gate (la caché corta de vidas, `INVENTORY_CACHE_TTL`, solo vale mientras está vigente);
- se aplica igual a la consulta del alumno (`GET /courses/{courseId}/nodes/{nodeId}/eligibility`) y a la de servicio.

Qué **sí** sigue siendo un error HTTP (no se absorbe como `origin_unavailable`):

| Situación | HTTP | Código / detalle |
|---|---|---|
| Falta identidad | `401` | - |
| Principal sin permiso/scope, **nodo no disponible** (`available=false`) o unidad cuya sección Courses no encuentra | `403` | `node.unavailable` / `node.unit-unresolved` |
| Nodo inexistente en el curso, o unidad oculta al alumno | `404` | `node.not-found` |
| Accounting no tiene la cuenta de vidas del alumno | `404` | `inventory.account-not-found` (§6.2) |
| Accounting rechazó la consulta de vidas con un 4xx (DEC-015) | `502` | Problem Details |

Cuando el Motor consume este gate trata un `403` como alumno no elegible y un `503`/error de transporte
como Roadmap no disponible (§9); con `origin_unavailable` recibe un `200` con `eligible=false` y reenvía
el motivo como cualquier otro.

### 6.2 Cuenta ausente en Accounting (faltante de datos, no indisponibilidad)

Un `404` de Accounting en las consultas de vidas (`equip-summary`) significa que no existe la
cuenta del alumno en esa cohorte, no que el servicio de vidas esté caído. Roadmap lo informa como:

```http
HTTP/1.1 404 Not Found
Content-Type: application/problem+json
```

con código `inventory.account-not-found` y los IDs consultados (`courseId`, `studentId`) en el
`detail`. La cuenta ausente:

- no se convierte en `no_lives` (no se asume una disponibilidad);
- no devuelve `eligible=true` ni habilita la apertura;
- no usa caché: la cuenta debe crearse por el flujo previsto (inscripción/alta) antes de evaluar
  vidas.

Cualquier otra falla HTTP o de transporte de Accounting se informa como `origin_unavailable` (§6). El
consumidor (Motor) todavía define solo 403 y 503; su tratamiento de este `404` queda pendiente de
coordinación, igual que el resto de los pendientes de §9.

### 6.1 Comisiones (v1.1; siempre activo desde la v1.11)

Para decidir `group_restricted`, Roadmap consulta a Courses la restricción de la sección del nodo
y la de su actividad (`content_id`, §3.4.1) y, solo si alguna de las dos tiene comisiones, las
comisiones del alumno. No consulta el resto del roadmap.

| Situación | Respuesta | Tipo |
|---|---|---|
| La unidad o la actividad es de comisiones a las que el alumno no pertenece | `200`, `eligible=false`, `reason=group_restricted` | Bloqueo funcional |
| La unidad tiene una sección asociada (o el nodo una actividad) que Courses no encuentra (inexistente o inactiva) | `403` Problem Details, código `node.unit-unresolved`, sin `reason` | Bloqueo funcional |
| Courses no responde las restricciones o las comisiones | `200`, `eligible=false`, `reason=origin_unavailable` | Indisponibilidad (falla cerrada) |

- El `403` de la unidad o actividad no resuelta no agrega un motivo al vocabulario: no se sabe si
  estaba restringida, así que no se informa `group_restricted` ni se concede acceso. Es el mismo
  tratamiento que el nodo no disponible.
- La indisponibilidad de Courses sigue las mismas reglas que la de Accounting (§6): no se convierte en
  `group_restricted`, no devuelve `eligible=true` y no usa datos viejos para decidir.
- No hay caché: cada evaluación de una unidad con sección asociada hace una llamada a Courses por su
  restricción y, si el nodo tiene `content_id`, otra por su actividad; una restricción con comisiones
  suma la lectura paginada de participantes de la cohorte.

## 7. Idempotencia y efectos

Repetir el GET con el mismo estado produce la misma decisión. La operación no escribe matrícula,
lecturas, nodos completados, desbloqueos ni movimientos de XP, y no crea intentos o reservas.

## 8. Contratos reemplazados

La v1.3 es **aditiva** sobre la v1.2: agrega `date_restricted` al vocabulario de §4 (pasa de seis a
siete valores) y activa la evaluación de las condiciones `DATE` de Courses. No retira ni reemplaza
ningún motivo y no cambia el orden existente. En esa versión dependía del flag `ROADMAP_BY_GROUP_ENABLED`
(apagado por defecto); el flag se retiró en la v1.11 y hoy la evaluación está siempre activa.

La v1.1 reemplaza a la v1.0 en un solo punto: el vocabulario de §4 pasa de cinco a seis valores.

La v1.6 reemplaza la regla implícita de `content_not_read` para el acceso a nodos: la obligatoriedad
solo cuenta para completar la unidad. Los prerrequisitos explícitos de nodo y de unidad son los que
determinan el desbloqueo. El campo `reason`, su tipo y los motivos existentes se conservan; por eso
Motor no necesita cambiar su lógica de consumo.

La v1.15 no renombra ningún valor del vocabulario. Aclara que `attempt_type=LLM` es el perfil de
vidas que no consume una vida (no una IA) y suma los overrides del nodo en `custom_parameters`, que
dejan de completarse con los defaults locales de Roadmap (`app.challenge.defaults`), porque
reemplazaban el valor del desafío fijado. Las claves de configuración se conservan por compatibilidad
de despliegue, pero el Gate ya no las aplica.

La v1.0 reemplazó, para Sprint 1, toda referencia anterior que:

- incluya `recovery_pending` o `already_passed` como razones activas;
- publique la respuesta sin el envelope global `data`;
- represente una caída de Accounting como un bloqueo funcional;
- afirme que Roadmap reserva o envía vidas o ítems para iniciar el intento.

El path no incorpora `/v1` ni `/v3`: la versión se registra en esta acta y en la especificación
OpenAPI, sin cambiar la ruta funcional acordada.

## 9. Aprobación

### Compatibilidad de la v1.1 con el consumidor

Verificado en el código de el equipo del módulo (`tpi-engine-challenge`, rama `develop`, commit `3ee47b4`,
2026-10-09; cambio de su PR #127, pedido en `tpi-engine-challenge#124`):

- `RoadmapIneligibilityReason` incluye `GROUP_RESTRICTED("group_restricted")`.
- `RoadmapEligibilityResponse` conserva `reason` como texto: un motivo que no esté en su enum no
  rompe la lectura ni se pierde.
- Con `eligible=false`, el Motor rechaza el intento con `403` y reenvía el `reason` recibido.
- Un `403` de Roadmap se trata como alumno no elegible, sin motivo; un `503` o un error de transporte, como Roadmap no
  disponible, y no se crea el intento. Desde la v1.4 los orígenes caídos de Roadmap (Accounting, Courses, Motor) no
  llegan como `503`: llegan como `200` con `origin_unavailable`.

Para la v1.3, el mismo enum del Motor ya incorpora `date_restricted` (`RoadmapIneligibilityReason`,
commits `3ee47b4`/`d07cdbb` de `tpi-engine-challenge`, `develop`, verificados en
`motor-desafios-evento-cierre.md` §"Motivos del gate" (documento del Motor/cerebro, **no está en este repo**; ver `tpi-engine-challenge`, `docs/el equipo del módulo-EVENTO-CIERRE-INTENTO.md` y `docs/contracts/`)), y su
passthrough de texto lo trata como cualquier otro motivo: `403` con el `reason` recibido.

La v1.6 es una regla interna de evaluación de Roadmap: no agrega ni quita campos o valores del contrato,
conserva `content_not_read` por compatibilidad y devuelve `prerequisite_pending` cuando falta una
dependencia explícita de contenido. El contrato de Motor describe que `reason` es texto y se reenvía,
por lo que el consumidor no necesita interpretar la obligatoriedad ni cambiar código. La política y su
precedencia son responsabilidad de Roadmap; la decisión quedó acordada por el equipo responsable del
dominio el 2026-10-23 y se documenta en PR #324.

Pendiente de coordinar con el equipo del módulo: su contrato `docs/contracts/roadmap-eligibility.yaml` (repo `tpi-engine-challenge`) todavía lista
los cinco valores de la v1.0 (seguimiento: `2026-P4-BE/tpi-engine-challenge#234`), y falta su
conformidad explícita con el `403` de la unidad no resuelta.

Las aprobaciones nominales de las versiones anteriores siguen registradas en su historial. La decisión
de v1.6 no requiere una aprobación de implementación de Motor porque no cambia el contrato de consumo;
el Gate y su política de acceso son propiedad del equipo Roadmap.

| Alcance | Dueño / consumidor | Fecha | Estado |
|---|---|---|---|
| Política v1.6 de desbloqueo de nodos | Roadmap (Hoja de ruta) | 2026-10-23 | Acordada por el equipo responsable del dominio; PR #324 |
| Consumo de `eligible` y `reason` | Motor de Desafíos | Sin cambio de implementación | `reason` continúa como texto opaco que el Motor reenvía; no necesita evaluar obligatoriedad ni cambiar código |
