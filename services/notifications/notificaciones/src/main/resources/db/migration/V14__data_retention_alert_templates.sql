-- V14: Seed templates and triggers for legal data retention alerts (US G02 / BE-02)
-- Provides approved templates and active system triggers for:
-- 1. PREAVISO_90D_CONSERVACION (90-day warning before 5-year retention expiry)
-- 2. VENCIMIENTO_5A_CONSERVACION (Formal 5-year expiration date reached)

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
    ('TPL_PREAVISO_90D_CONSERVACION', 1, 'PREAVISO_90D_CONSERVACION',
     'Alerta legal: Preaviso de conservación de datos',
     'La cohorte {{cohort_name}} alcanzará el plazo de conservación de 5 años en 90 días ({{total_records}} registros). Acceda a la auditoría: {{target_url}}',
     '["cohort_name","total_records","target_url"]',
     '{"cohort_name":"académica","total_records":"0","target_url":"/admin/data-retention"}',
     '{}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-09-29T00:00:00Z'),

    ('TPL_VENCIMIENTO_5A_CONSERVACION', 1, 'VENCIMIENTO_5A_CONSERVACION',
     'Alerta legal: Vencimiento de plazo de conservación',
     'La cohorte {{cohort_name}} ha cumplido el plazo legal de 5 años de conservación ({{total_records}} registros). Requiere acción inmediata: {{target_url}}',
     '["cohort_name","total_records","target_url"]',
     '{"cohort_name":"académica","total_records":"0","target_url":"/admin/data-retention"}',
     '{}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-09-29T00:00:00Z');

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
    ('22222222-1111-4111-8111-111111111112',
     'PREAVISO_90D_CONSERVACION',
     'Preaviso de conservación (90 días)',
     'TPL_PREAVISO_90D_CONSERVACION',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-09-29T00:00:00Z',
     TIMESTAMPTZ '2026-09-29T00:00:00Z',
     0,
     TRUE),

    ('22222222-1111-4111-8111-111111111113',
     'VENCIMIENTO_5A_CONSERVACION',
     'Vencimiento de conservación (5 años)',
     'TPL_VENCIMIENTO_5A_CONSERVACION',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-09-29T00:00:00Z',
     TIMESTAMPTZ '2026-09-29T00:00:00Z',
     0,
     TRUE);
