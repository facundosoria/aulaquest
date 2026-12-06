-- V62: Manual correction deadline notices from the theoretical challenges service (G04).
-- Three event types on notifications.events, one approved template and one mandatory IN_APP trigger
-- each. The recipient is the professor in payload.recipient_user_id (RecipientPolicy.RECIPIENT_USER);
-- the payload never carries student data because the correction is blind.
-- The producer sends each deadline twice: ISO-8601 UTC for traceability and a *_label already formatted
-- in Argentina time, which is the only one shown. A missing label falls back to a neutral phrase.
-- Copy proposed by G04 and approved by notifications. trigger_id is the event_type the runtime looks up,
-- and template_id must match the approved template or the notification is delivered with the raw payload.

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
    ('TPL_MANUAL_CORRECTION_DUE_SOON', 1, 'MANUAL_CORRECTION_DUE_SOON',
     'Correcciones por vencer',
     'Respuestas por corregir: {{pending_count}}. Tu plazo vence el {{teacher_due_at_label}}.',
     '["pending_count","teacher_due_at_label"]',
     '{"teacher_due_at_label":"día indicado en la cola de corrección"}',
     '{"pending_count":"NUMBER","teacher_due_at_label":"STRING"}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z'),

    ('TPL_MANUAL_CORRECTION_HANDED_TO_AI', 1, 'MANUAL_CORRECTION_HANDED_TO_AI',
     'Venció tu plazo de corrección',
     'Respuestas con nota sugerida por la IA: {{with_suggestion_count}}. Podés revisarlas y cambiar la nota hasta el {{editable_until_label}}.',
     '["with_suggestion_count","editable_until_label"]',
     '{"editable_until_label":"día indicado en la cola de corrección"}',
     '{"with_suggestion_count":"NUMBER","editable_until_label":"STRING"}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z'),

    ('TPL_MANUAL_CORRECTION_WITHOUT_SUGGESTION', 1, 'MANUAL_CORRECTION_WITHOUT_SUGGESTION',
     'Respuestas sin nota sugerida',
     'Respuestas sin sugerencia de la IA: {{without_suggestion_count}}. Corregilas antes del {{editable_until_label}}: si no, la entrega a la que pertenece cada una vence sin nota, aunque sus otras respuestas tengan sugerencia.',
     '["without_suggestion_count","editable_until_label"]',
     '{"editable_until_label":"día indicado en la cola de corrección"}',
     '{"without_suggestion_count":"NUMBER","editable_until_label":"STRING"}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z');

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
    ('88888888-1111-4111-8111-111111111140',
     'MANUAL_CORRECTION_DUE_SOON',
     'Plazo de corrección manual por vencer',
     'TPL_MANUAL_CORRECTION_DUE_SOON',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     0,
     TRUE),

    ('88888888-1111-4111-8111-111111111141',
     'MANUAL_CORRECTION_HANDED_TO_AI',
     'Corrección traspasada a la nota sugerida por la IA',
     'TPL_MANUAL_CORRECTION_HANDED_TO_AI',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     0,
     TRUE),

    ('88888888-1111-4111-8111-111111111142',
     'MANUAL_CORRECTION_WITHOUT_SUGGESTION',
     'Respuestas sin nota sugerida por la IA',
     'TPL_MANUAL_CORRECTION_WITHOUT_SUGGESTION',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     0,
     TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('MANUAL_CORRECTION_DUE_SOON', 'CHALLENGES', 'system', TIMESTAMPTZ '2026-10-18T00:00:00Z', 0),
    ('MANUAL_CORRECTION_HANDED_TO_AI', 'CHALLENGES', 'system', TIMESTAMPTZ '2026-10-18T00:00:00Z', 0),
    ('MANUAL_CORRECTION_WITHOUT_SUGGESTION', 'CHALLENGES', 'system', TIMESTAMPTZ '2026-10-18T00:00:00Z', 0);
