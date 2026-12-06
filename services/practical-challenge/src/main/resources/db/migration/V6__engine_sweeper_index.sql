-- V6 engine sweeper index: the sweeper looks for the partial corrections older than a
-- threshold on every sweep (WHERE status = 'PARTIAL' AND creation_datetime < ?, oldest
-- first), so it gets a composite index instead of scanning engine_corrections.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep
-- Hibernate ddl-auto against H2.

CREATE INDEX idx_engine_corrections_status_created ON engine_corrections (status, creation_datetime);
