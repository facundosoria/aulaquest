-- V11 engine correction feedback items: the structured version of the feedback (source,
-- severity, category and, when it can, the file, method and line each item points at),
-- stored as JSON text. It is student-safe by construction: it never holds an expected
-- value nor any code of the tests. Nullable: existing rows and partial corrections have none.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep
-- Hibernate ddl-auto against H2.

ALTER TABLE engine_corrections ADD COLUMN feedback_items text;
