-- Migration: V43__create_notification_categories.sql
-- Description: Admin-editable catalog that groups notification types into categories for the bell
-- filter. The category code doubles as the frontend transloco key (notifications.categories.<code>);
-- default_label is the Spanish fallback for categories created at runtime without a translation.
-- A type with no mapping, or mapped to an inactive category, resolves to OTHER at read time.

CREATE TABLE notification_category (
    code VARCHAR(50) PRIMARY KEY,
    default_label VARCHAR(100) NOT NULL,
    sort_order INTEGER NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    system_defined BOOLEAN NOT NULL DEFAULT FALSE,
    updated_by VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_notification_category_code CHECK (code ~ '^[A-Z][A-Z0-9_]*$'),
    CONSTRAINT chk_notification_category_system_active CHECK (NOT system_defined OR active)
);

CREATE TABLE notification_type_category (
    notification_type VARCHAR(50) PRIMARY KEY,
    category_code VARCHAR(50) NOT NULL,
    updated_by VARCHAR(120) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_notification_type_category_category
        FOREIGN KEY (category_code) REFERENCES notification_category (code),
    CONSTRAINT chk_notification_type_category_type CHECK (notification_type ~ '^[A-Z][A-Z0-9_]*$')
);

CREATE INDEX idx_notification_type_category_category ON notification_type_category (category_code);

CREATE TABLE notification_category_audit (
    id BIGSERIAL PRIMARY KEY,
    target_kind VARCHAR(20) NOT NULL,
    target_key VARCHAR(50) NOT NULL,
    action VARCHAR(20) NOT NULL,
    admin_id VARCHAR(120) NOT NULL,
    reason TEXT NOT NULL,
    previous_snapshot TEXT,
    new_snapshot TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_notification_category_audit_kind CHECK (target_kind IN ('CATEGORY', 'TYPE_MAPPING')),
    CONSTRAINT chk_notification_category_audit_action CHECK (action IN ('CREATE', 'UPDATE', 'DELETE'))
);

CREATE INDEX idx_notification_category_audit_target
    ON notification_category_audit (target_kind, target_key, created_at);

-- Append-only, same as trigger_catalog_audit.
CREATE OR REPLACE FUNCTION prevent_notification_category_audit_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'notification_category_audit is append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_notification_category_audit_immutable
    BEFORE UPDATE OR DELETE ON notification_category_audit
    FOR EACH ROW EXECUTE FUNCTION prevent_notification_category_audit_mutation();

-- Seed: categories agreed for the first version of the filter.
INSERT INTO notification_category (code, default_label, sort_order, active, system_defined, updated_by,
                                   created_at, updated_at, version) VALUES
    ('CHALLENGES', 'Desafíos', 10, TRUE, FALSE, 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('COURSES', 'Cursos', 20, TRUE, FALSE, 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('CHAT', 'Mensajes', 30, TRUE, FALSE, 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('MARKET', 'Mercado', 40, TRUE, FALSE, 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('ACCOUNT', 'Cuenta', 50, TRUE, FALSE, 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('SYSTEM', 'Sistema y gestión', 60, TRUE, FALSE, 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('OTHER', 'Otros', 999, TRUE, TRUE, 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0);

-- Seed: event types that reach the bell today.
INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('CHALLENGE_PUBLISHED', 'CHALLENGES', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('CHALLENGE_COMPLETED', 'CHALLENGES', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('RANKING_PERCENTILE_REACHED', 'CHALLENGES', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('COURSE_COHORT_ACTIVATED', 'COURSES', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('ACADEMIC_DATA_EXPIRING', 'COURSES', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('STUDENT_AT_HIGH_RISK', 'COURSES', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('CHAT_MESSAGE_SENT', 'CHAT', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('CHAT_UNREAD_MESSAGES', 'CHAT', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('CHAT_APPEAL_OPENED', 'CHAT', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('APPEAL_RESOLUTION', 'CHAT', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('EXTERNAL_GROUP_BROADCAST', 'CHAT', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('MODERATION_INCIDENT_CREATED', 'CHAT', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('NEW_TRADE_AVAILABLE', 'MARKET', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('AUCTION_START', 'MARKET', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('PASSWORD_CHANGED', 'ACCOUNT', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('INCOMPLETE_PROFILE', 'ACCOUNT', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('PENDING_TOUR', 'ACCOUNT', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('EXPORT_READY', 'SYSTEM', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('DATA_RETENTION_EXPIRING', 'SYSTEM', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('PREAVISO_90D_CONSERVACION', 'SYSTEM', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('VENCIMIENTO_5A_CONSERVACION', 'SYSTEM', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('DRAFT_COURSE_CALIBRATION_MISSING', 'SYSTEM', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('AI_GOVERNANCE_ALERT', 'SYSTEM', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('CURSO_SIN_CALIBRACION', 'SYSTEM', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('DESVIO_RECALIBRACION', 'SYSTEM', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0),
    ('EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE', 'SYSTEM', 'system', TIMESTAMPTZ '2026-10-15T00:00:00Z', 0);
