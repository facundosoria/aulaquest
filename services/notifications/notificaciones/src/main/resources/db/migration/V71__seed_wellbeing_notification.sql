-- Migration: V50__seed_wellbeing_notification.sql
-- Description: Bell notification of a wellbeing state change: its own category (so students can
-- filter it like chat messages), the approved template and the trigger that admits
-- WELLBEING_STATE_CHANGED coming from the in-process dispatcher of the same service.

INSERT INTO notification_category (code, default_label, sort_order, active, system_defined, updated_by,
                                   created_at, updated_at, version) VALUES
    ('BIENESTAR', 'Bienestar', 35, TRUE, FALSE, 'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z', TIMESTAMPTZ '2026-10-17T00:00:00Z', 0);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('WELLBEING_STATE_CHANGED', 'BIENESTAR', 'system', TIMESTAMPTZ '2026-10-17T00:00:00Z', 0);

-- The transition text travels as a variable: the four copies of the design document live in the
-- dispatcher, which knows the previous state, and the template stays editable from the admin API.
INSERT INTO notification_templates (template_id, version, event_type, title_template, body_template,
                                    required_variables, fallback_values, variable_types, status,
                                    updated_by_admin_id, updated_at) VALUES
    ('TPL_WELLBEING_STATE_CHANGED', 1, 'WELLBEING_STATE_CHANGED', 'Bienestar',
     '{{mensaje}}', '["mensaje"]', '{}', '{"mensaje":"STRING"}', 'APROBADA', 'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z');

INSERT INTO notification_trigger_catalog (id, trigger_id, trigger_name, template_id, status, channel,
                                          updated_by_admin_id, created_at, updated_at, version,
                                          system_required) VALUES
    ('11111111-1111-4111-8111-111111112001', 'WELLBEING_STATE_CHANGED', 'Cambio de estado de bienestar',
     'TPL_WELLBEING_STATE_CHANGED', 'ACTIVO', 'IN_APP', 'system',
     TIMESTAMPTZ '2026-10-17T00:00:00Z', TIMESTAMPTZ '2026-10-17T00:00:00Z', 0, TRUE);
