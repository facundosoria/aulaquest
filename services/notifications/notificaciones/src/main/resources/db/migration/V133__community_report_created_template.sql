-- NOT-004: Evento COMMUNITY_REPORT_CREATED consumido para alertas de moderación docente.
-- V132 y migraciones previas permanecen inmutables.

INSERT INTO notification_templates (template_id, version, event_type, title_template, body_template,
    required_variables, fallback_values, variable_types, status, updated_by_admin_id, updated_at) VALUES
    ('TPL_COMMUNITY_REPORT_CREATED', 1, 'COMMUNITY_REPORT_CREATED',
     'Nuevo reporte de contenido',
     'Se ha reportado un contenido de tipo {{target_type}} por el siguiente motivo: {{reason}}. Revisalo en: {{target_url}}',
     '[]',
     '{"target_type":"contenido","reason":"sin motivo especificado","target_url":"/community"}',
     '{"target_type":"STRING","reason":"STRING","target_url":"STRING"}',
     'APROBADA', 'system', CURRENT_TIMESTAMP);

INSERT INTO notification_trigger_catalog (id, trigger_id, trigger_name, template_id, status, channel,
    updated_by_admin_id, created_at, updated_at, version, system_required) VALUES
    ('3d0e4f21-7b5a-49c8-9e12-8f6a5b4c3d2e', 'COMMUNITY_REPORT_CREATED',
     'Nuevo reporte de contenido', 'TPL_COMMUNITY_REPORT_CREATED',
     'ACTIVO', 'IN_APP', 'system', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0, TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('COMMUNITY_REPORT_CREATED', 'COMMUNITY', 'system', CURRENT_TIMESTAMP, 0);
