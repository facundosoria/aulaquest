-- V20261112180000: Penalizaciones, biblioteca de penalizaciones del curso.
--
-- Una penalizacion tiene la misma forma que un criterio (clave, nombre y descripcion; en un conjunto, ademas el peso,
-- que aca es el porcentaje de la pregunta que descuenta). Por eso no se crean tablas nuevas: las de la biblioteca de
-- criterios y rubricas (V20261101141125) suman la columna kind, que separa las dos bibliotecas.
-- 1) saved_criterion.kind: CRITERION (criterio suelto) o PENALTY (penalizacion suelta).
-- 2) saved_rubric.kind: CRITERION (rubrica) o PENALTY (conjunto de penalizaciones).
-- Las versiones y los elementos de un conjunto no la llevan: siempre se llega a ellos por su cabecera.
--
-- El DEFAULT solo sirve para agregar la columna NOT NULL; se quita enseguida para que la app diga siempre el tipo.
-- Que los pesos de un conjunto sumen hasta 100 lo valida la app con RubricCriteriaRules, como en la pregunta.
--
-- No hace falta GRANT: no hay tablas nuevas.

ALTER TABLE teoricos.saved_criterion ADD COLUMN kind VARCHAR(16) NOT NULL DEFAULT 'CRITERION';
ALTER TABLE teoricos.saved_criterion ALTER COLUMN kind DROP DEFAULT;
ALTER TABLE teoricos.saved_criterion
    ADD CONSTRAINT ck_saved_criterion_kind CHECK (kind IN ('CRITERION', 'PENALTY'));

ALTER TABLE teoricos.saved_rubric ADD COLUMN kind VARCHAR(16) NOT NULL DEFAULT 'CRITERION';
ALTER TABLE teoricos.saved_rubric ALTER COLUMN kind DROP DEFAULT;
ALTER TABLE teoricos.saved_rubric
    ADD CONSTRAINT ck_saved_rubric_kind CHECK (kind IN ('CRITERION', 'PENALTY'));

-- Los buscadores listan lo vivo de un curso y de un tipo.
DROP INDEX teoricos.idx_saved_criterion_active_by_course;
CREATE INDEX idx_saved_criterion_active_by_course
    ON teoricos.saved_criterion (organization_id, course_cohort_id, kind) WHERE deleted_at IS NULL;
DROP INDEX teoricos.idx_saved_rubric_active_by_course;
CREATE INDEX idx_saved_rubric_active_by_course
    ON teoricos.saved_rubric (organization_id, course_cohort_id, kind) WHERE deleted_at IS NULL;
