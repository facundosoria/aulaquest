-- V8 engine correction feedback: the feedback the engine generates for the student and
-- the reason a correction ended in a terminal status that is not a plain success
-- (STUDENT_NO_COMPILE, ENVIRONMENT_COMPILE_ERROR, STUDENT_JVM_EXIT,
-- ENVIRONMENT_UNEXPECTED_EXIT, RETRY_EXHAUSTED) are stored, so they can be read later.
-- Both columns are nullable: existing rows and partial corrections have neither.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep
-- Hibernate ddl-auto against H2.

ALTER TABLE engine_corrections ADD COLUMN feedback text;
ALTER TABLE engine_corrections ADD COLUMN reason varchar(40);
