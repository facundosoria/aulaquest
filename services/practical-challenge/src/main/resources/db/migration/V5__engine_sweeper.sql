-- V5 engine sweeper: the job that retries the corrections still waiting for the sandbox
-- needs to count its retries, so engine_corrections gets a counter. The new terminal
-- status ERROR (a correction given up after too many retries) is stored as text like
-- the others, so it needs no schema change.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep
-- Hibernate ddl-auto against H2.

ALTER TABLE engine_corrections ADD COLUMN retry_count integer NOT NULL DEFAULT 0;
