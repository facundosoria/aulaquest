-- Trigger catalog (US2/US3). Applies only under the kafka profile (Flyway stays
-- disabled on H2 in tests; the plpgsql trigger below is Postgres-only).
--
-- Enum columns use VARCHAR + CHECK constraints instead of native Postgres ENUM
-- types so the entity mapping (@Enumerated(STRING)) stays compatible with both
-- H2 (test schemas) and Postgres (runtime).

CREATE TABLE notification_trigger_catalog (
    id UUID PRIMARY KEY,
    trigger_id VARCHAR(120) NOT NULL,
    trigger_name VARCHAR(200) NOT NULL,
    template_id VARCHAR(120) NOT NULL,
    status VARCHAR(20) NOT NULL,
    channel VARCHAR(20) NOT NULL,
    updated_by_admin_id VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uk_notification_trigger_catalog_trigger_id UNIQUE (trigger_id),
    CONSTRAINT chk_notification_trigger_catalog_status
        CHECK (status IN ('ACTIVO', 'INACTIVO')),
    CONSTRAINT chk_notification_trigger_catalog_channel
        CHECK (channel IN ('IN_APP'))
);

CREATE INDEX idx_notification_trigger_catalog_status
    ON notification_trigger_catalog (status);

CREATE TABLE trigger_catalog_audit (
    id BIGSERIAL PRIMARY KEY,
    trigger_id VARCHAR(120) NOT NULL,
    action VARCHAR(20) NOT NULL,
    admin_id VARCHAR(120) NOT NULL,
    reason TEXT NOT NULL,
    previous_snapshot TEXT,
    new_snapshot TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_trigger_catalog_audit_action
        CHECK (action IN ('CREATE', 'UPDATE'))
);

CREATE INDEX idx_trigger_catalog_audit_trigger_created
    ON trigger_catalog_audit (trigger_id, created_at);

-- Append-only enforcement at the database level: audit rows can never be
-- updated or deleted, regardless of the application layer.
CREATE OR REPLACE FUNCTION prevent_trigger_catalog_audit_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'trigger_catalog_audit is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_trigger_catalog_audit_immutable
    BEFORE UPDATE OR DELETE ON trigger_catalog_audit
    FOR EACH ROW EXECUTE FUNCTION prevent_trigger_catalog_audit_mutation();