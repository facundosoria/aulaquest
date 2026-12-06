-- V20261020193119: HU51 - Confirmacion del impacto antes de guardar (CI-54, CI-66).
--
-- 1. contents.course_cohort_id: la cohorte de Cursos (Tema 02) del contenido. Se valida contra Cursos al
--    componer y no cambia despues. NULL es un contenido sin curso identificado (los anteriores a esta
--    migracion, los compuestos sin contexto de curso y las copias del marketplace).
-- 2. course_cohort_state: la proyeccion local de las cohortes archivadas, que llena COURSE_COHORT_ARCHIVED
--    de courses.events. Con ella se rechaza la edicion de una pregunta de un curso archivado.
--
-- CI-76: timestamptz. Los permisos del usuario de la app salen de ALTER DEFAULT PRIVILEGES (V2), sin DELETE
-- ni TRUNCATE (HU20).

ALTER TABLE teoricos.contents ADD COLUMN IF NOT EXISTS course_cohort_id UUID;

-- La guarda de archivado busca los contenidos de una cohorte.
CREATE INDEX IF NOT EXISTS ix_contents_course_cohort_id ON teoricos.contents (course_cohort_id)
    WHERE course_cohort_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS teoricos.course_cohort_state (
    course_cohort_id UUID        PRIMARY KEY,
    archived_at      TIMESTAMPTZ NOT NULL,
    received_at      TIMESTAMPTZ NOT NULL,
    deleted_at       TIMESTAMPTZ
);
