-- Attendance module: configurable QR rotation time and per-type alert rules.

ALTER TABLE attendance_settings
    ADD COLUMN qr_step_seconds INT NOT NULL DEFAULT 4
        CHECK (qr_step_seconds BETWEEN 3 AND 30);

CREATE TABLE attendance_alert_rule (
    settings_id UUID NOT NULL REFERENCES attendance_settings(id) ON DELETE CASCADE,
    type VARCHAR(30) NOT NULL CHECK (type IN (
        'SHARED_DEVICE', 'OTHER_STUDENT_DEVICE', 'POSSIBLE_INCOGNITO',
        'NEW_DEVICE', 'NETWORK_CHANGED', 'EXTERNAL_NETWORK')),
    level VARCHAR(10) NOT NULL CHECK (level IN ('HIGH', 'MEDIUM', 'LOW')),
    visible BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (settings_id, type)
);

-- Existing cohorts keep what they had: each type starts with its old level and that level's visibility.
INSERT INTO attendance_alert_rule (settings_id, type, level, visible)
SELECT s.id, t.type, t.level,
       CASE t.level
           WHEN 'HIGH' THEN s.alert_high_visible
           WHEN 'MEDIUM' THEN s.alert_medium_visible
           ELSE s.alert_low_visible
       END
FROM attendance_settings s
CROSS JOIN (VALUES
    ('SHARED_DEVICE', 'HIGH'),
    ('OTHER_STUDENT_DEVICE', 'HIGH'),
    ('POSSIBLE_INCOGNITO', 'MEDIUM'),
    ('NEW_DEVICE', 'MEDIUM'),
    ('NETWORK_CHANGED', 'MEDIUM'),
    ('EXTERNAL_NETWORK', 'LOW')) AS t(type, level);

-- The per-level switches are replaced by the per-type rules, so they stop hiding anything.
UPDATE attendance_settings
SET alert_high_visible = TRUE, alert_medium_visible = TRUE, alert_low_visible = TRUE;
