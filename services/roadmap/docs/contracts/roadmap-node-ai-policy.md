# Contrato — permiso de IA del nodo (#332)

| Dato | Valor |
|---|---|
| Issue | #332 — Exponer permiso de IA del nodo para autoría y elegibilidad |
| Versión | 1.4 (v1.4: 2026-11-13, heredar = tutor del desafío, override por nodo, bloqueo por intento iniciado; v1.3: 2026-11-12, bloqueo por intentos) |
| Equipos | Roadmap (Hoja de ruta), Motor de Desafíos (Motor de desafíos / el equipo del módulo), Courses (Cursos) |
| Estado | Implementado en `roadmap-service` |
| Migraciones | V64 (`node_uses_ai`), V88 (`node_ai_override`), V104 (`node_ai_mode_and_level`), V109 (`node_attempt_started`) |
| Clases de respaldo | `src/main/java/com/utn/tpi/roadmap/controllers/GraphController.java`, `src/main/java/com/utn/tpi/roadmap/services/GateService.java`, `src/main/java/com/utn/tpi/roadmap/services/GateEvaluator.java`, `src/main/java/com/utn/tpi/roadmap/clients/courses/HttpCourseAiPolicyClient.java` |

## 1. Objetivo

Permitir que el flujo de autoría del Motor de Desafíos determine si un nodo en edición admite asistencia de Inteligencia Artificial **antes** de crear o modificar un desafío, y que el runtime reciba la política efectiva al evaluar la elegibilidad de un intento.

La consulta de autoría evalúa la configuración técnica; no es un Gate y no valida matrículas, prerrequisitos ni vidas de alumnos.

## 2. Endpoint de autoría

```http
GET /api/roadmap/courses/{courseId}/nodes/{nodeId}/ai-policy
```

- `courseId` representa la cohorte (`courseCohortId` de Courses).
- `nodeId` debe pertenecer a un roadmap de dicha cohorte.
- **Autorización:** JWT vía API Gateway. Requiere permiso `@RequirePermission(value = "roadmap.graph.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})`.
- Si quien consulta es docente (`PROFESSOR`), debe ser propietario de la cohorte en Courses (`course.not-owner` en caso contrario).

### Respuesta Exitosa

Envelope estándar de plataforma:

```json
{
  "data": {
    "ai_allowed": false,
    "ai_policy": "NONE",
    "ai_roles": null
  },
  "message": null,
  "success": true,
  "timestamp": "2026-10-24T12:00:00Z"
}
```

### Errores (Problem Details RFC 7807)

| HTTP | Código Problem Detail | Causa |
|---|---|---|
| 401 | `401 Unauthorized` | Falta identidad autenticada. |
| 403 | `403 Forbidden` / `course.not-owner` | Rol insuficiente o docente ajeno a la cohorte. |
| 404 | `node.not-found` | El nodo no existe o no pertenece a la cohorte indicada. |
| 503 | `courses.ai-policy-unavailable` | Courses no responde para informar `ai_enabled`. La consulta falla cerrada: **nunca asume `ai_allowed: true`**. |

## 3. Semántica del Permiso Efectivo

```text
ai_allowed = cohort.ai_enabled (Courses) AND node.uses_ai != false (Roadmap)
```

- `uses_ai` es tri-estado en la base de datos (V64):
  - `true`: Fuerza la habilitación (sujeto a `cohort.ai_enabled`).
  - `false`: Deshabilita explícitamente en el nodo (responde `ai_allowed: false` sin consultar Courses).
  - `null`: **hereda**. El desafío define un único tipo de tutor (`SOCRATIC_TUTOR`, `ASSISTED` o `AGENT`) o ninguno, y el nodo lo usa por defecto. Roadmap no resuelve nada localmente para un nodo que hereda: el Gate y la lectura de autoría devuelven `ai_policy: null` y el Motor aplica `ai_policy` del nodo si viene, y si no el `tutor_mode` del desafío. La cohorte sigue mandando sobre el permiso (`ai_allowed`).
- El docente solo puede **sobrescribir en el nodo** (nunca en el desafío): cualquiera de los tres tutores (`uses_ai=true` con `ai_mode`/`agent_level`), IA apagada (`uses_ai=false`, `ai_policy=NONE`) o volver a heredar (`uses_ai=null`). No hay techo ni mínimo.
- Los nodos de tipo `START` y `END` no admiten IA y responden invariablemente `ai_allowed: false`.

