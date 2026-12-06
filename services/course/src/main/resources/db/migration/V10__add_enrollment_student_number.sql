-- El legajo declarado por el alumno al matricularse nunca se persistia en
-- enrollment: se usaba solo para resolver el reclamo contra el padron y se
-- descartaba. Sin el, una solicitud pendiente no muestra ningun dato util
-- para que el profesor decida (solo el UUID interno del alumno).

ALTER TABLE enrollment ADD COLUMN student_number VARCHAR(30);

COMMENT ON COLUMN enrollment.student_number IS
    'Legajo declarado por el alumno al matricularse. NULL en matriculas creadas antes de esta migracion.';
