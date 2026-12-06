-- Cola durable de creación de cursos por importación: el POST encola y
-- responde 202; un worker crea el curso y el cliente consulta el estado.
ALTER TABLE cohort_import ADD COLUMN locked_by VARCHAR(128);
ALTER TABLE cohort_import ADD COLUMN locked_until TIMESTAMP;
ALTER TABLE cohort_import ADD COLUMN heartbeat_at TIMESTAMP;
ALTER TABLE cohort_import ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE cohort_import ADD COLUMN next_attempt_at TIMESTAMP;
ALTER TABLE cohort_import ADD COLUMN last_error_code VARCHAR(64);
ALTER TABLE cohort_import ADD COLUMN violations JSONB;
ALTER TABLE cohort_import ADD COLUMN creator_gestor BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE cohort_import SET next_attempt_at = created_at WHERE next_attempt_at IS NULL;

CREATE INDEX idx_cohort_import_claim ON cohort_import(status, next_attempt_at);
