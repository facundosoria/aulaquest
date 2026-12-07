# Contrato — suba de target de un intento aprobado

| Dato | Valor |
|---|---|
| Consumidor | Motor de Desafíos (Motor de desafíos / `tema-03-challenges-service`, eventos `CHALLENGE_RESULT_RECTIFIED`) |
| Productor | `RoadmapEventListener` (`challenges.events`) |
| Estado | Implementado en `roadmap-service` |
| Depende | Política de reapertura ([`practical-required-minimums-roadmap.md`](practical-required-minimums-roadmap.md)) y migración V107 |
| Clases de respaldo | `src/main/java/com/utn/tpi/roadmap/services/ProgressService.java` (método `applyRectification`), `src/main/java/com/utn/tpi/roadmap/entities/XpMovementEntity.java` |

## 1. Regla

Cuando una rectificación llega con `status = APPROVED` y un `target_experience`
mayor que el target vigente del intento, el alumno debe **rehacer** el desafío:

1. Se retira todo el XP del intento con un movimiento compensatorio
   (`delta = 0 − priorXp`), append-only.
2. La fila se guarda con `pending_redo = true` (columna persistida en `xp_movement`, migración `V107__xp_movement_pending_redo.sql`),
   conservando el `status` que mandó el Motor para auditoría.
3. El nodo vuelve a "no aprobado" (baja lógica de `completed_node`, `completedNodes.deleteByStudentIdAndNodeId(...)`).
4. El rehacer llega como **intento nuevo** (`CHALLENGE_COMPLETED`): paga el
   target nuevo ya penalizado por el Motor y completa el nodo.
5. `lastStatusApproved` ignora las filas con `pending_redo`, así que una
   revisión posterior del mismo intento no vuelve a pagar ni completa el nodo.

## 2. Detección

- Target vigente = `target_experience` de la última revisión que lo informó.
- Sin target previo conocido no se considera suba.
- Dos subas consecutivas no acumulan compensaciones: cada una retira el neto restante.
- Condición exacta en `ProgressService.java`:
  ```java
  Long previousTarget = targetOf(attempt);
  boolean targetRaised = !frozen && !cannotReopen && approved && nodeCompleted && lastStatusApproved(attempt)
          && previousTarget != null && payload.targetExperience() > previousTarget;
  ```

## 3. Excepciones

- **Examen (`EXAM`)**: no se reabre ni se rehace (`cannotReopen = true`). La rectificación solo ajusta XP y nota.
- Un intento **frozen** (`post_pass_repeat`): sigue en 0; no se reabre.
- Si el nodo ya estaba abierto (sin fila vigente de `completed_node`), la suba no paga ni reabre: el intento sigue sin completar.

## 4. Efectos

- El nodo reabierto deja de contar como aprobado en progreso, prerrequisitos y porcentaje de obligatorios.
- El XP retirado es el del intento; las insignias y los desbloqueos registrados se conservan.
- La fila con `pending_redo = true` queda en el ledger histórico append-only (`xp_movement`) para conciliación y trazabilidad.

## 5. Esquema de evento y ejemplo

El evento viaja en el topic `challenges.events`:

```json
{
  "event_id": "c1f3d8a0-2b4e-4f6a-8c1d-9e0f2a3b4c5d",
  "event_type": "CHALLENGE_RESULT_RECTIFIED",
  "event_version": 1,
  "timestamp": "2026-11-13T10:00:00Z",
  "producer": "tema-03-challenges-service",
  "payload": {
    "attempt_id": "8f1c2c5e-7d0a-4a43-9d1e-1b2f3c4d5e6f",
    "user_id": "5d6e7f80-91a2-4b3c-8d4e-5f6a7b8c9d0e",
    "course_id": "4a5b6c7d-8e9f-4a0b-9c1d-2e3f4a5b6c7d",
    "challenge_id": "2b7a9e10-3c4d-4e5f-8a9b-0c1d2e3f4a5b",
    "status": "APPROVED",
    "score": 90,
    "max_score": 100,
    "target_experience": 250,
    "required_minimums_met": true,
    "result_revision": 2
  }
}
```

Si el target anterior era `150` y el intento había acreditado `150 XP`:
- `delta = 0 - 150 = -150`.
- Se inserta una fila en `xp_movement` con `xp = -150`, `pending_redo = true`.
- Se ejecuta `delete` lógico en `completed_node`.
