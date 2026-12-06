-- Pin an attempt to the publication it started from. Additive and nullable: attempts of challenges that were never
-- published (every legacy and v1 attempt) keep both columns empty, and no existing row is touched.
ALTER TABLE attempt_template_bindings ADD COLUMN publication_id uuid;
ALTER TABLE attempt_template_bindings ADD COLUMN publication_revision varchar(64);
