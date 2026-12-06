-- Migration: V144__practical_retest_finished_notification.sql
-- Description: Aviso al docente que pidio una recorreccion de un desafio practico cuando termina
-- (PRACTICAL_RETEST_FINISHED, de practical-challenge-service, topic challenges.events). El destinatario es
-- payload.docenteId (RecipientPolicy.DOCENTE), no el alumno. El enlace lo arma la campanita desde
-- challengeId y batchId. La idempotencia es la de siempre, por event_id (processed_events).
-- El payload no trae el nombre del desafio: {{challenge}} cae en "el desafio".

INSERT INTO notification_templates (
    template_id, version, event_type, title_template, body_template,
    required_variables, fallback_values, variable_types, status, updated_by_admin_id, updated_at
) VALUES
    ('TPL_PRACTICAL_RETEST_FINISHED', 1, 'PRACTICAL_RETEST_FINISHED',
     'Recorrección terminada',
     'La recorrección de {{challenge}} terminó: {{rising}} suben, {{falling}} bajan. Revisala y confirmá.',
     '["rising", "falling"]',
     '{"challenge": "el desafío"}',
     '{"challenge": "STRING", "rising": "NUMBER", "falling": "NUMBER"}',
     'APROBADA', 'system', TIMESTAMPTZ '2026-11-22T00:00:00Z');

INSERT INTO notification_trigger_catalog (id, trigger_id, trigger_name, template_id, status, channel,
    updated_by_admin_id, created_at, updated_at, version, system_required) VALUES
    ('88888888-1111-4111-8111-111111111160', 'PRACTICAL_RETEST_FINISHED', 'Recorrección de desafío práctico terminada',
     'TPL_PRACTICAL_RETEST_FINISHED', 'ACTIVO', 'IN_APP', 'system',
     TIMESTAMPTZ '2026-11-22T00:00:00Z', TIMESTAMPTZ '2026-11-22T00:00:00Z', 0, TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('PRACTICAL_RETEST_FINISHED', 'CHALLENGES', 'system', TIMESTAMPTZ '2026-11-22T00:00:00Z', 0);
