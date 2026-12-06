-- V137: In-app notices of the AI mode-per-function work (ADR-032, addendum modos-por-funcion §6).
-- Ten event types on notifications.events, one approved template and one mandatory IN_APP trigger each.
-- The recipient is the user in payload.recipient_user_id (RecipientPolicy.RECIPIENT_USER), one event per
-- recipient; the payload never carries student data. Pattern copied from V62. In-app only: no email or
-- Telegram. Preference category: SYSTEM (already exists, so no preference rows have to be copied).
-- course_name is optional (C18): tpi-llm does not store it, so it falls back to 'tu curso'.
-- Titles and bodies are the exact copy of the addendum, Spanish only.

INSERT INTO notification_templates (template_id, version, event_type, title_template, body_template,
    required_variables, fallback_values, variable_types, status, updated_by_admin_id, updated_at) VALUES
    ('TPL_AI_TEACHER_KEY_SUSPENDED', 1, 'AI_TEACHER_KEY_SUSPENDED',
     'Key suspendida en {{course_name}}',
     'Tu key de {{function_name}} en {{course_name}} quedó suspendida por errores repetidos hasta el {{suspended_until_label}}. Podés probarla de nuevo desde el panel del curso.',
     '["function_name"]',
     '{"course_name": "tu curso", "suspended_until_label": "día en que la pruebes de nuevo"}',
     '{"course_name": "STRING", "function_name": "STRING", "suspended_until_label": "STRING"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z'),

    ('TPL_AI_TEACHER_KEY_NO_BALANCE', 1, 'AI_TEACHER_KEY_NO_BALANCE',
     'Sin saldo en tu key de {{course_name}}',
     'Tu key de {{function_name}} en {{course_name}} no tiene saldo. Cargá saldo en tu proveedor y probala de nuevo desde el panel del curso.',
     '["function_name"]',
     '{"course_name": "tu curso"}',
     '{"course_name": "STRING", "function_name": "STRING"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z'),

    ('TPL_AI_TEACHER_KEY_REPLACED', 1, 'AI_TEACHER_KEY_REPLACED',
     'Tu key fue reemplazada en {{course_name}}',
     'Otro docente reemplazó tu key de {{function_name}} en {{course_name}}. Tu activación quedó desactivada.',
     '["function_name"]',
     '{"course_name": "tu curso"}',
     '{"course_name": "STRING", "function_name": "STRING"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z'),

    ('TPL_AI_TEACHER_KEY_AUTO_DEACTIVATED', 1, 'AI_TEACHER_KEY_AUTO_DEACTIVATED',
     'Key desactivada en {{course_name}}',
     'Tu key de {{function_name}} en {{course_name}} se desactivó porque {{reason_label}}.',
     '["function_name", "reason_label"]',
     '{"course_name": "tu curso"}',
     '{"course_name": "STRING", "function_name": "STRING", "reason_label": "STRING"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z'),

    ('TPL_AI_FALLBACK_USED', 1, 'AI_FALLBACK_USED',
     'Se usó la key de la organización en {{course_name}}',
     'La función {{function_name}} de {{course_name}} usó la key de la organización el {{date_label}} porque tu key no pudo responder.',
     '["function_name", "date_label"]',
     '{"course_name": "tu curso"}',
     '{"course_name": "STRING", "function_name": "STRING", "date_label": "STRING"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z'),

    ('TPL_AI_FALLBACK_CAP_REACHED', 1, 'AI_FALLBACK_CAP_REACHED',
     'Tope de respaldo alcanzado en {{course_name}}',
     'Se alcanzó el tope de USD {{cap_amount_usd}} de respaldo de {{function_name}} en {{course_name}} para {{cap_period_label}}. La función queda cortada hasta el próximo período.',
     '["function_name", "cap_amount_usd", "cap_period_label"]',
     '{"course_name": "tu curso"}',
     '{"course_name": "STRING", "function_name": "STRING", "cap_amount_usd": "STRING", "cap_period_label": "STRING"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z'),

    ('TPL_AI_FUNCTION_MODE_CHANGE_SCHEDULED', 1, 'AI_FUNCTION_MODE_CHANGE_SCHEDULED',
     'Cambio programado en {{course_name}}',
     '{{function_name}} en {{course_name}} pasará a {{new_mode_label}} el {{effective_date_label}}. Si el cambio no corresponde, el admin de la organización lo puede cancelar.',
     '["function_name", "new_mode_label", "effective_date_label"]',
     '{"course_name": "tu curso"}',
     '{"course_name": "STRING", "function_name": "STRING", "new_mode_label": "STRING", "effective_date_label": "STRING"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z'),

    ('TPL_AI_FUNCTION_MODE_CHANGED', 1, 'AI_FUNCTION_MODE_CHANGED',
     'Cambió {{function_name}} en {{course_name}}',
     '{{function_name}} en {{course_name}} ahora está {{new_mode_label}}.',
     '["function_name", "new_mode_label"]',
     '{"course_name": "tu curso"}',
     '{"course_name": "STRING", "function_name": "STRING", "new_mode_label": "STRING"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z'),

    ('TPL_AI_FUNCTION_RETURNED_TO_ORGANIZATION', 1, 'AI_FUNCTION_RETURNED_TO_ORGANIZATION',
     'Volvió la key de la organización en {{course_name}}',
     '{{function_name}} en {{course_name}} volvió a usar la key de la organización. Tu key sigue activa y tiene prioridad.',
     '["function_name"]',
     '{"course_name": "tu curso"}',
     '{"course_name": "STRING", "function_name": "STRING"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z'),

    ('TPL_AI_GRADING_MOVED_TO_MANUAL', 1, 'AI_GRADING_MOVED_TO_MANUAL',
     'Correcciones pasadas a manual en {{course_name}}',
     '{{pending_count}} correcciones de {{course_name}} pasaron a corrección manual porque no hubo IA disponible en el plazo.',
     '["pending_count"]',
     '{"course_name": "tu curso"}',
     '{"course_name": "STRING", "pending_count": "NUMBER"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z');

