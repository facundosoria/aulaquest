-- One bell for a recalibration breach: the governance dispatcher renders the catalog
-- template. The generic trigger must not also fan the same incident out.
UPDATE notification_trigger_catalog
SET status = 'INACTIVO',
    updated_at = TIMESTAMPTZ '2026-10-04T00:00:00Z'
WHERE trigger_id = 'EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE';

UPDATE notification_templates
SET body_template = 'El evaluador de IA quedó fuera de tolerancia (desvío {{deviation_metric}}). Revisá la calibración activa.',
    required_variables = '["deviation_metric"]',
    fallback_values = '{"deviation_metric":"no informado"}',
    updated_by_admin_id = 'system',
    updated_at = TIMESTAMPTZ '2026-10-04T00:00:00Z'
WHERE template_id = 'TPL_EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE'
  AND version = 1;

-- Base copy of a published desafío, the same sentence the composer uses when the docente
-- sends no custom text.
UPDATE notification_templates
SET title_template = '{{title}}',
    body_template = 'Nuevo desafío: {{title}}. Fecha límite: {{due_date}}.',
    required_variables = '["title","due_date"]',
    fallback_values = '{"title":"Nuevo desafío","due_date":"fecha no disponible"}',
    updated_by_admin_id = 'system',
    updated_at = TIMESTAMPTZ '2026-10-04T00:00:00Z'
WHERE template_id = 'TPL_CHALLENGE_PUBLISHED'
  AND version = 1;
