-- V30: Seed chat notification templates and catalog triggers (T07).
-- The templates intentionally never render the message body.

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
    ('TPL_CHAT_MESSAGE_SENT', 1, 'CHAT_MESSAGE_SENT',
     'Nuevo mensaje',
     'Alguien te envió un mensaje. Ingresa a la plataforma para leerlo y responderle.',
     '[]',
     '{}',
     '{}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-06T00:00:00Z'),

    ('TPL_CHAT_UNREAD_MESSAGES', 1, 'CHAT_UNREAD_MESSAGES',
     'Mensajes sin leer ({{unread_count}})',
     'Hay mensajes nuevos en tu conversación desde el {{window_started_at}}. Ingresa a la plataforma para leerlos.',
     '["unread_count","window_started_at"]',
     '{}',
     '{"unread_count":"NUMBER","window_started_at":"DATE"}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-06T00:00:00Z');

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
    ('44444444-1111-4111-8111-111111111118',
     'CHAT_MESSAGE_SENT',
     'Mensaje de chat recibido',
     'TPL_CHAT_MESSAGE_SENT',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-06T00:00:00Z',
     TIMESTAMPTZ '2026-10-06T00:00:00Z',
     0,
     TRUE),

    ('44444444-1111-4111-8111-111111111119',
     'CHAT_UNREAD_MESSAGES',
     'Mensajes de chat sin leer',
     'TPL_CHAT_UNREAD_MESSAGES',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-06T00:00:00Z',
     TIMESTAMPTZ '2026-10-06T00:00:00Z',
     0,
     TRUE);
