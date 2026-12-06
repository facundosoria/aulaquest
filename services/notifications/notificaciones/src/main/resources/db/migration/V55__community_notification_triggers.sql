-- V55: Community (G08) notifications on community.events (issue #203).
-- One approved template and one mandatory IN_APP trigger per event type, plus the bell category.
-- trigger_id is the event_type the runtime looks up, and template_id must match the approved
-- template or the notification is delivered with the raw payload.
-- The recipient is payload.recipient_user_id (RecipientPolicy.RECIPIENT_USER).
-- Copy proposed by community-service (G08) in issue #203 and approved by notifications. Change
-- it later with a new template version, never by editing this file.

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
    ('TPL_COMMUNITY_ANSWER_RECEIVED', 1, 'COMMUNITY_ANSWER_RECEIVED',
     'Nueva respuesta a tu pregunta',
     'Alguien respondió tu pregunta «{{post_title}}». La respuesta ya está disponible en la comunidad.',
     '["post_title"]',
     '{"post_title":"sin título"}',
     '{"post_title":"STRING"}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z'),

    ('TPL_COMMUNITY_COMMENT_RECEIVED', 1, 'COMMUNITY_COMMENT_RECEIVED',
     'Nuevo comentario en tu publicación',
     'Alguien comentó una de tus publicaciones en la comunidad. El comentario ya está disponible.',
     '[]',
     '{}',
     '{}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z'),

    ('TPL_COMMUNITY_ANSWER_ACCEPTED', 1, 'COMMUNITY_ANSWER_ACCEPTED',
     'Tu respuesta fue aceptada',
     'El autor de la pregunta marcó tu respuesta como aceptada. Gracias por ayudar a la comunidad.',
     '[]',
     '{}',
     '{}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z'),

    ('TPL_COMMUNITY_CONTENT_MODERATED', 1, 'COMMUNITY_CONTENT_MODERATED',
     'Tu contenido fue moderado',
     'Un moderador revisó una de tus publicaciones en la comunidad y tomó una acción sobre ella.',
     '[]',
     '{}',
     '{}',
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
    ('66666666-1111-4111-8111-111111111120',
     'COMMUNITY_ANSWER_RECEIVED',
     'Respuesta recibida en la comunidad',
     'TPL_COMMUNITY_ANSWER_RECEIVED',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     0,
     TRUE),

    ('66666666-1111-4111-8111-111111111121',
     'COMMUNITY_COMMENT_RECEIVED',
     'Comentario recibido en la comunidad',
     'TPL_COMMUNITY_COMMENT_RECEIVED',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     0,
     TRUE),

    ('66666666-1111-4111-8111-111111111122',
     'COMMUNITY_ANSWER_ACCEPTED',
     'Respuesta aceptada en la comunidad',
     'TPL_COMMUNITY_ANSWER_ACCEPTED',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     0,
     TRUE),

    ('66666666-1111-4111-8111-111111111123',
     'COMMUNITY_CONTENT_MODERATED',
     'Contenido moderado en la comunidad',
     'TPL_COMMUNITY_CONTENT_MODERATED',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     0,
     TRUE);

INSERT INTO notification_category (code, default_label, sort_order, active, system_defined, updated_by,
                                   created_at, updated_at, version) VALUES
    ('COMMUNITY', 'Comunidad', 70, TRUE, FALSE, 'system', TIMESTAMPTZ '2026-10-17T00:00:00Z', TIMESTAMPTZ '2026-10-17T00:00:00Z', 0);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('COMMUNITY_ANSWER_RECEIVED', 'COMMUNITY', 'system', TIMESTAMPTZ '2026-10-17T00:00:00Z', 0),
    ('COMMUNITY_COMMENT_RECEIVED', 'COMMUNITY', 'system', TIMESTAMPTZ '2026-10-17T00:00:00Z', 0),
    ('COMMUNITY_ANSWER_ACCEPTED', 'COMMUNITY', 'system', TIMESTAMPTZ '2026-10-17T00:00:00Z', 0),
    ('COMMUNITY_CONTENT_MODERATED', 'COMMUNITY', 'system', TIMESTAMPTZ '2026-10-17T00:00:00Z', 0);
