-- V20261020174553: HU100 - orden aleatorio de las preguntas del cuestionario.
--
-- 1) contents.shuffle_questions: lo elige el profesor al componer. El DEFAULT deja a los
--    contenidos ya compuestos con el orden del profesor (CA4).
ALTER TABLE teoricos.contents
    ADD COLUMN IF NOT EXISTS shuffle_questions BOOLEAN NOT NULL DEFAULT FALSE;

-- 2) draft_attempt.question_order: el orden sorteado para ese intento, como arreglo JSON de
--    item_version_id. Se sortea la primera vez que el alumno lee el intento y no cambia mas, asi
--    al recargar ve lo mismo y la correccion se puede reproducir (CA2). Queda null cuando el
--    contenido no mezcla: el orden es el del profesor y no hay nada sorteado que guardar.
ALTER TABLE teoricos.draft_attempt
    ADD COLUMN IF NOT EXISTS question_order JSONB;
