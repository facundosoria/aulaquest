# Política del Gate: completitud de unidad y prerrequisitos de nodo

| Dato | Valor |
|---|---|
| Estado | Formalizada como **DEC-019**, registrada en el contrato del Gate v1.7 y PR #324 |
| Responsable | Microservicio `roadmap-service` (Hoja de ruta) |
| Consumidor | Motor de Desafíos (`tema-03-challenges-service`) y Frontend |
| Clases de respaldo | `src/main/java/com/utn/tpi/roadmap/services/GateEvaluator.java`, `src/main/java/com/utn/tpi/roadmap/services/GateService.java`, `src/main/java/com/utn/tpi/roadmap/models/GateReason.java` |

## 1. Decisión

El flag `mandatory` (obligatorio) del nodo contribuye **únicamente** a la completitud de la unidad/sección.
**No bloquea implícitamente el acceso a otros nodos de la unidad**.

Un nodo se desbloquea según sus reglas explícitas de prerrequisitos de nodo (`node_prerequisite` con modo `AND` u `OR`), prerrequisitos explícitos de unidad (`section_prerequisite`), y los chequeos independientes del Gate (matrícula, ventanas de fecha, comisiones y vidas).

Cuando un nodo actúa como prerrequisito, su completitud se evalúa contra su tipo actual (`NodeType`):

- `CONTENT`: una lectura persistida (`content_reading`, V4) satisface el prerrequisito.
- Nodo de desafío (`THEORETICAL_CHALLENGE`, `PRACTICAL_CHALLENGE`, `EXAM`): una superación exitosa persistida (`completed_node`, V1/V2) satisface el prerrequisito.
- Un nodo eliminado sin tipo actual conserva el comportamiento histórico de compatibilidad.

Esto previene que una lectura antigua de contenido satisfaga el prerrequisito de un desafío si el nodo fue posteriormente convertido a desafío. La misma regla aplica a la evaluación individual y por lote.

## 2. Comportamiento del Gate

Un contenido obligatorio no leído por sí solo **no devuelve `content_not_read` ni bloquea un desafío**, a menos que el docente haya configurado explícitamente dicho nodo de contenido como prerrequisito directo del desafío.

- Si el docente agregó explícitamente el nodo de contenido como prerrequisito: el Gate responde `eligible: false` con `reason: "prerequisite_pending"` hasta que el contenido sea leído.
- Si falta completar una unidad prerrequisito: el Gate responde con `reason: "unit_prerequisite_pending"`.
- `content_not_read` queda conservado en el enum `GateReason` (`@Deprecated(since = "1.6")`) por compatibilidad wire con versiones históricas, pero Roadmap **ya no lo emite**.

### Orden de precedencia en el Gate:
1. Curso archivado (`course_archived`)
2. Matrícula activa (`not_enrolled`)
3. Restricciones de fecha / ventana (`date_restricted`)
4. Restricción por comisión (`group_restricted`)
5. Prerrequisito explícito de unidad pendiente (`unit_prerequisite_pending`)
6. Prerrequisito explícito de nodo pendiente (`prerequisite_pending`)
7. Vidas en inventario (`no_lives` / `lives_available`)
8. Origen externo no disponible (`origin_unavailable`)

El endpoint de disponibilidad obligatoria (`student_mandatory_availability`) se encarga de totalizar los nodos obligatorios y su estado de completitud. La lectura de un nodo de contenido registra la actividad diaria (`daily_activity`) a través de su transacción independiente.

## 3. Compatibilidad y coordinación

Esta política clarifica la regla de elegibilidad asociada a HU-11 y HU-15. Motor consume `eligible` y el campo de texto `reason` tal como se describe en [`roadmap-motor-gate-v1.md`](roadmap-motor-gate-v1.md); Motor trata `reason` como texto opaco y lo reenvía sin interpretar la política de elegibilidad.

## 4. Trazabilidad

- HU-11, con RF-CFG-06: configuración de contenido obligatorio y preservación del progreso alcanzado.
- HU-15: comportamiento del Gate y vocabulario de motivos.
- HU-19 / T-19.1 ([Taiga #4282](https://tree.taiga.io/project/tup_santoro_exequiel-plataforma-de-aprendizaje-gamificado-de-programacion/task/4282)): endpoint de progreso de lecturas de la unidad.
- HU-13 y HU-59 / T-59.1 ([Taiga #9155](https://tree.taiga.io/project/tup_santoro_exequiel-plataforma-de-aprendizaje-gamificado-de-programacion/task/9155)): reglas explícitas de prerrequisitos.
- HT-20 / T-20.1 ([Taiga #9030](https://tree.taiga.io/project/tup_santoro_exequiel-plataforma-de-aprendizaje-gamificado-de-programacion/task/9030)): un solo evaluador para el Gate y para el progreso visible del alumno.
- PR frontend coordinado: [PR #1162 en 2026-PIV-TPI-FE](https://github.com/2026-P4-FE/2026-PIV-TPI-FE/pull/1162).
