-- Point the course triggers at the events the courses domain actually publishes (G02).
--
-- V12 and V13 seeded triggers and templates for COURSE_CREATED and COURSE_ARCHIVED, which were the
-- reasonable guess before Tema 02 published its event documentation. Their real events on
-- courses.events are COURSE_COHORT_ACTIVATED, STUDENT_ENROLLED and PROFESSOR_ASSIGNED: the two
-- seeded names are never emitted, so those triggers stay active and silently never fire.
--
-- COURSE_ARCHIVED is deliberately left untouched: Tema 02 declares COURSE_COHORT_ARCHIVED as a
-- contract but has no producer publishing it yet, so there is no real event to point it at. It is
-- renamed in a later migration, once they start emitting it.
--
-- The unit of that domain is the cohort (courseCohortId), not the base course, which is why the
-- trigger is named after the cohort too.

-- The approved template for the real event. A template's event type is immutable by business rule,
-- so this is a new row rather than an update of TPL_COURSE_CREATED.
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
    ('TPL_COURSE_COHORT_ACTIVATED', 1, 'COURSE_COHORT_ACTIVATED', 'Comisión activada',
     'Una comisión en la que participás ya comenzó.',
     '[]', '{}', '{}', 'APROBADA', 'system', TIMESTAMPTZ '2026-10-01T00:00:00Z');

-- The old template keeps its history but stops being usable: nothing emits its event type.
UPDATE notification_templates
SET status = 'DEPRECADA',
    updated_at = TIMESTAMPTZ '2026-10-01T00:00:00Z'
WHERE template_id = 'TPL_COURSE_CREATED'
  AND status = 'APROBADA';

-- Repoint the mandatory trigger at the real event and its template.
UPDATE notification_trigger_catalog
SET trigger_id = 'COURSE_COHORT_ACTIVATED',
    trigger_name = 'Comisión activada',
    template_id = 'TPL_COURSE_COHORT_ACTIVATED',
    updated_at = TIMESTAMPTZ '2026-10-01T00:00:00Z'
WHERE trigger_id = 'COURSE_CREATED';
