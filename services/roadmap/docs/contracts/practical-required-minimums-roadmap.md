# Evaluación híbrida: mínimos obligatorios en Roadmap

| Dato | Valor |
|---|---|
| Referencia | `practical-required-minimums-roadmap`, borrador consolidado |
| Estado | Implementado en `roadmap-service` (migraciones V67 y V85) |
| Topic | `challenges.events` (productor `tema-03-challenges-service`) |
| Clases de respaldo | `src/main/java/com/utn/tpi/roadmap/services/ProgressService.java`, `src/main/java/com/utn/tpi/roadmap/services/AttemptResultEvidence.java`, `src/main/java/com/utn/tpi/roadmap/entities/XpMovementEntity.java` |

## 1. Transporte admitido

- **Topic:** `challenges.events`; Producer: `tema-03-challenges-service`; Key de partición: `id_user` (o `student_id`).
- **Envelope estándar (6 campos + header):** `event_id`, `event_type`, `event_version` (entero `1`), `timestamp`, `producer`, `payload`.
- **Cierres admitidos:** `CHALLENGE_COMPLETED` y `CHALLENGE_ABORTED` con estructura interna `payload.result`.
- **Rectificación:** `CHALLENGE_RESULT_RECTIFIED` con payload plano.
- **Estados funcionales en wire:** `APPROVED` y `DISAPPROVE` (estricto, sin alias).
- Otros eventos o productores no alteran el progreso ni acreditan XP en este servicio.

| Dato | Cierre (`CHALLENGE_COMPLETED`) | Rectificación (`CHALLENGE_RESULT_RECTIFIED`) |
|---|---|---|
| Mínimos obligatorios cumplidos | `payload.result.required_minimums_met` | `payload.required_minimums_met` |
| Dispensa de mínimos | No aplica en cierre regular | `payload.minimums_waived` (opcional, boolean) |
| Puntaje / Nota | `payload.result.score` | `payload.score` |
| Escala de evaluación | `payload.result.max_score` | Se conserva si ya se conoce; puede declararse si era desconocida |
| XP / Experiencia | `payload.resources.xp` | `payload.target_experience` (total objetivo del intento) |

El indicador de mínimos acepta estrictamente booleanos JSON (`true`, `false`) o `null`. Valores ausentes o `null` se interpretan como datos compatibles con esquemas históricos; nunca se asumen como cumplimiento exitoso. Cualquier otro tipo genera rechazo y derivación a la DLT (`roadmap.events.DLT`).

## 2. Veredicto y Evidencia

Únicamente un veredicto `APPROVED` autoriza a completar un nodo en el roadmap. Un estado `DISAPPROVE` (incluso con nota 100/100) no completa el nodo.

- **Conflicto de mínimos:** Un evento con `status = APPROVED` pero `required_minimums_met = false` constituye un conflicto funcional y no produce efectos positivos, a menos que la rectificación declare explícitamente `minimums_waived = true`.

### Dispensa de mínimos por el docente (`minimums_waived`)

Una rectificación puede incorporar `minimums_waived: true` (booleano JSON estricto, persistido en V85):
- Con `minimums_waived = true`, un veredicto `APPROVED` con mínimos no cumplidos (`required_minimums_met = false`) se acepta como válido y desencadena el circuito habitual de aprobación: marca el nodo como completado (`completed_node`), desbloquea dependientes, acredita XP y actualiza la disponibilidad obligatoria.
- `required_minimums_met` permanece inalterado en `false`. La dispensa no falsea el cumplimiento técnico, sino que registra la decisión pedagógica.
- La dispensa aplica exclusivamente a la revisión rectificada en la que viaja; no queda anclada al intento. Una rectificación posterior sin dispensa vuelve a exigir el cumplimiento de mínimos.
- Ante un veredicto `DISAPPROVE`, la dispensa no tiene efecto aprobatorio.

## 3. Modelo de Datos en Postgres (`xp_movement`)

- **Migración V67 (`V67__xp_movement_required_minimums.sql`):** Agregó las columnas `required_minimums_met` (BOOLEAN), `max_score` (INTEGER), `target_experience` (BIGINT), `previous_result_revision` (INTEGER) y `source_revision` (INTEGER).
- **Migración V85 (`V85__xp_movement_minimums_waived.sql`):** Agregó la columna `minimums_waived` (BOOLEAN NULL).

## 4. Política de Reapertura y Desbloqueos

- Si una rectificación modifica el veredicto de `APPROVED` a `DISAPPROVE`:
  - Se genera un movimiento compensatorio append-only en `xp_movement` retirando el XP del intento.
  - El nodo vuelve a estado no superado (baja lógica de `completed_node`), siempre y cuando el alumno no cuente con otro intento aprobado vigente sobre el mismo nodo.
  - Los nodos dependientes que requerían a este nodo vuelven a quedar bloqueados en el Gate (`reason: "prerequisite_pending"`).
  - Las insignias ya otorgadas y los eventos outbox previamente publicados se conservan intactos.
