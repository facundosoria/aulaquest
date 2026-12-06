-- V31 durable Sandbox dispatch intent (SES-015, GIT-014): the deadline freeze records, in the same
-- transaction, that the frozen delivery still has to reach the evaluation. dispatch_pending stays
-- true until the evaluation was acknowledged, so the deadline sweep can retry it after a failed
-- dispatch or a restart. Attempts frozen before this migration never had the intent recorded and
-- keep the default (false). The partial index serves the retry query and stays tiny: only the
-- attempts with an unacknowledged dispatch are in it.
-- This script only runs in the prod profile (Flyway enabled), while dev/tests keep Hibernate
-- ddl-auto against H2.

ALTER TABLE attempts ADD COLUMN dispatch_pending boolean NOT NULL DEFAULT false;

CREATE INDEX idx_attempts_dispatch_pending ON attempts (attempt_id) WHERE dispatch_pending;
