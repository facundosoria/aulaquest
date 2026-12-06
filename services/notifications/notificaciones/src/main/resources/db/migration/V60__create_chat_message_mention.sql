-- V60: Mentions of people in the course group chat (HU3/16).
-- One row per message and member it mentions. A message held by moderation is only announced once it
-- is allowed, so the people it names are stored with it instead of living only in the request.
-- Rows go with their message when retention purges it.

CREATE TABLE chat_message_mention (
    message_id UUID NOT NULL,
    mentioned_user_id UUID NOT NULL,
    CONSTRAINT pk_chat_message_mention PRIMARY KEY (message_id, mentioned_user_id),
    CONSTRAINT fk_chat_message_mention_message
        FOREIGN KEY (message_id) REFERENCES chat_message (id) ON DELETE CASCADE
);

-- The bell row a mention produces. Like the other chat templates, it never renders the message body.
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
    ('TPL_CHAT_MENTION', 1, 'CHAT_MENTION',
     'Se te mencionó en {{chat_name}}',
     'Alguien te mencionó en el chat. Abrí la notificación para ver el mensaje.',
     '["chat_name"]',
     '{"chat_name":"la sala grupal"}',
     '{"chat_name":"STRING"}',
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
    ('44444444-1111-4111-8111-111111111120',
     'CHAT_MENTION',
     'Mención en el chat grupal',
     'TPL_CHAT_MENTION',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     TIMESTAMPTZ '2026-10-17T00:00:00Z',
     0,
     TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('CHAT_MENTION', 'CHAT', 'system', TIMESTAMPTZ '2026-10-17T00:00:00Z', 0);
