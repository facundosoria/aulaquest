-- Keep removed alerts for traceability while excluding them from operational queries.
ALTER TABLE reporting.alert ADD COLUMN deleted_at TIMESTAMPTZ;

-- A removed active alert must not prevent a later breach from creating a new one.
DROP INDEX reporting.ux_alert_active_per_threshold;
CREATE UNIQUE INDEX ux_alert_active_per_threshold
    ON reporting.alert (threshold_id, COALESCE(course_id, ''))
    WHERE status = 'ACTIVE' AND deleted_at IS NULL;

COMMENT ON COLUMN reporting.alert.deleted_at IS
    'Logical removal timestamp; original lifecycle and notification fields are retained.';
