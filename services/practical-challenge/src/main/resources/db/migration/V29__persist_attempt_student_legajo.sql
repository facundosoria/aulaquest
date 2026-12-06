-- Preserve the authoritative Users legajo used to name each isolated attempt repository.
-- Legacy rows remain null and are therefore treated as evidence-only.
ALTER TABLE attempts ADD COLUMN student_legajo varchar(64);
