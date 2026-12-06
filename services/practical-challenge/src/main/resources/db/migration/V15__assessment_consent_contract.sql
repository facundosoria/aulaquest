-- V15 assessment consent contract (HU-03): the version column is called consent_version, and a
-- session has exactly one consent, so session_id is unique. V13 is already merged, so it is
-- not edited. This script only runs in the prod profile (Flyway enabled), while dev/tests keep
-- Hibernate ddl-auto against H2.

ALTER TABLE assessment_consents RENAME COLUMN version TO consent_version;
ALTER TABLE assessment_consents ADD CONSTRAINT uq_consent_session UNIQUE (session_id);
