-- =========================================================================
-- V37: Configurable alert duration and notification metadata (S3-27, HU23).
-- Adds duration_minutes to alert_threshold and alert with CHECK constraint (>= 15 and multiple of 15),
-- and notified_at / notified_by to alert for notification dispatch tracking.
-- =========================================================================

-- Add duration_minutes to alert_threshold with CHECK (>= 15 and multiple of 15)
ALTER TABLE reporting.alert_threshold
    ADD COLUMN IF NOT EXISTS duration_minutes INTEGER;

ALTER TABLE reporting.alert_threshold
    DROP CONSTRAINT IF EXISTS ck_alert_threshold_duration_minutes;

ALTER TABLE reporting.alert_threshold
    ADD CONSTRAINT ck_alert_threshold_duration_minutes
    CHECK (duration_minutes IS NULL OR (duration_minutes >= 15 AND duration_minutes % 15 = 0));

-- Add duration_minutes, notified_at, notified_by to alert
ALTER TABLE reporting.alert
    ADD COLUMN IF NOT EXISTS duration_minutes INTEGER,
    ADD COLUMN IF NOT EXISTS notified_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS notified_by VARCHAR(64);

ALTER TABLE reporting.alert
    DROP CONSTRAINT IF EXISTS ck_alert_duration_minutes;

ALTER TABLE reporting.alert
    ADD CONSTRAINT ck_alert_duration_minutes
    CHECK (duration_minutes IS NULL OR (duration_minutes >= 15 AND duration_minutes % 15 = 0));

CREATE INDEX IF NOT EXISTS idx_alert_notified_at
    ON reporting.alert (notified_at);

COMMENT ON COLUMN reporting.alert_threshold.duration_minutes IS
    'Evaluation frequency or duration in minutes; must be >= 15 and multiple of 15 (S3-27).';

COMMENT ON COLUMN reporting.alert.duration_minutes IS
    'Duration in minutes of the alert condition; must be >= 15 and multiple of 15 (S3-27).';

COMMENT ON COLUMN reporting.alert.notified_at IS
    'Timestamp when students affected by this alert were notified (S3-27, HU23).';

COMMENT ON COLUMN reporting.alert.notified_by IS
    'Identifier of the user who dispatched the student notification (S3-27, HU23).';
