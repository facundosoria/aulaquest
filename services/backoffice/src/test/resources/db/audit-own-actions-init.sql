CREATE SCHEMA administration;
CREATE TABLE administration.audit_test_baseline (id INTEGER PRIMARY KEY);
CREATE ROLE backoffice_rls NOLOGIN;
CREATE SCHEMA reporting;
-- Only the local action table is needed beside the real V178 audit migration.
CREATE TABLE reporting.alert_threshold (
    id UUID PRIMARY KEY,
    organization_id UUID NOT NULL,
    indicator VARCHAR(64) NOT NULL,
    course_id VARCHAR(64),
    min_value NUMERIC(10,2),
    max_value NUMERIC(10,2),
    enabled BOOLEAN NOT NULL,
    duration_minutes INTEGER,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ
);
