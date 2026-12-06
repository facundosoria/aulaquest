# Contrato de copia de desafíos a cohorte v1

- **Estado:** acordado (fuente compartida: `00-contract.md`)
- **Consumidor:** Roadmap (`roadmap-service`)
- **Productor:** Motor de Desafíos (`tpi-engine-challenge`) y prácticos
  (`tpi-practical-challenge`)
- **Transporte:** HTTP por el API Gateway, token de servicio M2M

Todos los errores son `application/problem+json` (RFC 9457) con `code` y
`params`. El wire es `snake_case` con `@JsonProperty` explícito.

## Copia de desafío a cohorte

```
POST {private-path}/challenges/{challengeId}/copy-to-cohort
Idempotency-Key: <8..128 ASCII visible, obligatorio>
Content-Type: application/json

{ "destination_course_cohort_id": "<uuid>" }
```

Respuestas:

| Estado | Significado |
|---|---|
| `201` | Operación `COMPLETED` con una copia nueva |
| `202` | Operación `PENDING`; consultar por `Location` |
| `200` | Replay de una operación `COMPLETED` (misma fuente y destino) o `FAILED` |
| `400` | `destination_course_cohort_id` inválido o `Idempotency-Key` inválida |
| `403` | Sin autorización accionable sobre origen o destino |
| `404` | Desafío o cohorte inexistente |
| `409` | Conflicto de idempotencia o de estado |
| `503` | Motor no disponible |

`Location: {private-path}/challenges/copy-operations/{operationId}`.

```
GET {private-path}/challenges/copy-operations/{operationId}
```

```json
{
  "operation_id": "uuid",
  "status": "PENDING",
  "destination_id": "uuid",
  "source_challenge_id": "uuid",
  "source_version": 3,
  "error": null,
  "destination_course_cohort_id": "uuid"
}
```

- `status ∈ PENDING | COMPLETED | FAILED`.
- `error` es `null` salvo `FAILED`; su forma es la del `problem+json` del Motor.

### Idempotencia y reutilización

- `Idempotency-Key` es obligatoria: misma clave y mismo cuerpo reproducen la
  respuesta original; misma clave con otro cuerpo devuelve `409`.
- Reutilización (A3-A): si ya existe una operación `COMPLETED` para
  `(source_challenge_id, destination_course_cohort_id)`, se devuelve esa copia
  con `200`, sin crear otra.
- La copia parte de la **versión vigente** del origen, no de la versión de
  marketplace.

### Contenido de la copia

- Nace `PUBLISHED` si el origen tiene `auto_publish`; si no, queda en `DRAFT` y la operación igual termina `COMPLETED`.
- Sin intentos, progreso, overrides ni prerrequisitos.
- Provenance: `source_challenge_id`, `source_version`, `source_author_id`.
- Autor de la copia: quien copia.
- No modifica el desafío origen ni el banco personal.

### Autorización

- Origen: autor del origen o `ADMIN`; en un origen con cohorte, `PROFESSOR` o
  `GESTOR` con asignación docente activa.
- `PROFESSOR_READ_ONLY` no copia.
- Destino: `PROFESSOR` o `GESTOR` con asignación activa en la cohorte destino. `ADMIN` también: el Motor no le da bypass y un admin no copia a una cohorte que no dicta (`403`/`404`).
- `GESTOR` no es global para contenido.
- Siempre `403` accionable con `code` y `params`.

## Copia de teóricos (existente)

El Motor ya usa
`GatewayTheoreticalChallengeClient.copyContent(sourceContentId, request, organizationId)`
con:

```json
{
  "source_revision": 3,
  "new_challenge_id": "uuid",
  "target_professor_id": "uuid"
}
```

Roadmap reutiliza este contrato; no define uno nuevo.

## Copia de prácticos (nuevo)

```
POST {practical-private-path}/internal/challenge-copies
Content-Type: application/json

{
  "source_challenge_id": "uuid",
  "destination_challenge_id": "uuid",
  "source_revision": 3,
  "target_professor_id": "uuid"
}
```

Respuesta `201`:

```json
{
  "challenge_id": "uuid",
  "repo_url": "https://...",
  "source_repo": "https://...",
  "source_commit": "abc123"
}
```

- Idempotente por `destination_challenge_id`: el replay devuelve `200` con el
  mismo cuerpo.
- Crea un repo **nuevo** por desafío (C2-A); el original no se toca.
- Copia template, tests y solución de referencia; no copia intentos ni progreso.
- Si falla la creación del repo, no deja un repo huérfano: borra el creado o lo
  marca `cleanup_pending` con log; nunca publica el desafío destino.
- Autorización M2M: `hasRole('MS')` con el scope que el Motor ya usa para hablar
  con prácticos.

## Consumo desde Roadmap

- Roadmap no calcula XP ni duplica reglas del Motor: solo registra el resultado
  de la copia y su provenance.
- Los errores del Motor se propagan como `problem+json`; una caída del Motor es
  `503`, nunca una copia inventada.
- La copia de un roadmap entre cursos es independiente de esta API: conserva
  `challenge_id` y solo pierde anclas locales de contenido (ver ADR de
  propiedad por cohorte).
