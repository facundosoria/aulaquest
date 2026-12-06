-- Migration: V76__seed_student_absence_alert.sql
-- Description: Bell notification of an absence alert. tpi-course publishes STUDENT_ABSENCE_ALERT to
-- notifications.events when a student reaches the absence threshold of a cohort. The student in
-- payload.student_id receives it and the link comes from payload.target_url.

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('STUDENT_ABSENCE_ALERT', 'COURSES', 'system', TIMESTAMPTZ '2026-10-22T00:00:00Z', 0);

INSERT INTO notification_templates (template_id, version, event_type, title_template, body_template,
                                    required_variables, fallback_values, variable_types, status,
                                    updated_by_admin_id, updated_at) VALUES
    ('TPL_STUDENT_ABSENCE_ALERT', 1, 'STUDENT_ABSENCE_ALERT', 'Estás en alerta por faltas',
     'Estás en alerta en {{course_name}}. Revisá tu asistencia.',
     '["course_name"]', '{"course_name":"tu curso"}', '{}', 'APROBADA', 'system',
     TIMESTAMPTZ '2026-10-22T00:00:00Z');

INSERT INTO notification_trigger_catalog (id, trigger_id, trigger_name, template_id, status, channel,
                                          updated_by_admin_id, created_at, updated_at, version,
                                          system_required) VALUES
    ('aaaaaaaa-1111-4111-8111-111111113001', 'STUDENT_ABSENCE_ALERT', 'Alerta de faltas',
     'TPL_STUDENT_ABSENCE_ALERT', 'ACTIVO', 'IN_APP', 'system',
     TIMESTAMPTZ '2026-10-22T00:00:00Z', TIMESTAMPTZ '2026-10-22T00:00:00Z', 0, TRUE);
