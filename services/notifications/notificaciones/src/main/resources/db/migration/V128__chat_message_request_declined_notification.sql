-- Registers the bell notification that tells a requester their message request was declined.
-- Chat events are keyed by type: the category filter resolves CHAT_MESSAGE_REQUEST_DECLINED to CHAT.

INSERT INTO notification_templates (template_id, version, event_type, title_template, body_template,
                                    required_variables, fallback_values, variable_types, status,
                                    updated_by_admin_id, updated_at) VALUES
    ('TPL_CHAT_MESSAGE_REQUEST_DECLINED', 1, 'CHAT_MESSAGE_REQUEST_DECLINED',
     '{{recipient_name}} rechazó tu solicitud', 'Podés volver a escribir más adelante',
     '["recipient_name"]', '{"recipient_name":"Alguien"}', '{"recipient_name":"STRING"}', 'APROBADA', 'system',
     TIMESTAMPTZ '2026-10-30T00:00:00Z');

INSERT INTO notification_trigger_catalog (id, trigger_id, trigger_name, template_id, status, channel,
                                          updated_by_admin_id, created_at, updated_at, version,
                                          system_required) VALUES
    ('44444444-1111-4111-8111-111111111150', 'CHAT_MESSAGE_REQUEST_DECLINED', 'Solicitud de mensaje rechazada',
     'TPL_CHAT_MESSAGE_REQUEST_DECLINED', 'ACTIVO', 'IN_APP', 'system',
     TIMESTAMPTZ '2026-10-30T00:00:00Z', TIMESTAMPTZ '2026-10-30T00:00:00Z', 0, TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('CHAT_MESSAGE_REQUEST_DECLINED', 'CHAT', 'system', TIMESTAMPTZ '2026-10-30T00:00:00Z', 0);
