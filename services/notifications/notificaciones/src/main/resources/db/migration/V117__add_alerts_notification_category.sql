-- Migration: V117__add_alerts_notification_category.sql
-- Description: Separate critical alerts (high risk, inactivity, expiring academic data, absence)
-- into their own ALERTS category so filtering by Calificaciones/Cursos does not display alerts.

INSERT INTO notification_category (code, default_label, sort_order, active, system_defined, updated_by, created_at, updated_at, version)
VALUES ('ALERTS', 'Alertas', 25, TRUE, FALSE, 'system', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
ON CONFLICT (code) DO UPDATE SET default_label = EXCLUDED.default_label, active = TRUE;

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version)
VALUES
    ('STUDENT_AT_HIGH_RISK', 'ALERTS', 'system', CURRENT_TIMESTAMP, 0),
    ('ACADEMIC_DATA_EXPIRING', 'ALERTS', 'system', CURRENT_TIMESTAMP, 0),
    ('STUDENT_ABSENCE_ALERT', 'ALERTS', 'system', CURRENT_TIMESTAMP, 0),
    ('STUDENT_INACTIVITY', 'ALERTS', 'system', CURRENT_TIMESTAMP, 0),
    ('STUDENT_INACTIVITY_ALERT', 'ALERTS', 'system', CURRENT_TIMESTAMP, 0)
ON CONFLICT (notification_type) DO UPDATE SET category_code = EXCLUDED.category_code, updated_at = CURRENT_TIMESTAMP;