INSERT INTO notification_trigger_catalog (id, trigger_id, trigger_name, template_id, status, channel,
    updated_by_admin_id, created_at, updated_at, version, system_required) VALUES
    ('88888888-1111-4111-8111-111111111150', 'AI_TEACHER_KEY_SUSPENDED', 'Key del docente suspendida', 'TPL_AI_TEACHER_KEY_SUSPENDED', 'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0, TRUE),
    ('88888888-1111-4111-8111-111111111151', 'AI_TEACHER_KEY_NO_BALANCE', 'Key del docente sin saldo', 'TPL_AI_TEACHER_KEY_NO_BALANCE', 'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0, TRUE),
    ('88888888-1111-4111-8111-111111111152', 'AI_TEACHER_KEY_REPLACED', 'Key del docente reemplazada', 'TPL_AI_TEACHER_KEY_REPLACED', 'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0, TRUE),
    ('88888888-1111-4111-8111-111111111153', 'AI_TEACHER_KEY_AUTO_DEACTIVATED', 'Key del docente desactivada automáticamente', 'TPL_AI_TEACHER_KEY_AUTO_DEACTIVATED', 'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0, TRUE),
    ('88888888-1111-4111-8111-111111111154', 'AI_FALLBACK_USED', 'Se usó la key de la organización como respaldo', 'TPL_AI_FALLBACK_USED', 'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0, TRUE),
    ('88888888-1111-4111-8111-111111111155', 'AI_FALLBACK_CAP_REACHED', 'Tope de respaldo alcanzado', 'TPL_AI_FALLBACK_CAP_REACHED', 'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0, TRUE),
    ('88888888-1111-4111-8111-111111111156', 'AI_FUNCTION_MODE_CHANGE_SCHEDULED', 'Cambio de modo de una función de IA programado', 'TPL_AI_FUNCTION_MODE_CHANGE_SCHEDULED', 'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0, TRUE),
    ('88888888-1111-4111-8111-111111111157', 'AI_FUNCTION_MODE_CHANGED', 'Cambio de modo de una función de IA aplicado', 'TPL_AI_FUNCTION_MODE_CHANGED', 'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0, TRUE),
    ('88888888-1111-4111-8111-111111111158', 'AI_FUNCTION_RETURNED_TO_ORGANIZATION', 'Función de IA devuelta a la organización', 'TPL_AI_FUNCTION_RETURNED_TO_ORGANIZATION', 'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0, TRUE),
    ('88888888-1111-4111-8111-111111111159', 'AI_GRADING_MOVED_TO_MANUAL', 'Correcciones pasadas a manual por falta de IA', 'TPL_AI_GRADING_MOVED_TO_MANUAL', 'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0, TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('AI_TEACHER_KEY_SUSPENDED', 'SYSTEM', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0),
    ('AI_TEACHER_KEY_NO_BALANCE', 'SYSTEM', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0),
    ('AI_TEACHER_KEY_REPLACED', 'SYSTEM', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0),
    ('AI_TEACHER_KEY_AUTO_DEACTIVATED', 'SYSTEM', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0),
    ('AI_FALLBACK_USED', 'SYSTEM', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0),
    ('AI_FALLBACK_CAP_REACHED', 'SYSTEM', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0),
    ('AI_FUNCTION_MODE_CHANGE_SCHEDULED', 'SYSTEM', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0),
    ('AI_FUNCTION_MODE_CHANGED', 'SYSTEM', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0),
    ('AI_FUNCTION_RETURNED_TO_ORGANIZATION', 'SYSTEM', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0),
    ('AI_GRADING_MOVED_TO_MANUAL', 'SYSTEM', 'system', TIMESTAMPTZ '2026-11-09T00:00:00Z', 0);
