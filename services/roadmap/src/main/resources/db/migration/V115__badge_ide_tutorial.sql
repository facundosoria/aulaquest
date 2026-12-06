-- Insignia de bienvenida del tutorial del IDE: una fila mas del catalogo del sistema (origin SYSTEM, global,
-- sin cohorte), con id fijo como V17 y V61. Solo se otorga al cerrar el nodo de un desafio tutorial
-- (criterio IDE_TUTORIAL_COMPLETED); ningun otro cierre la evalua. La unicidad por alumno y cohorte la
-- garantiza uq_badge_award_student_badge. icon_code es la clave de arte que resuelve el front.
-- El cierre guarda si era del tutorial: una rectificacion posterior (por ejemplo a aprobado) debe seguir dandole
-- solo la insignia del tutorial, nunca las genericas del primer intento ni de XP.
ALTER TABLE xp_movement ADD COLUMN ide_tutorial BOOLEAN NOT NULL DEFAULT FALSE;

INSERT INTO badge (id, course_cohort_id, origin, type, name, description, criterion, criterion_value,
                   node_id, icon_code, created_at)
VALUES
    ('b0d6e000-0000-4000-8000-000000000016', NULL, 'SYSTEM', 'CROSS_CUTTING', 'Bienvenido al IDE',
     'Completaste el tutorial del IDE.', 'IDE_TUTORIAL_COMPLETED', NULL, NULL,
     'badge_ide_tutorial', CURRENT_TIMESTAMP);
