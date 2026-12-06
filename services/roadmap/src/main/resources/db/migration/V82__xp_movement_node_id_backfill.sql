-- Completa node_id en los cierres anteriores a V66, que quedaron en NULL. El gate usa
-- xp_movement.node_id para saber si un alumno ya intentó un nodo, y sin esto quien reprobó
-- antes de V66 perdería el reintento si la regla crece.
-- Solo rellena una columna derivada: xp, score, estado y demás datos del cierre no se tocan.
-- Se deduce por desafío y unidad, y únicamente cuando un solo nodo vigente los une; si hay
-- varios (el mismo desafío repetido en la unidad) o ninguno, la fila conserva NULL.
-- SQL común a PostgreSQL y H2.
UPDATE xp_movement
SET node_id = (SELECT n.id FROM node n
               WHERE n.challenge_id = xp_movement.challenge_id
                 AND n.section_id = xp_movement.section_id
                 AND n.deleted_at IS NULL)
WHERE node_id IS NULL
  AND section_id IS NOT NULL
  AND (SELECT COUNT(*) FROM node n
       WHERE n.challenge_id = xp_movement.challenge_id
         AND n.section_id = xp_movement.section_id
         AND n.deleted_at IS NULL) = 1;
