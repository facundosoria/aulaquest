-- Decision del usuario 2026-10-25: HU53 conserva la rectificacion docente de una respuesta corta.
-- La marca pertenece a la respuesta, no al tipo de pregunta; las notas existentes siguen automaticas.
ALTER TABLE teoricos.evaluation_item
    ADD COLUMN teacher_score_fixed BOOLEAN NOT NULL DEFAULT FALSE;

-- CI-75: identificadores anonimos aleatorios para las cortas ya asentadas, sin cambiar notas ni pendientes.
-- La baja logica se respeta en todas las tablas cruzadas y nunca se reemplaza un UUID existente.
INSERT INTO teoricos.manual_correction (id, evaluation_item_id, created_at)
SELECT gen_random_uuid(), ei.id, COALESCE(e.closed_at, e.created_at)
FROM teoricos.evaluation_item ei
JOIN teoricos.evaluation e ON e.id = ei.evaluation_id
JOIN teoricos.content_items ci ON ci.id = ei.content_item_id
JOIN teoricos.contents c ON c.id = ci.content_id AND c.id = e.content_id
JOIN teoricos.item_versions v ON v.id = ci.item_version_id
JOIN teoricos.items i ON i.id = v.item_id
WHERE v.type = 'SHORT_ANSWER'
  AND ei.points_obtained IS NOT NULL
  AND ei.deleted_at IS NULL AND e.deleted_at IS NULL
  AND ci.deleted_at IS NULL AND c.deleted_at IS NULL
  AND v.deleted_at IS NULL AND i.deleted_at IS NULL
ON CONFLICT (evaluation_item_id) DO NOTHING;
