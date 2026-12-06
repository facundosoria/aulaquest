-- Un nodo de recuperación de vida se ofrece apenas el alumno se queda sin vidas, así que no tiene
-- prerrequisitos propios (las reglas de su unidad sí lo alcanzan). Desde ahora el roadmap rechaza que
-- los tenga, pero los que ya estaban guardados seguían vigentes y el clonado de un roadmap los copiaba.
-- Se dan de baja lógica sus aristas planas y su árbol de reglas (operandos y grupos). Las aristas en
-- las que la recuperación es el prerrequisito de otro nodo no se tocan: esas ya las rechaza el editor.

-- Primero, la marca de los roadmaps afectados (V50): estos cambios no pasan por GraphChangeListener, y
-- sin la marca Neo4j seguiría mostrando esos prerrequisitos hasta la próxima reconciliación.
INSERT INTO graph_sync_pending (roadmap_id, marked_at)
SELECT DISTINCT s.roadmap_id, CURRENT_TIMESTAMP
FROM node n
JOIN section s ON s.id = n.section_id
WHERE n.lives_policy = 'RECOVERY'
  AND (EXISTS (SELECT 1 FROM node_prerequisite p WHERE p.node_id = n.id AND p.deleted_at IS NULL)
       OR EXISTS (SELECT 1 FROM unlock_rule_group g
                  WHERE g.owner_type = 'NODE' AND g.owner_id = n.id AND g.deleted_at IS NULL))
  AND NOT EXISTS (SELECT 1 FROM graph_sync_pending m WHERE m.roadmap_id = s.roadmap_id);

UPDATE node_prerequisite
SET deleted_at = CURRENT_TIMESTAMP
WHERE deleted_at IS NULL
  AND node_id IN (SELECT id FROM node WHERE lives_policy = 'RECOVERY');

UPDATE unlock_rule_operand
SET deleted_at = CURRENT_TIMESTAMP
WHERE deleted_at IS NULL
  AND group_id IN (
      SELECT g.id FROM unlock_rule_group g
      WHERE g.owner_type = 'NODE'
        AND g.owner_id IN (SELECT id FROM node WHERE lives_policy = 'RECOVERY'));

UPDATE unlock_rule_group
SET deleted_at = CURRENT_TIMESTAMP
WHERE deleted_at IS NULL
  AND owner_type = 'NODE'
  AND owner_id IN (SELECT id FROM node WHERE lives_policy = 'RECOVERY');
