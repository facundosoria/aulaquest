-- V20261024142623: devolucion del docente en las preguntas abiertas (HU121).
--
-- La justification de la IA es solo para el docente (contrato del corrector, regla 3). Lo que ve el
-- alumno es la devolucion que el docente confirma al corregir: puede partir de esa justificacion y
-- editarla. ai_assisted marca que la nota se asento aceptando una sugerencia con ai_outcome APPLIED.
--
-- Son columnas nuevas sobre una tabla existente: no se reescribe ningun CHECK (CONTRIBUTING.md, seccion 8).
ALTER TABLE teoricos.manual_correction ADD COLUMN IF NOT EXISTS teacher_feedback TEXT;

ALTER TABLE teoricos.manual_correction ADD COLUMN IF NOT EXISTS ai_assisted BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE teoricos.manual_correction ADD CONSTRAINT ck_manual_correction_feedback_length
    CHECK (teacher_feedback IS NULL OR char_length(teacher_feedback) <= 2000);
