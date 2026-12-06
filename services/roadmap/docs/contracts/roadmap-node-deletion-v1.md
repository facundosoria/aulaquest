# Contrato — baja de nodo o unidad en el roadmap

| Dato | Valor |
|---|---|
| Consumidor | Editor del roadmap (`GraphAdminController`), Sincronización con Courses (`SectionSyncController`) |
| Estado | Implementado en `roadmap-service` |
| Clases de respaldo | `src/main/java/com/utn/tpi/roadmap/services/NodeAdminService.java`, `src/main/java/com/utn/tpi/roadmap/services/SectionSyncService.java`, `src/main/java/com/utn/tpi/roadmap/services/RankingRules.java` |

## 1. Regla Funcional

Al dar de baja lógica un nodo (`node.deleted_at`) o una unidad (`section.deleted_at`):

1. **Retiro de aprobado:** El nodo deja de existir activamente para el curso y **se retira el aprobado** de todos
   los alumnos mediante baja lógica de `completed_node` (`deleted_at = now()`).
2. **Preservación de XP e insignias:** El XP obtenido y las insignias ya otorgadas **se conservan íntegramente** (son recompensas ganadas). El ranking del curso acumula sobre `student_course.total_xp`, por lo que el puntaje total del alumno no disminuye.
3. **Nodos dependientes completados:** Los nodos posteriores que dependían del nodo eliminado y que **ya estaban completados** por el alumno conservan su estado de aprobado y sus recompensas.
4. **Relaciones y desbloqueos posteriores:** La arista o relación con el elemento dado de baja deja de exigirse. Si el nodo dependiente no posee otros prerrequisitos pendientes, queda automáticamente desbloqueado. El evaluador de reglas ignora las hojas u operandos (`unlock_rule_operand`) que referencian a nodos o secciones eliminadas.
5. **Porcentaje de obligatorios:** El porcentaje de completitud obligatoria se recalcula considerando exclusivamente los nodos activos restantes: el nodo eliminado sale tanto del numerador como del denominador.
6. **Desempate en ranking:** El criterio de desempate `completed_exercises` se calcula en vivo sobre los nodos completados vigentes (`completed_node` activos); por lo tanto, baja en 1 por cada nodo completado que se da de baja. Es un comportamiento esperado y formalmente documentado.

## 2. Inmutabilidad por Curso Archivado

- Si el curso se encuentra archivado en Courses, el roadmap es **estrictamente inmutable**. Cualquier intento de baja responde `409 course.archived` consultando el estado en vivo de Courses. Si Courses no responde, la operación no se ejecuta y responde `503`.
- Los eventos asíncronos del Motor que marcan un desafío como dado de baja (`markChallengeUnavailable`) omiten modificar nodos pertenecientes a roadmaps archivados, evitando alterar el porcentaje histórico y la elegibilidad de promoción de cohortes cerradas.

## 3. Hechos que no se modifican

- **Vidas del alumno:** Administradas por `tpi-accounting`. La baja de un nodo no devuelve vidas gastadas ni acredita nuevas vidas.
- **Ledger de XP:** No se elimina ninguna fila histórica de `xp_movement`. El registro de transacciones es append-only.
- **Insignias otorgadas (`badge_award`):** La eliminación del nodo retira la asociación en la definición del badge si correspondía, pero los registros históricos de premios otorgados a los estudiantes se mantienen intactos.
