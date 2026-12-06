-- V176: ORGANIZATION_SUMMARY, the platform-level summary of one organization (courses and period).
-- It is requested by a platform administrator for an explicit organization, never from the session
-- tenant. The courses and the period travel in export_job.filters (JSONB), as PARAMETERS_AUDIT does.

ALTER TABLE reporting.export_job
    DROP CONSTRAINT IF EXISTS ck_export_job_type;

ALTER TABLE reporting.export_job
    ADD CONSTRAINT ck_export_job_type CHECK (export_type IN (
        'COHORT_SUMMARY',
        'TEACHER_PANEL',
        'DYNAMIC_METRICS',
        'PARAMETERS_AUDIT',
        'AI_CONSUMPTION_METRICS',
        'STUDENTS_AT_RISK',
        'ORGANIZATION_SUMMARY'
    ));
