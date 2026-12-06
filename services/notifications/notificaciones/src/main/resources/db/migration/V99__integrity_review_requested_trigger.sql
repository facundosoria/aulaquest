-- V99: Integrity review notice from the theoretical challenges service (G04).
-- One event type on notifications.events, one approved template and one mandatory IN_APP trigger.
-- The recipient is the student in payload.student_id (RecipientPolicy.STUDENT, the default).
-- The payload also carries course_id, challenge_title and teacher_name, always null and ignored.
-- The body is only the professor's message: a prefix built from challenge_title would always render
-- its fallback and a 500-char message would exceed the 500-char body limit and be truncated.
-- trigger_id is the event_type the runtime looks up, and template_id must match the approved template
-- or the notification is delivered with the raw payload.

INSERT INTO notification_templates (
    template_id,
    version,
    event_type,
    title_template,
    body_template,
    required_variables,
    fallback_values,
    variable_types,
    status,
    updated_by_admin_id,
    updated_at
) VALUES
    ('TPL_INTEGRITY_REVIEW_REQUESTED', 1, 'INTEGRITY_REVIEW_REQUESTED',
     'Tu profe quiere hablar con vos',
     '{{message}}',
     '["message"]',
     '{}',
     '{"message":"STRING"}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-24T00:00:00Z');

INSERT INTO notification_trigger_catalog (
    id,
    trigger_id,
    trigger_name,
    template_id,
    status,
    channel,
    updated_by_admin_id,
    created_at,
    updated_at,
    version,
    system_required
) VALUES
    ('88888888-1111-4111-8111-111111111143',
     'INTEGRITY_REVIEW_REQUESTED',
     'Revisión de integridad solicitada por el docente',
     'TPL_INTEGRITY_REVIEW_REQUESTED',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-24T00:00:00Z',
     TIMESTAMPTZ '2026-10-24T00:00:00Z',
     0,
     TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('INTEGRITY_REVIEW_REQUESTED', 'CHALLENGES', 'system', TIMESTAMPTZ '2026-10-24T00:00:00Z', 0);
