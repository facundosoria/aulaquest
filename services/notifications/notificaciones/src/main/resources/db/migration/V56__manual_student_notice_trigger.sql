-- V56: Manual pedagogical notice from the backoffice (Tema 12, HU24 / S3-31) on notifications.events.
-- The docente writes the text, so the template body is payload.reason. If reason is missing or null
-- the fallback keeps the notice readable. The recipient is payload.student_id (RecipientPolicy.STUDENT).
-- trigger_id is the event_type the runtime looks up, and template_id must match the approved template
-- or the notification is delivered with the raw payload.
-- Numbered V56 because V55 belongs to the community notifications (issue #203).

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
    ('TPL_MANUAL_STUDENT_NOTICE_REQUESTED', 1, 'MANUAL_STUDENT_NOTICE_REQUESTED',
     'Aviso de tu docente',
     '{{reason}}',
     '["reason"]',
     '{"reason":"Tu docente te envió un aviso. Ingresa a la plataforma para verlo."}',
     '{"reason":"STRING"}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z');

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
    ('77777777-1111-4111-8111-111111111130',
     'MANUAL_STUDENT_NOTICE_REQUESTED',
     'Aviso manual del docente',
     'TPL_MANUAL_STUDENT_NOTICE_REQUESTED',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     0,
     TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('MANUAL_STUDENT_NOTICE_REQUESTED', 'COURSES', 'system', TIMESTAMPTZ '2026-10-17T00:00:00Z', 0);
