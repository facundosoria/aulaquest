-- El gate y el progreso preguntan por cada nodo y alumno si ya hay un cierre
-- (PrerequisiteService.hasResultIn); sin este índice recorren xp_movement entera.
CREATE INDEX idx_xp_movement_student_node ON xp_movement (student_id, node_id);
