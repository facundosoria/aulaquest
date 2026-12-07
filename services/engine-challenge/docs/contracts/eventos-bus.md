# Contrato de eventos de cierre de intento (bus)

el equipo del módulo-HU03 / el equipo del módulo-HU09. Todo intento cerrado emite **exactamente un** evento:
`CHALLENGE_COMPLETED` (con veredicto) o `CHALLENGE_ABORTED` (sin veredicto),
nunca los dos ni ninguno.

**Un solo evento con toda la información.** Cada micro (Accounting, Roadmap,
Notificaciones u otro) toma lo que necesita e ignora el resto. Los dos
`event_type` tienen **exactamente la misma forma**.

**Nombres (etapa 5 de `MIGRACION.md`, #202).** El sobre y el payload siguen
el estándar de la plataforma (`contratos-kafka` v8 en el Skill Hub): todo en
**snake_case**, con un solo nombre por campo, sin alias ni nombres duplicados.
Los campos del sobre son `event_id`, `event_type`, `event_version`,
`timestamp`, `producer`, `organization_id` y `payload`; `producer` conserva la forma
`tema-XX-service-name` y los valores de `event_type` siguen en
`SCREAMING_SNAKE_CASE`. Hasta la etapa 1 el `producer` era
`THEME-02-CHALLENGE-ENGINE`; entre las etapas 1 y 5 el sobre y el payload
iban en camelCase (`eventId`, `userId`, `attemptId`, ...).

Publicados vía outbox (`OutboxPublisher`). Código: `shared/events/Event`,
`shared/events/ChallengeClosurePayload`,
`attempts/events/AttemptClosureEventAssembler`.

## Canal

| | |
|---|---|
| Topic | `challenges.events` (topic oficial del dominio Desafíos; `challenges.results` no existe en el broker) |
| Key del mensaje | id del alumno (`id_user`), para mantener el orden por alumno |
| Formato | JSON plano (`StringSerializer`), sin headers de clase |
| Headers | `organization_id`: UUID de la organización de la fila, en UTF-8. Viaja también en eventos guardados antes de que el sobre lo tuviera |
| Entrega | at-least-once: **deduplicar por `event_id`** |
| Filtro | por `producer` y `event_type`: Desafíos prácticos (Practical) también publica en este topic |

## `CHALLENGE_COMPLETED`

Ejemplo: aprobado, desafío obligatorio.

```json
{
  "event_id": "7a3e813f-b88c-4cf2-9e8a-0d8591ef528c",
  "event_type": "CHALLENGE_COMPLETED",
  "event_version": 1,
  "timestamp": "2026-09-27T15:30:00Z",
  "producer": "tema-03-challenges-service",
  "organization_id": "00000000-0000-4000-8000-000000000001",
  "payload": {
    "resources": {
      "coins": 100.00,
      "xp": 250,
      "add_live": false,
      "subtract_live": false,
      "active_item": ["b1c2d3e4-0000-4000-8000-000000000001"],
      "bonuses": [
        { "type": "DAILY_GOAL", "coins": 50.00, "xp": 25 }
      ]
    },
    "id_user": "09819779-7a70-424a-bb10-91a5e117498c",
    "id_course": "34f19b88-1065-4f46-813c-74cf47113115",
    "id_node": "5d2a7c10-3e4f-4a5b-9c6d-7e8f90a1b2c3",
    "id_attempt": "e1582fc8-12c8-4770-bc56-02f4a13d7821",
    "challenge_id": "6f70dc0d-e25f-4053-9387-e07085ea38a3",
    "challenge_version": 2,
    "challenge_type": "NORMAL",
    "content_type": "PRACTICAL",
    "difficulty": "MEDIUM",
    "mandatory": true,
    "performed_by_user_id": "09819779-7a70-424a-bb10-91a5e117498c",
    "performed_by_role": "STUDENT",
    "result": {
      "status": "APPROVED",
      "score": 86,
      "max_score": 100,
      "completed_at": "2026-09-27T15:29:58Z",
      "late": false,
      "attempt_number": 1,
      "resolution_time": 1420.0,
      "started_at": "2026-09-27T14:55:10Z",
      "submitted_at": "2026-09-27T15:18:50Z",
      "approval_threshold": 60,
      "max_attempts": 3,
      "last_attempt": false,
      "closure_reason": null,
      "closure_detail": null,
      "required_minimums_met": null
    }
  }
}
```

## `CHALLENGE_ABORTED`

Ejemplo: un profesor anuló un intento en curso.

```json
{
  "event_id": "3c98863f-67db-45f8-8bb8-f58c704e9c71",
  "event_type": "CHALLENGE_ABORTED",
  "event_version": 1,
  "timestamp": "2026-09-27T16:05:00Z",
  "producer": "tema-03-challenges-service",
  "organization_id": "00000000-0000-4000-8000-000000000001",
  "payload": {
    "resources": {
      "coins": 0.00,
      "xp": 0,
      "add_live": false,
      "subtract_live": false,
      "active_item": [],
      "bonuses": []
    },
    "id_user": "09819779-7a70-424a-bb10-91a5e117498c",
    "id_course": "34f19b88-1065-4f46-813c-74cf47113115",
    "id_node": "5d2a7c10-3e4f-4a5b-9c6d-7e8f90a1b2c3",
    "id_attempt": "a4b5c6d7-1111-4222-8333-944455556666",
    "challenge_id": "6f70dc0d-e25f-4053-9387-e07085ea38a3",
    "challenge_version": 2,
    "challenge_type": "NORMAL",
    "content_type": "THEORETICAL",
    "difficulty": "BASIC",
    "mandatory": false,
    "performed_by_user_id": "c0ffee00-aaaa-4bbb-8ccc-ddddeeeeffff",
    "performed_by_role": "PROFESSOR",
    "result": {
      "status": null,
      "score": null,
      "max_score": 100,
      "completed_at": "2026-09-27T16:04:59Z",
      "late": false,
      "attempt_number": 2,
      "resolution_time": null,
      "started_at": "2026-09-27T15:50:00Z",
      "submitted_at": null,
      "approval_threshold": 60,
      "max_attempts": 3,
      "last_attempt": false,
      "closure_reason": "CANCELLED",
      "closure_detail": "Consigna publicada con un error",
      "required_minimums_met": null
    }
  }
}
```

## Campos

### Sobre (envelope)

| Campo | Tipo | Detalle |
|---|---|---|
| `event_id` | UUID | Único por evento. Clave de deduplicación |
| `event_type` | string | `CHALLENGE_COMPLETED` o `CHALLENGE_ABORTED` |
| `event_version` | entero | Siempre `1`. La plataforma descarta los mensajes que no lo traen |
| `timestamp` | ISO-8601 UTC | Momento en que se generó el evento |
| `producer` | string | `tema-03-challenges-service` |
| `organization_id` | UUID | Organización del intento o del desafío. Agregado sin cambiar `event_version`: los consumidores que no lo conocen lo ignoran. Un evento guardado antes de su llegada no lo trae en el JSON, solo en el header |

### `payload.resources`: lo que se acredita o descuenta

| Campo | Tipo | Detalle |
|---|---|---|
| `coins` | decimal | Monedas que otorga **este** intento (no el saldo) |
| `xp` | entero | Experiencia que otorga **este** intento (delta, no el acumulado) |
| `add_live` | boolean | `true` si el alumno gana una vida |
| `subtract_live` | boolean | `true` si el alumno pierde una vida |
| `active_item` | lista de string | `itemInstanceId` de los ítems que Accounting reservó para el intento. Nunca `null`: si no hubo, `[]` |
| `bonuses` | lista de objetos | Qué parte de `coins` y `xp` vino de la meta diaria o de una racha. Es un **desglose** de los totales, no un monto que se suma aparte. Nunca `null`: si no hubo bono, `[]` |

#### `payload.resources.bonuses[]`: desglose de bonos

| Campo | Tipo | Detalle |
|---|---|---|
| `type` | string | `DAILY_GOAL`, `DAILY_STREAK` o `CHALLENGE_STREAK` |
| `coins` | decimal | Monedas del bono, ya incluidas en `resources.coins` |
| `xp` | entero | Experiencia del bono, ya incluida en `resources.xp` |

- Solo viene en `CHALLENGE_COMPLETED`. En `CHALLENGE_ABORTED` y en el tutorial del IDE siempre es `[]`.
- Un bono que no da ni monedas ni XP no se lista. Un intento `LLM` lista sus bonos con `coins: 0`, porque nunca da monedas.
- Los aumentos de XP por racha (`DAILY_STREAK_BOOST`, `CHALLENGE_STREAK_BOOST`) **no** van en `bonuses`: son un porcentaje del XP del desafío y quedan dentro de esa parte de `xp`.
- `CHALLENGE_REVERSED` repite el payload original tal cual, así que revertir un intento revierte también sus bonos.
- `CHALLENGE_RESULT_RECTIFIED` no trae desglose. Si la rectificación mantiene el veredicto aprobado, el bono queda congelado. Si cambia el veredicto, el Motor recalcula los bonos del intento y los nuevos totales ya llegan en `target_coins` y `target_experience`.
- Los eventos escritos antes de este campo no lo traen: un consumidor debe tratar la ausencia igual que `[]`.

### `payload`: contexto del intento

| Campo | Tipo | Detalle |
|---|---|---|
| `id_user` | UUID | Alumno |
| `id_course` | UUID | Curso |
| `id_node` | UUID, nullable | Nodo de Roadmap desde el que se abrió el intento. `null` en intentos abiertos antes de V24 |
| `id_attempt` | UUID | Intento |
| `challenge_id` | UUID | Desafío |
| `challenge_version` | entero | Versión con la que se resolvió |
| `challenge_type` | enum | `NORMAL`, `LIVES` (recuperación de vida) o `LLM` |
| `content_type` | enum | `THEORETICAL` o `PRACTICAL` |
| `difficulty` | enum | `BASIC`, `MEDIUM` o `ADVANCED` (vocabulario del enum Java). Para intentos normales, la dificultad efectiva respeta la precedencia del nodo cuando su clave PAR-01 existe; para `LLM` y `RECOVERY` se publica la dificultad de la versión porque la recompensa usa PAR-02 o no otorga XP. Las claves custom y desconocidas nunca salen al bus. |
| `mandatory` | boolean | Si el desafío es obligatorio |
| `performed_by_user_id` | UUID, nullable | Quién provocó el cierre (ver tabla de abajo) |
| `performed_by_role` | enum | `STUDENT`, `PROFESSOR`, `ADMIN` o `SYSTEM` |

### `payload.result`: el resultado

| Campo | Tipo | Detalle |
|---|---|---|
| `status` | enum, nullable | `APPROVED` o `DISAPPROVE`. `null` en `CHALLENGE_ABORTED` |
| `score` | entero, nullable | Nota redondeada usada para el veredicto, en la escala indicada por `max_score`. `null` si no hubo corrección |
| `max_score` | entero, nullable | Máximo de la escala de nota de la versión fijada. `null` si no se pudo resolver la versión |
| `completed_at` | ISO-8601 UTC | Cierre del intento |
| `late` | boolean | Entrega fuera de término |
| `attempt_number` | entero, nullable | Número de intento del alumno (`> 1` es repetición). Puede superar `max_attempts` cuando el presupuesto está agotado y el intento se paga con una vida (issue #449). `null` en intentos `LIVES` y `LLM`, que no se numeran |
| `resolution_time` | decimal, nullable | Segundos entre el inicio y la entrega. `null` si no entregó |
| `started_at` | ISO-8601 UTC | Inicio del intento |
| `submitted_at` | ISO-8601 UTC, nullable | Entrega. `null` si no entregó |
| `approval_threshold` | entero | Umbral de aprobación de la versión |
| `max_attempts` | entero | Intentos del presupuesto de reintentos (`1 + reintentos efectivos`) |
| `last_attempt` | boolean | Si el intento alcanzó o superó el último intento del presupuesto; un intento pagado con vida también lo informa como `true` |
| `closure_reason` | enum, nullable | Solo en `CHALLENGE_ABORTED`: `CANCELLED`, `EXPIRED` o `ABANDONED` |
| `closure_detail` | string, nullable | Motivo que escribió el profesor al anular |
| `required_minimums_met` | boolean, nullable | Restricción original de mínimos de un plan de evaluación práctico. `false` impide aprobar sin cambiar la nota; `null` conserva el comportamiento anterior. Las rectificaciones de nota no la recalculan |

## Cómo se calculan los `resources`

El Motor los calcula al cerrar el intento, con los parámetros de Backoffice
congelados al abrirlo. Los consumidores no recalculan: aplican los valores tal
como llegan.

| Caso | `coins` | `xp` | `add_live` | `subtract_live` |
|---|---|---|---|---|
| `NORMAL` aprobado | según el desafío | según la dificultad PAR-01 | `false` | `false` |
| `LLM` aprobado | `0` (XP solo, nunca monedas) | según la complejidad PAR-02 | `false` | `false` |
| `NORMAL` reprobado **con vida reservada** | `0` | `0` | `false` | `true` |
| `NORMAL` reprobado **sin vida reservada** | `0` | `0` | `false` | `false` |
| `LLM` reprobado | `0` | `0` | `false` | `false` (nunca hay hold, nunca descuenta) |
| `LIVES` (recuperación) aprobado | `0` | `0` | `true` | `false` |
| `LIVES` (recuperación) reprobado | `0` | `0` | `false` | `false` |
| Cualquier `CHALLENGE_ABORTED` | `0` | `0` | `false` | `false` |

**Un `CHALLENGE_ABORTED` nunca mueve recursos:** solo se anulan intentos que
todavía no cerraron, así que nunca se acreditó nada que haya que revertir. Y
como la vida se descuenta recién al reprobar, tampoco hay una vida que
devolver. `EXPIRED` es el intento entregado cuyo corrector no respondió dentro
del plazo (`app.correction.deadline-hours`), no una falta del alumno.

### Cuándo se reserva una vida (el equipo del módulo-HU23)

Al abrir el intento el Motor llama a
`POST /api/accounting/courses/{courseId}/challenge-reservations` con
`life_at_stake` (booleano; ya no manda `ttl_seconds`). Con `true`, Accounting
retiene la vida con un hold y devuelve su `life_hold_id`; con `false` reserva
solo los ítems y devuelve `life_hold_id: null`. La respuesta no trae
`expires_at`: el hold se libera o se liquida con el evento de cierre
(tpi-accounting#101). El Motor guarda el `life_hold_id` en el intento y solo
emite `subtract_live: true` al reprobar si hubo hold, que es la misma regla con la
que Accounting descuenta la vida. Un intento que repite un desafío ya aprobado por
el alumno en ese curso no arriesga vida: tampoco otorga monedas, XP ni racha, así
que el Motor abre la reserva con `life_at_stake = false`. La regla alcanza a las
aperturas nuevas: un hold creado por una apertura anterior a ella se liquida igual,
porque Accounting resuelve con el hold y no con `subtract_live`, que solo se audita
como discrepancia.

| Categoría | ¿Vida en juego? | Regla |
|---|---|---|
| `NORMAL` | Desde el **último intento** del presupuesto en adelante (`attempt_number >= 1 + retries`) | Mientras queden reintentos, `lifeAtStake = false`; desde el último intento y en cada uno posterior, `lifeAtStake = true` (issue #449). Una repetición de un desafío ya aprobado por el alumno en el mismo curso nunca lo pone en juego |
| `LLM` | Nunca (`lifeAtStake = false`) | El intento LLM nunca reserva vida ni la descuenta al reprobar; solo otorga XP |
| `RECOVERY` (`LIVES`) | Nunca | No se llama a la reserva: el intento de recuperación no pone en riesgo una vida; la gana si aprueba |

**Ejemplos:**

- Desafío con `retries = 2` (3 intentos totales):
  - Intento 1 → `lifeAtStake = false` → si reprueba: `subtract_live: false`
  - Intento 2 → `lifeAtStake = false` → si reprueba: `subtract_live: false`
  - Intento 3 → `lifeAtStake = true` → si reprueba: `subtract_live: true`
  - Intento 4 y siguientes (presupuesto agotado, con vidas libres) → `lifeAtStake = true` → si reprueba: `subtract_live: true`
  - Cualquier repetición después de aprobar el desafío en ese curso → `lifeAtStake = false` (sin hold) → si reprueba: `subtract_live: false`
- Desafío con `retries = 0` (1 solo intento):
  - Intento 1 → `lifeAtStake = true` → si reprueba: `subtract_live: true`
- Intento `RECOVERY`: sin reserva; si aprueba: `add_live: true`
- Intento `LLM`: sin reserva (`lifeAtStake = false`); si aprueba: `coins = 0`, `xp` según complejidad; si reprueba: `subtract_live: false`

**`late`** es `true` cuando la entrega llega después de la fecha límite de la
versión del desafío (`due_date`, el equipo del módulo-HU33). Sin fecha límite, siempre `false`.

### Quién provocó el cierre

| Caso | `performed_by_user_id` | `performed_by_role` |
|---|---|---|
| `CHALLENGE_COMPLETED` | el alumno | `STUDENT` |
| `CANCELLED` (anulado) | quien anuló | `PROFESSOR` o `ADMIN` |
| `EXPIRED` | `null` | `SYSTEM` |
| `ABANDONED` | el alumno | `STUDENT` |

## Garantías y versionado

- `resources` y `result` vienen siempre, en los dos tipos de evento.
- Ningún campo se omite: si no aplica, viene en `null`. `active_item` nunca es `null`.
- Agregar un campo nuevo no rompe el contrato: los consumidores ignoran los campos que no conocen.
- Quitar o renombrar un campo, o cambiar su tipo, es un cambio mayor: se coordina con los consumidores antes de publicarlo.
- Un consumidor que reciba un `event_type` que no reconoce lo ignora sin fallar.
- Los eventos que ya estaban en la outbox antes del despliegue de la etapa 5 (#202) salen con sus bytes originales (camelCase): el despliegue se hace con la outbox vacía y con todos los consumidores y productores migrados.

## `ATTEMPT_EXPIRED`

El Motor lo publica en el mismo topic cuando vence un intento teórico, para
que Teóricos (T04) lo congele, lo corrija y publique `ATTEMPT_FINALIZED` y
`CHALLENGE_CORRECTED`. Mismo sobre; el payload es:

```json
{
  "id_attempt": "e1582fc8-12c8-4770-bc56-02f4a13d7821",
  "challenge_id": "6f70dc0d-e25f-4053-9387-e07085ea38a3",
  "id_user": "09819779-7a70-424a-bb10-91a5e117498c",
  "id_course": "34f19b88-1065-4f46-813c-74cf47113115",
  "content_type": "THEORETICAL",
  "expired_at": "2026-09-27T15:30:00Z"
}
```

`content_type` es `THEORETICAL` o `PRACTICAL`; quien no es el tema destinatario
lo ignora.

## `ATTEMPT_STATUS_CHANGED`

El Motor de Desafíos lo publica vía outbox, en la misma transacción que el
cambio y con tipo de agregado `AttemptStatus`, cuando un intento cambia de
estado o de resultado sin emitir otro evento propio:

- Inicio del intento (`STARTED`).
- Entrega del alumno (`SUBMITTED`).
- Entrega automática por tiempo (`SUBMITTED`).
- Paso a corrección manual (`PENDING_MANUAL`).
- Resultado guardado mientras se espera la evaluación de IA (`SUBMITTED`).
- Nota parcial registrada sobre un intento vencido (`FAILED`).
- Corrección manual que deja el intento esperando la evaluación de IA en `SUBMITTED`.

Es una **señal de refresco sin efecto de negocio** (no otorga XP, créditos ni
notificaciones). Los consumidores que no la necesitan deben ignorarla.
Consumidor actual: Notificaciones (`RESOURCE_CHANGED` por SSE al staff de la
comisión). Código: `shared/events/AttemptStatusChangedPayload`,
`attempts/events/AttemptClosureEventAssembler`, `outbox/AttemptClosureOutbox`.

| | |
|---|---|
| Topic | `challenges.events` |
| Key del mensaje | `id_user` (UUID del alumno; `null` si el intento no tiene alumno) |
| Tipo de agregado (outbox) | `AttemptStatus` |
| Productor | `tema-03-challenges-service` |
| Versión | `1` |

```json
{
  "event_id": "9f2c4e1a-7b8d-4c3e-9a1b-5d6e7f8091a2",
  "event_type": "ATTEMPT_STATUS_CHANGED",
  "event_version": 1,
  "timestamp": "2026-11-22T14:20:00Z",
  "producer": "tema-03-challenges-service",
  "organization_id": "00000000-0000-4000-8000-000000000001",
  "payload": {
    "id_attempt": "e1582fc8-12c8-4770-bc56-02f4a13d7821",
    "id_user": "09819779-7a70-424a-bb10-91a5e117498c",
    "id_course": "34f19b88-1065-4f46-813c-74cf47113115",
    "challenge_id": "6f70dc0d-e25f-4053-9387-e07085ea38a3",
    "content_type": "PRACTICAL",
    "status": "SUBMITTED",
    "occurred_at": "2026-11-22T14:20:00Z"
  }
}
```

| Campo | Tipo | Detalle |
|---|---|---|
| `id_attempt` | UUID | Intento cuyo estado o resultado cambió |
| `id_user` | UUID, nullable | Alumno titular del intento |
| `id_course` | UUID | Comisión / curso del intento |
| `challenge_id` | UUID | Desafío al que pertenece el intento |
| `content_type` | enum, nullable | `PRACTICAL` o `THEORETICAL`; puede ser `null` si no se conoce el tipo |
| `status` | enum | Estado del intento después del cambio (`STARTED`, `SUBMITTED`, `PENDING_MANUAL`, `FAILED`) |
| `occurred_at` | ISO-8601 UTC | Momento en que se registró el cambio |

## `CHALLENGE_ARCHIVED`

El Motor lo publica vía outbox cuando un desafío en estado `PUBLISHED` pasa a
`ARCHIVED` (issue #286). Usa el sobre estándar de la plataforma en snake_case,
igual que los eventos de cierre. Código: `shared/events/Event`,
`shared/events/ChallengeArchivedPayload`,
`challenges/service/ChallengeArchivedOutbox`.

| | |
|---|---|
| Topic | `challenges.events` |
| Key del mensaje | `challenge_id` (UUID del desafío archivado) |
| Productor | `tema-03-challenges-service` |
| Versión | `1` |

```json
{
  "event_id": "8a2f5d0e-1c3b-4b6e-9f10-2d7c5e4a1b90",
  "event_type": "CHALLENGE_ARCHIVED",
  "event_version": 1,
  "timestamp": "2026-10-17T15:00:00Z",
  "producer": "tema-03-challenges-service",
  "organization_id": "00000000-0000-4000-8000-000000000001",
  "payload": {
    "challenge_id": "3f2504e0-4f89-11d3-9a0c-0305e82c3301",
    "archived_at": "2026-10-17T15:00:00Z",
    "performed_by_user_id": "187be988-ad24-43b7-851e-d3a95bd75e22"
  }
}
```

| Campo | Tipo | Detalle |
|---|---|---|
| `challenge_id` | UUID | Desafío archivado |
| `archived_at` | ISO-8601 UTC | Momento del archivado |
| `performed_by_user_id` | UUID, opcional | Quién archivó el desafío. Se **omite** del JSON si no se conoce (`@JsonInclude(NON_NULL)`); no viene en `null` |

El esquema JSON canónico está en `challenge-archived-schema.json`, validado en
cada build.

## `CHALLENGE_PUBLISHED`

El Motor lo publica vía outbox cuando un desafío pasa de `DRAFT` a `PUBLISHED`,
sea por la transición manual de estado o por la publicación automática
(`auto_publish`). No se emite si el desafío ya estaba publicado. Usa el mismo
sobre que `CHALLENGE_ARCHIVED`. Código: `shared/events/ChallengePublishedPayload`,
`challenges/service/ChallengePublishedOutbox`.

| | |
|---|---|
| Topic | `challenges.events` |
| Key del mensaje | `challenge_id` (UUID del desafío publicado) |
| Productor | `tema-03-challenges-service` |
| Versión | `1` |
| `event_id` | Determinístico: UUID por nombre de `<challenge_id>:published` |

```json
{
  "event_id": "5b0c0a52-3d0e-3c64-8d6f-2f6b9a1c7e41",
  "event_type": "CHALLENGE_PUBLISHED",
  "event_version": 1,
  "timestamp": "2026-10-17T15:00:00Z",
  "producer": "tema-03-challenges-service",
  "organization_id": "00000000-0000-4000-8000-000000000001",
  "payload": {
    "challenge_id": "3f2504e0-4f89-11d3-9a0c-0305e82c3301",
    "organization_id": "00000000-0000-4000-8000-000000000001",
    "published_at": "2026-10-17T15:00:00Z"
  }
}
```

## `CHALLENGE_RESULTS_PUBLISHED`

El Motor lo publica vía outbox cuando un docente o administrador publica manualmente los resultados
de un nodo antes del cierre del examen o desafío (`POST .../courses/{courseId}/nodes/{nodeId}/challenges/{challengeId}/results-publication`,
issue #614). Se emite un evento por llamada que publique al menos un intento (`published_attempts > 0`).
Usa el mismo sobre que `CHALLENGE_PUBLISHED`. Código: `shared/events/ChallengeResultsPublishedPayload`,
`attempts/service/ChallengeResultsPublishedOutbox`.

| | |
|---|---|
| Topic | `challenges.events` |
| Key del mensaje | `challenge_id` (UUID del desafío) |
| Productor | `tema-03-challenges-service` |
| Versión | `1` |
| `event_id` | UUID aleatorio por llamada con `published_attempts > 0` |

```json
{
  "event_id": "7f91c2a0-8e34-4b2c-9c5d-1a2b3c4d5e6f",
  "event_type": "CHALLENGE_RESULTS_PUBLISHED",
  "event_version": 1,
  "timestamp": "2026-11-23T06:00:00Z",
  "producer": "tema-03-challenges-service",
  "organization_id": "00000000-0000-4000-8000-000000000001",
  "payload": {
    "course_id": "11111111-1111-4111-8111-111111111111",
    "node_id": "22222222-2222-4222-8222-222222222222",
    "challenge_id": "3f2504e0-4f89-11d3-9a0c-0305e82c3301",
    "student_id": "44444444-4444-4444-8444-444444444444",
    "attempt_ids": [
      "55555555-5555-4555-8555-555555555555"
    ],
    "published_by": "66666666-6666-4666-8666-666666666666",
    "published_at": "2026-11-23T06:00:00Z"
  }
}
```

`student_id` se omite del payload (`@JsonInclude(NON_NULL)`) cuando la publicación aplica a todo el curso.

## Eventos que el Motor consume en `challenges.events`

El Motor lee **solo snake_case**, sin alias. Sobre: `event_id` (UUID, clave de
deduplicación), `event_type`, `event_version` (entero `1`), `producer`,
`organization_id` y `payload`. Se aceptan los `producer` `practical-challenge-service` (Desafíos prácticos) y
`theoretical-challenge-service` (Desafíos teóricos). Nombres acordados en el issue #215.

Mientras Desafíos teóricos y Desafíos prácticos migran a la convención `tema-XX-service-name` de
`contratos-kafka`, el Motor acepta además `tema-05-practical-challenge-service`
(Desafíos prácticos) y `tema-04-theoretical-challenge-service` (Desafíos teóricos) (issue #295). Los
nombres se comparan exactos y se configuran con `app.kafka.practical-producers` y
`app.kafka.theoretical-producers`; al terminar la migración se quita el nombre
viejo. Un `producer` con forma `tema-04-…` o `tema-05-…` que no esté en la lista
se descarta con un aviso en el log y la métrica
`challenge.events.skipped{reason="unlisted-producer"}`.

**Organización.** Antes de cualquier efecto o recibo, el Motor compara el
`organization_id` del sobre con la organización del desafío o intento que
nombra. Si no coincide, o no es un UUID, el evento no tiene efecto: los de
intento se descartan con la métrica `reason="invalid-argument"` y los de
contenido van a la DLT. Un evento **sin** `organization_id` cuenta como de TUP
mientras los productores migran, hasta el 2026-12-31
(`app.events.legacy-organization.enabled` y `.retire-after`); después se
rechaza como cualquier otro que no coincida.

| `event_type` | Productor | Campos del `payload` |
|---|---|---|
| `PRACTICAL_CONTENT_PERSISTED` | Practical | `challenge_id` |
| `THEORETICAL_CONTENT_PERSISTED` | Teóricos | `challenge_id` (y `content_id`, que el Motor no usa) |
| `ATTEMPT_FINALIZED` | Practical y Teóricos | `attempt_id`, `submitted_at` (ISO-8601, opcional: si falta se consulta al productor) |
| `CHALLENGE_CORRECTED` | Practical y Teóricos | `attempt_id`, `quality` (número, nullable), `status`; Practical puede agregar `correction_id` y `required_minimums_met` (boolean opcional, solo con `status = COMPLETED`) |

Un `event_version` distinto de `1` se rechaza. Los campos `camelCase`
(`eventId`, `attemptId`, ...) ya no se leen.
