-- Borrador del creador: un solo borrador vivo por profesor. El curso se guarda como dato propio del borrador
-- (sin foranea: el curso es de Cursos), y el id ya no lo elige el cliente.
ALTER TABLE teoricos.quiz_draft ADD COLUMN course_cohort_id UUID;

-- Si habia varios borradores vivos por profesor, queda el mas reciente; el resto se da de baja (baja logica,
-- sin DELETE por HU20) y se sube la version para que un guardado en vuelo choque en vez de resucitarlo.
UPDATE teoricos.quiz_draft d
   SET deleted_at = now(), version = d.version + 1
 WHERE d.deleted_at IS NULL
   AND d.id <> (SELECT x.id FROM teoricos.quiz_draft x
                 WHERE x.organization_id = d.organization_id AND x.professor_id = d.professor_id
                   AND x.deleted_at IS NULL
                 ORDER BY x.updated_at DESC, x.id LIMIT 1);

DROP INDEX teoricos.idx_quiz_draft_organization_professor;
-- Libera el lugar al dar de baja el borrador y corta dos primeros guardados simultaneos.
CREATE UNIQUE INDEX uq_quiz_draft_live_per_professor
    ON teoricos.quiz_draft (organization_id, professor_id)
    WHERE deleted_at IS NULL;
