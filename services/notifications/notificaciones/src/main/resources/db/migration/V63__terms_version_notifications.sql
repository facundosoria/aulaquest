-- V63: In-app notices for versioned Terms and Conditions (tpi-users, issue #223), consumed from users.events.
-- Every active user of every role receives each notice. The recipients come from tpi-users, not from the
-- payload, so these events take a dedicated fan-out path instead of the recipient policy.
--
-- user_notifications.reference_key stores the terms version code. TERMS_VERSION_SCHEDULE_CANCELLED uses it
-- to archive the TERMS_VERSION_SCHEDULED notices of that version. user_notifications.source_event_id stores
-- the event that produced each row, so a retried fan-out page skips the users it already notified.
--
-- TERMS_VERSION_PUBLISHED renders one of two templates depending on payload.requires_approval:
-- TPL_TERMS_VERSION_PUBLISHED (informative) or TPL_TERMS_VERSION_PUBLISHED_REQUIRES_APPROVAL. The catalog
-- trigger points at the informative one; the code picks the template, the trigger only gates the event.
-- Numbered V63 because V62 belongs to the manual correction notices (issue #221).

ALTER TABLE user_notifications
    ADD COLUMN reference_key VARCHAR(100),
    ADD COLUMN source_event_id UUID;

CREATE INDEX idx_user_notifications_type_reference
    ON user_notifications (notification_type, reference_key)
    WHERE reference_key IS NOT NULL;

CREATE INDEX idx_user_notifications_source_event
    ON user_notifications (source_event_id, user_id)
    WHERE source_event_id IS NOT NULL;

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
    ('TPL_TERMS_VERSION_SCHEDULED', 1, 'TERMS_VERSION_SCHEDULED',
     'Nuevos Términos y Condiciones en camino',
     'El {{effective_from}} entra en vigencia una nueva versión de los Términos y Condiciones. Podés revisarla y aceptarla por adelantado desde tu perfil.',
     '["effective_from"]',
     '{"effective_from":"día anunciado"}',
     '{"effective_from":"DATE"}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z'),

    ('TPL_TERMS_VERSION_SCHEDULE_CANCELLED', 1, 'TERMS_VERSION_SCHEDULE_CANCELLED',
     'Se canceló la actualización de los Términos',
     'Se canceló el lanzamiento de la versión {{version_code}} de los Términos y Condiciones. Seguís con la versión vigente.',
     '["version_code"]',
     '{"version_code":"programada"}',
     '{"version_code":"STRING"}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z'),

    ('TPL_TERMS_VERSION_PUBLISHED', 1, 'TERMS_VERSION_PUBLISHED',
     'Nuevos Términos y Condiciones',
     'Hay una nueva versión de los Términos y Condiciones disponible. Podés leerla desde tu perfil.',
     '[]',
     '{}',
     '{}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z'),

    ('TPL_TERMS_VERSION_PUBLISHED_REQUIRES_APPROVAL', 1, 'TERMS_VERSION_PUBLISHED_REQUIRES_APPROVAL',
     'Nuevos Términos y Condiciones',
     'Hay una nueva versión de los Términos y Condiciones. Tenés que aceptarla antes del {{enforcement_date}} para seguir usando la plataforma.',
     '["enforcement_date"]',
     '{"enforcement_date":"plazo indicado en tu perfil"}',
     '{"enforcement_date":"DATE"}',
     'APROBADA',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z'),

    ('TPL_TERMS_VERSION_ENFORCEMENT_REACHED', 1, 'TERMS_VERSION_ENFORCEMENT_REACHED',
     'Aceptá los nuevos Términos y Condiciones',
     'Los nuevos Términos y Condiciones ya son obligatorios. Aceptalos para seguir usando la plataforma.',
     '[]',
     '{}',
     '{}',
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
    ('99999999-1111-4111-8111-111111111150',
     'TERMS_VERSION_SCHEDULED',
     'Términos y Condiciones programados',
     'TPL_TERMS_VERSION_SCHEDULED',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     0,
     TRUE),

    ('99999999-1111-4111-8111-111111111151',
     'TERMS_VERSION_SCHEDULE_CANCELLED',
     'Programación de Términos y Condiciones cancelada',
     'TPL_TERMS_VERSION_SCHEDULE_CANCELLED',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     0,
     TRUE),

    ('99999999-1111-4111-8111-111111111152',
     'TERMS_VERSION_PUBLISHED',
     'Términos y Condiciones publicados',
     'TPL_TERMS_VERSION_PUBLISHED',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     0,
     TRUE),

    ('99999999-1111-4111-8111-111111111153',
     'TERMS_VERSION_ENFORCEMENT_REACHED',
     'Términos y Condiciones obligatorios',
     'TPL_TERMS_VERSION_ENFORCEMENT_REACHED',
     'ACTIVO',
     'IN_APP',
     'system',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     TIMESTAMPTZ '2026-10-18T00:00:00Z',
     0,
     TRUE);

INSERT INTO notification_type_category (notification_type, category_code, updated_by, updated_at, version) VALUES
    ('TERMS_VERSION_SCHEDULED', 'ACCOUNT', 'system', TIMESTAMPTZ '2026-10-18T00:00:00Z', 0),
    ('TERMS_VERSION_SCHEDULE_CANCELLED', 'ACCOUNT', 'system', TIMESTAMPTZ '2026-10-18T00:00:00Z', 0),
    ('TERMS_VERSION_PUBLISHED', 'ACCOUNT', 'system', TIMESTAMPTZ '2026-10-18T00:00:00Z', 0),
    ('TERMS_VERSION_ENFORCEMENT_REACHED', 'ACCOUNT', 'system', TIMESTAMPTZ '2026-10-18T00:00:00Z', 0);
