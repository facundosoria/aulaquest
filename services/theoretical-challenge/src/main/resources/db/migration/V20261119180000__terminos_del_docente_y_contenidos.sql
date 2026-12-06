-- V20261119180000: lo que el profesor deja para el corrector sin IA del Tema 07 (llm 4.109.0).
--
-- content_items.key_terms: los terminos clave que el profesor ajusta al corregir una pregunta abierta del
-- cuestionario, con sus sinonimos ([{"term": "...", "synonyms": ["..."]}]). Valen para todas las entregas de
-- esa pregunta; null es "que el Tema 07 los elija solo", como hasta ahora.
-- content_items.key_terms_revision: sube cada vez que cambian los terminos de la pregunta.
-- Entra en la Idempotency-Key del pedido de sugerencia: con otro cuerpo, la clave tiene que ser otra. En 0 la
-- clave es la de siempre, asi las sugerencias ya pedidas no cambian.
-- items.key_terms: los mismos terminos en la pregunta del banco, para que el proximo cuestionario que la use
-- arranque con ellos.

ALTER TABLE teoricos.content_items ADD COLUMN IF NOT EXISTS key_terms JSONB;
ALTER TABLE teoricos.content_items ADD COLUMN IF NOT EXISTS key_terms_revision INTEGER NOT NULL DEFAULT 0;
ALTER TABLE teoricos.content_items ADD CONSTRAINT ck_content_items_key_terms_revision
    CHECK (key_terms_revision >= 0);
ALTER TABLE teoricos.items ADD COLUMN IF NOT EXISTS key_terms JSONB;