## 4. Modos de IA y Niveles de Agente (V104)

El nodo persiste además la modalidad de intervención (`node.ai_mode`) y el nivel de autonomía (`node.agent_level`) introducidos en la migración `V104__node_ai_mode_and_level.sql`:

- `ai_mode`: `TUTOR` | `AGENT`.
- `agent_level`: `ASSISTED` | `AGENTIC` (aplicable cuando `ai_mode = AGENT`).

La actualización de la política de IA del nodo se efectúa mediante:

```http
PATCH /api/roadmap/nodes/{nodeId}/ai
```

### Validación combinada de atributos:
- `uses_ai = true, ai_mode = TUTOR`: `agent_level` debe ser `null`.
- `uses_ai = true, ai_mode = AGENT`: `agent_level` debe ser `ASSISTED` o `AGENTIC`.
- `uses_ai = false` o `null`: `ai_mode` y `agent_level` se limpian (`null`).
- Incompatibilidades responden `400 Bad Request` con códigos específicos (`node.ai-mode-required`, `node.agent-level-required`, `node.agent-level-not-allowed`, `node.ai-mode-not-allowed`).
- Un nodo con intentos cerrados responde `409 ROADMAP_NODE_AI_LOCKED` (ver §6).

## 5. Mapeo en el Gate de Elegibilidad

En las evaluaciones del Gate (`GET /courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility` y `/courses/{courseId}/nodes/{nodeId}/eligibility`), la respuesta `GateEvaluation` incluye:

- `ai_allowed`: booleano que refleja el permiso efectivo.
- `ai_policy`: override del nodo (`NONE`, `SOCRATIC_TUTOR`, `ASSISTED`, `AGENT`). Solo viaja con valor cuando el nodo fija su política (`uses_ai` no nulo) o cuando `ai_allowed=false` (`NONE`); con un nodo que hereda y la cohorte con IA es `null` y el Motor usa el tutor del desafío (v1.4).
- `ai_roles`: lista de asistentes permitidos (`TUTOR`, `CORRECTOR`).
- `custom_parameters`: overrides del nodo transportados para el Motor (`uses_ai`, `ai_roles`, `allowed_item_types`).

## 6. Bloqueo por intentos (v1.3, ampliado en v1.4)

Los ajustes de IA de un nodo (`uses_ai`, `ai_mode`, `agent_level`) se congelan cuando algún alumno **inició** un intento en él, abierto, cerrado o aprobado. Un nodo está congelado si se cumple cualquiera de:

1. el Gate del Motor **aprobó** un intento (`eligible=true`, identidad de servicio, nodo de desafío o examen) y quedó registrado en `node_attempt_started` (V109: una fila por `(node_id, student_id)`, idempotente, también en reintentos y recuperación); o
2. existe un movimiento de resultado del Motor con ese `node_id` (`xp_movement`), o el nodo figura como superado (`completed_node`): conserva bloqueados los nodos con historial previo a V109.

- `NodeResponse` suma `ai_locked` (boolean, siempre presente): `true` si el nodo está congelado. Lo llevan el roadmap (`GET /courses/{courseId}`, `GET /roadmaps/{roadmapId}`, Postgres o Neo4j) y cada respuesta de nodo.
- `PATCH /nodes/{nodeId}/ai` sobre un nodo congelado responde **409** con `code=ROADMAP_NODE_AI_LOCKED` (`node.ai-locked`, `params.nodeId`) y no guarda nada. La regla se evalúa antes que la validación del cuerpo.
- Alcance: la aprobación del Gate es la señal de apertura (el Motor consulta el Gate antes de crear el intento). El registro es de mejor esfuerzo: si la escritura falla se loguea y el Gate responde igual. Es conservador: una aprobación a la que el Motor no siga con un intento también congela el nodo. La consulta del alumno (pre-chequeo) y la de personas no registran. Los intentos abiertos **antes** de V109 no figuran en la tabla (no hay backfill); se congelan al cerrarse.
- Techo del examen: Roadmap no valida `ai_mode`/`agent_level` contra `assessment_ai_ceiling` (es del desafío, vive en el Motor). El Motor lo aplica al abrir el intento: en un examen la política efectiva es `min(ai_policy del nodo, assessment_ai_ceiling)` (sin techo: `SOCRATIC_TUTOR`); fuera de examen no hay techo.
