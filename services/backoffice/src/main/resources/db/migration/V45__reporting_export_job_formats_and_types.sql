-- V45: Extend export_job formats (PDF, XLSX) and types (PARAMETERS_AUDIT, AI_CONSUMPTION_METRICS, STUDENTS_AT_RISK)

ALTER TABLE reporting.export_job
    DROP CONSTRAINT IF EXISTS ck_export_job_format;

ALTER TABLE reporting.export_job
    ADD CONSTRAINT ck_export_job_format CHECK (format IN ('CSV', 'PDF', 'XLSX'));

ALTER TABLE reporting.export_job
    DROP CONSTRAINT IF EXISTS ck_export_job_type;

ALTER TABLE reporting.export_job
    ADD CONSTRAINT ck_export_job_type CHECK (export_type IN (
        'COHORT_SUMMARY',
        'TEACHER_PANEL',
        'DYNAMIC_METRICS',
        'PARAMETERS_AUDIT',
        'AI_CONSUMPTION_METRICS',
        'STUDENTS_AT_RISK'
    ));

-- Scope change of backoffice_rls: V20 created this role for the reporting schema only
-- (the async export worker switches to it so the RLS policies apply). The PARAMETERS_AUDIT
-- export reads administration.global_parameter_history from that same worker, so the role
-- now also gets USAGE on administration and SELECT (read-only) on that single table.
-- No other administration table is exposed. V20 is intentionally left unchanged.
-- The role name is hardcoded here, but the app reads reporting.access.rls-role
-- (REPORTING_RLS_ROLE): a custom role needs the same grants applied by hand.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'backoffice_rls') THEN
        GRANT USAGE ON SCHEMA administration TO backoffice_rls;
        GRANT SELECT ON administration.global_parameter_history TO backoffice_rls;
    ELSE
        RAISE WARNING 'Role backoffice_rls does not exist: after creating it, grant USAGE on schema administration and SELECT on administration.global_parameter_history, or PARAMETERS_AUDIT will fail.';
    END IF;
EXCEPTION WHEN insufficient_privilege THEN
    RAISE WARNING 'Grant for backoffice_rls not applied (%). PARAMETERS_AUDIT export will fail until the grant is applied manually: GRANT USAGE ON SCHEMA administration TO backoffice_rls; GRANT SELECT ON administration.global_parameter_history TO backoffice_rls;', SQLERRM;
END
$$;

