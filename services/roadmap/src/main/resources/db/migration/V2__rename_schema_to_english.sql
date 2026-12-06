-- Renombra el esquema de V1 a ingles (tablas, columnas, indices y constraints) y traduce
-- los valores guardados de node.type (enum NodeType). No cambia tipos ni restricciones,
-- asi que sirve con bases que ya aplicaron V1.

ALTER TABLE seccion RENAME TO section;
ALTER TABLE nodo RENAME TO node;
ALTER TABLE estudiante_curso RENAME TO student_course;
ALTER TABLE xp_movimiento RENAME TO xp_movement;
ALTER TABLE nodo_completado RENAME TO completed_node;

ALTER TABLE roadmap RENAME COLUMN curso_id TO course_id;
ALTER TABLE roadmap RENAME COLUMN archivado TO archived;
ALTER TABLE roadmap RENAME COLUMN creado_en TO created_at;
ALTER TABLE roadmap RENAME COLUMN eliminado_en TO deleted_at;

ALTER TABLE section RENAME COLUMN nombre TO name;
ALTER TABLE section RENAME COLUMN orden TO sort_order;
ALTER TABLE section RENAME COLUMN umbral_xp TO xp_threshold;
ALTER TABLE section RENAME COLUMN creado_en TO created_at;
ALTER TABLE section RENAME COLUMN eliminado_en TO deleted_at;

ALTER TABLE node RENAME COLUMN seccion_id TO section_id;
ALTER TABLE node RENAME COLUMN tipo TO type;
ALTER TABLE node RENAME COLUMN nombre TO name;
ALTER TABLE node RENAME COLUMN orden TO sort_order;
ALTER TABLE node RENAME COLUMN desafio_id TO challenge_id;
ALTER TABLE node RENAME COLUMN obligatorio TO mandatory;
ALTER TABLE node RENAME COLUMN recuperacion_vida TO life_recovery;
ALTER TABLE node RENAME COLUMN creado_en TO created_at;
ALTER TABLE node RENAME COLUMN eliminado_en TO deleted_at;

ALTER TABLE student_course RENAME COLUMN curso_id TO course_id;
ALTER TABLE student_course RENAME COLUMN estudiante_id TO student_id;
ALTER TABLE student_course RENAME COLUMN activo TO active;
ALTER TABLE student_course RENAME COLUMN xp_total TO total_xp;
ALTER TABLE student_course RENAME COLUMN vidas TO lives;
ALTER TABLE student_course RENAME COLUMN vidas_perdidas TO lost_lives;
ALTER TABLE student_course RENAME COLUMN creado_en TO created_at;
ALTER TABLE student_course RENAME COLUMN eliminado_en TO deleted_at;

ALTER TABLE xp_movement RENAME COLUMN curso_id TO course_id;
ALTER TABLE xp_movement RENAME COLUMN estudiante_id TO student_id;
ALTER TABLE xp_movement RENAME COLUMN desafio_id TO challenge_id;
ALTER TABLE xp_movement RENAME COLUMN seccion_id TO section_id;
ALTER TABLE xp_movement RENAME COLUMN registrado_en TO recorded_at;

ALTER TABLE completed_node RENAME COLUMN estudiante_id TO student_id;
ALTER TABLE completed_node RENAME COLUMN nodo_id TO node_id;
ALTER TABLE completed_node RENAME COLUMN completado_en TO completed_at;

ALTER INDEX idx_seccion_roadmap RENAME TO idx_section_roadmap;
ALTER INDEX idx_nodo_seccion RENAME TO idx_node_section;
ALTER INDEX idx_nodo_desafio RENAME TO idx_node_challenge;
ALTER INDEX idx_xp_estudiante_seccion RENAME TO idx_xp_student_section;

ALTER TABLE student_course RENAME CONSTRAINT uq_estudiante_curso TO uq_student_course;
ALTER TABLE completed_node RENAME CONSTRAINT uq_nodo_completado TO uq_completed_node;

UPDATE node SET type = 'UNIT' WHERE type = 'UNIDAD';
UPDATE node SET type = 'CONTENT' WHERE type = 'CONTENIDO';
UPDATE node SET type = 'THEORETICAL_CHALLENGE' WHERE type = 'DESAFIO_TEORICO';
UPDATE node SET type = 'PRACTICAL_CHALLENGE' WHERE type = 'DESAFIO_PRACTICO';
UPDATE node SET type = 'EXAM' WHERE type = 'EXAMEN';
