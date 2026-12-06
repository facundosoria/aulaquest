-- US-08: vincula cada fila del padron con el alumno que reclama ese legajo.
-- El padron se carga por CSV con legajo + email institucional, sin el UUID del
-- alumno (que lo genera users-service). Sin este vinculo, cualquier alumno
-- autenticado podia declarar el legajo de otro y quedar validado por padron.
--
-- La columna se completa la primera vez que un alumno se matricula con ese
-- legajo. A partir de ahi el legajo queda tomado: si otro lo reclama, la
-- matricula se rechaza.
--
-- Es NULL hasta el primer reclamo, porque el profesor carga el padron antes de
-- que los alumnos existan en la plataforma.

ALTER TABLE student_roster ADD COLUMN student_id UUID;

COMMENT ON COLUMN student_roster.student_id IS
    'Alumno que reclamo este legajo; NULL mientras nadie se haya matriculado con el';

-- Un mismo alumno no puede ocupar dos legajos de la misma cohorte.
CREATE UNIQUE INDEX uq_student_roster_student_active
    ON student_roster (course_cohort_id, student_id)
    WHERE is_active = TRUE AND student_id IS NOT NULL;
