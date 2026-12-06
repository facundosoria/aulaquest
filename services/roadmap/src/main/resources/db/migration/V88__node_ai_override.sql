-- IA por nodo: `null` = sin override, la decisión vuelve al desafío y a la cohorte.
-- Antes `uses_ai` era obligatorio y nacía apagado, así que un nodo no podía heredar.
ALTER TABLE node
    ALTER COLUMN uses_ai DROP DEFAULT;

ALTER TABLE node
    ALTER COLUMN uses_ai DROP NOT NULL;

-- Asistentes que el nodo puede pedir: TUTOR, CORRECTOR, ambos separados por coma.
-- null = sin override (hereda los del desafío); cadena vacía = ninguno.
ALTER TABLE node
    ADD COLUMN ai_roles VARCHAR(64);
