-- Phase 1 notification cleanup: add MVP in-app templates that were still hardcoded
-- or documented by RF-NOT-02 without catalog rows. No chat/exchange placeholders here.

UPDATE notification_templates
SET body_template = 'Seguridad: tu contraseña fue modificada el {{date}} a las {{time}}.',
    required_variables = '["date","time"]',
    fallback_values = '{"date":"fecha no disponible","time":"hora no disponible"}',
    updated_by_admin_id = 'system',
    updated_at = TIMESTAMPTZ '2026-10-01T00:00:00Z'
WHERE template_id = 'TPL_PASSWORD_CHANGED'
  AND version = 1
  AND event_type = 'PASSWORD_CHANGED';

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
    ('TPL_INCOMPLETE_PROFILE', 1, 'INCOMPLETE_PROFILE', 'Perfil incompleto',
     'Tenés datos pendientes en tu perfil. Completá tu información para continuar.',
     '[]', '{}', '{}', 'APROBADA', 'system', TIMESTAMPTZ '2026-10-01T00:00:00Z'),
    ('TPL_PENDING_TOUR', 1, 'PENDING_TOUR', 'Guided Tour pendiente',
     'Tenés el recorrido guiado pendiente. Completalo para conocer la plataforma.',
     '[]', '{}', '{}', 'APROBADA', 'system', TIMESTAMPTZ '2026-10-01T00:00:00Z'),
    ('TPL_DRAFT_COURSE_CALIBRATION_MISSING', 1, 'DRAFT_COURSE_CALIBRATION_MISSING',
     'Curso draft sin calibración aprobada',
     'El curso {{course_name}} está próximo a iniciar y todavía no tiene calibración de IA aprobada.',
     '["course_name"]', '{"course_name":"draft"}', '{}', 'APROBADA', 'system',
     TIMESTAMPTZ '2026-10-01T00:00:00Z'),
    ('TPL_EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE', 1, 'EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE',
     'Recalibración fuera de tolerancia',
     'El evaluador de IA quedó fuera de tolerancia en la recalibración. Revisá la calibración activa.',
     '[]', '{}', '{}', 'APROBADA', 'system', TIMESTAMPTZ '2026-10-01T00:00:00Z');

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
    ('33333333-1111-4111-8111-111111111114', 'INCOMPLETE_PROFILE', 'Perfil incompleto',
     'TPL_INCOMPLETE_PROFILE', 'ACTIVO', 'IN_APP', 'system',
     TIMESTAMPTZ '2026-10-01T00:00:00Z', TIMESTAMPTZ '2026-10-01T00:00:00Z', 0, TRUE),
    ('33333333-1111-4111-8111-111111111115', 'PENDING_TOUR', 'Guided Tour pendiente',
     'TPL_PENDING_TOUR', 'ACTIVO', 'IN_APP', 'system',
     TIMESTAMPTZ '2026-10-01T00:00:00Z', TIMESTAMPTZ '2026-10-01T00:00:00Z', 0, TRUE),
    ('33333333-1111-4111-8111-111111111116', 'DRAFT_COURSE_CALIBRATION_MISSING',
     'Curso draft sin calibración aprobada', 'TPL_DRAFT_COURSE_CALIBRATION_MISSING',
     'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-10-01T00:00:00Z',
     TIMESTAMPTZ '2026-10-01T00:00:00Z', 0, TRUE),
    ('33333333-1111-4111-8111-111111111117', 'EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE',
     'Recalibración del evaluador fuera de tolerancia', 'TPL_EVALUATOR_RECALIBRATION_OUT_OF_TOLERANCE',
     'ACTIVO', 'IN_APP', 'system', TIMESTAMPTZ '2026-10-01T00:00:00Z',
     TIMESTAMPTZ '2026-10-01T00:00:00Z', 0, TRUE);
