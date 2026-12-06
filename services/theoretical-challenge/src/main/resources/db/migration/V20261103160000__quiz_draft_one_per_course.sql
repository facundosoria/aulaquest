-- Borrador del creador: un borrador vivo por profesor y por curso (antes, uno por profesor). El curso pasa a ser
-- parte de la clave, asi que los borradores de cursos distintos no se mezclan.

-- Los borradores sin curso (de la version anterior) no tienen clave por curso: se dan de baja (baja logica, sin
-- DELETE por HU20) y se sube la version para que un guardado en vuelo choque en vez de resucitarlos.
UPDATE teoricos.quiz_draft
   SET deleted_at = now(), version = version + 1
 WHERE deleted_at IS NULL AND course_cohort_id IS NULL;

DROP INDEX teoricos.uq_quiz_draft_live_per_professor;
-- Libera el lugar de ese curso al dar de baja el borrador y corta dos primeros guardados simultaneos.
CREATE UNIQUE INDEX uq_quiz_draft_live_per_professor_and_course
    ON teoricos.quiz_draft (organization_id, professor_id, course_cohort_id)
    WHERE deleted_at IS NULL;

-- La columna queda nullable en la base porque las filas dadas de baja de arriba pueden no tener curso (la entidad
-- la declara NOT NULL): un borrador vivo siempre tiene curso.
ALTER TABLE teoricos.quiz_draft
    ADD CONSTRAINT ck_quiz_draft_live_has_course CHECK (deleted_at IS NOT NULL OR course_cohort_id IS NOT NULL);
