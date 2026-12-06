-- V20261110120000: el profesor decide si el alumno ve la correccion al terminar el cuestionario.
--
-- contents.show_correction: lo elige el profesor al componer. El DEFAULT TRUE deja a los contenidos
-- ya compuestos como estaban: el alumno sigue viendo la correccion pregunta por pregunta (la nota no cambia).
ALTER TABLE teoricos.contents
    ADD COLUMN IF NOT EXISTS show_correction BOOLEAN NOT NULL DEFAULT TRUE;
