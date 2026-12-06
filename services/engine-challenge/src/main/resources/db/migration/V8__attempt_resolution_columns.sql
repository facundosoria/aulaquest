-- G09-HU08: entrega, corrección diferida y veredicto.
-- Agrega las columnas de duración de resolución y fingerprint de la respuesta.
-- Las columnas active_attempt_key y closure_reason ya fueron incorporadas en migraciones anteriores.

ALTER TABLE attempt ADD COLUMN IF NOT EXISTS resolution_duration_seconds BIGINT;
ALTER TABLE attempt ADD COLUMN IF NOT EXISTS resolution_fingerprint VARCHAR(64);
