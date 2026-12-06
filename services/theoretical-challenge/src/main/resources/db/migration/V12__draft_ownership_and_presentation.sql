-- HU47 reutiliza el borrador unico por delivery_id de HU16 (V10).
-- Filas anteriores sin propietario/presentacion no autorizan lectura ni escritura.
ALTER TABLE teoricos.draft_attempt ADD COLUMN student_id VARCHAR(255);
ALTER TABLE teoricos.draft_attempt ADD COLUMN presented_versions JSONB;
-- HU14 identifica contenido por UUID; no inventamos una version del contenido.
ALTER TABLE teoricos.draft_attempt ALTER COLUMN version DROP NOT NULL;
