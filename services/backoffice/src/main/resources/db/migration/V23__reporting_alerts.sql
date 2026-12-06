-- =========================================================================
-- V23: Configurable Alerts schema and Row Level Security (#326, #330, HU14)
-- Creates alert_threshold and alert tables in the reporting schema,
-- with course-level check constraints and row level security policies.
-- =========================================================================

CREATE SCHEMA IF NOT EXISTS reporting;

-- Configurable threshold catalog per indicator and course (or global if course_id is NULL).
CREATE TABLE IF NOT EXISTS reporting.alert_threshold (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    indicator   VARCHAR(64)  NOT NULL,
    course_id   VARCHAR(64),
    min_value   NUMERIC(10, 2),
    max_value   NUMERIC(10, 2),
    enabled     BOOLEAN      NOT NULL DEFAULT true,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at  TIMESTAMPTZ,

    CONSTRAINT ck_alert_threshold_indicator_not_blank CHECK (btrim(indicator) <> ''),
    CONSTRAINT ck_alert_threshold_course_not_scope_marker CHECK (course_id IS NULL OR course_id <> 'ALL'),
    CONSTRAINT ck_alert_threshold_course_not_blank CHECK (course_id IS NULL OR btrim(course_id) <> ''),
    CONSTRAINT ck_alert_threshold_min_le_max CHECK (min_value IS NULL OR max_value IS NULL OR min_value <= max_value)
);

CREATE INDEX IF NOT EXISTS idx_alert_threshold_indicator
    ON reporting.alert_threshold (indicator);

CREATE INDEX IF NOT EXISTS idx_alert_threshold_course_id
    ON reporting.alert_threshold (course_id);

CREATE INDEX IF NOT EXISTS idx_alert_threshold_deleted_at
    ON reporting.alert_threshold (deleted_at);

CREATE UNIQUE INDEX IF NOT EXISTS ux_alert_threshold_indicator_course
    ON reporting.alert_threshold (indicator, COALESCE(course_id, ''))
    WHERE deleted_at IS NULL;

-- Internal alert records triggered or resolved by the periodic evaluator.
CREATE TABLE IF NOT EXISTS reporting.alert (
    id             UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    threshold_id   UUID           NOT NULL REFERENCES reporting.alert_threshold (id),
    indicator      VARCHAR(64)    NOT NULL,
    course_id      VARCHAR(64),
    current_value  NUMERIC(10, 2) NOT NULL,
    status         VARCHAR(32)    NOT NULL DEFAULT 'ACTIVE',
    triggered_at   TIMESTAMPTZ    NOT NULL DEFAULT now(),
    resolved_at    TIMESTAMPTZ,
    details        VARCHAR(500),

    CONSTRAINT ck_alert_status CHECK (status IN ('ACTIVE', 'RESOLVED')),
    CONSTRAINT ck_alert_indicator_not_blank CHECK (btrim(indicator) <> ''),
    CONSTRAINT ck_alert_course_not_scope_marker CHECK (course_id IS NULL OR course_id <> 'ALL'),
    CONSTRAINT ck_alert_course_not_blank CHECK (course_id IS NULL OR btrim(course_id) <> '')
);

CREATE INDEX IF NOT EXISTS idx_alert_status
    ON reporting.alert (status);

CREATE INDEX IF NOT EXISTS idx_alert_threshold_id
    ON reporting.alert (threshold_id);

CREATE INDEX IF NOT EXISTS idx_alert_course_id
    ON reporting.alert (course_id);

CREATE UNIQUE INDEX IF NOT EXISTS ux_alert_active_per_threshold
    ON reporting.alert (threshold_id, COALESCE(course_id, ''))
    WHERE status = 'ACTIVE';

-- RLS: Apply course-level policies with FORCE (D-12, V20)
-- Fail-closed for global rows: visible only under 'ALL' scope
ALTER TABLE reporting.alert_threshold ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.alert_threshold FORCE ROW LEVEL SECURITY;
CREATE POLICY alert_threshold_by_course ON reporting.alert_threshold
    USING (current_setting('app.current_course', true) = 'ALL'
           OR course_id = current_setting('app.current_course', true))
    WITH CHECK (current_setting('app.current_course', true) = 'ALL'
                OR course_id = current_setting('app.current_course', true));

ALTER TABLE reporting.alert ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.alert FORCE ROW LEVEL SECURITY;
CREATE POLICY alert_by_course ON reporting.alert
    USING (current_setting('app.current_course', true) = 'ALL'
           OR course_id = current_setting('app.current_course', true))
    WITH CHECK (current_setting('app.current_course', true) = 'ALL'
                OR course_id = current_setting('app.current_course', true));
