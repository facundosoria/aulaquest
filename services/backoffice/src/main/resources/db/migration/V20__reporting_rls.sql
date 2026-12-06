-- =========================================================================
-- V20: Row level security of the reporting read model by course (#311, HU12)
-- A report reads only the course its scope allows: the application sets
-- app.current_course (a course id, or ALL for ADMIN) and switches to the
-- backoffice_rls role for the transaction (see PostgresTenantContext).
-- Without app.current_course no row is visible (fail-closed).
-- =========================================================================

-- A superuser bypasses RLS even with FORCE, and the application may connect as
-- one (compose: postgres). Report reads therefore run as this role, which has
-- no BYPASSRLS and only reads the reporting schema. A user without CREATEROLE
-- cannot create it: the migration goes on with a warning, and the application
-- must then run with reporting.access.rls-role empty (FORCE covers the owner).
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'backoffice_rls') THEN
        CREATE ROLE backoffice_rls NOLOGIN NOSUPERUSER NOBYPASSRLS;
    END IF;
    EXECUTE format('GRANT backoffice_rls TO %I', current_user);
    GRANT USAGE ON SCHEMA reporting TO backoffice_rls;
    GRANT SELECT ON ALL TABLES IN SCHEMA reporting TO backoffice_rls;
    ALTER DEFAULT PRIVILEGES IN SCHEMA reporting GRANT SELECT ON TABLES TO backoffice_rls;
EXCEPTION WHEN insufficient_privilege THEN
    RAISE WARNING 'Role backoffice_rls not set up (%); run with reporting.access.rls-role empty', SQLERRM;
END
$$;

-- ALL is the marker of the platform scope: no course may be called that,
-- otherwise a professor asking for course "ALL" would read every course.
ALTER TABLE reporting.cohort_roster
    ADD CONSTRAINT ck_cohort_roster_course_not_scope_marker CHECK (course_id <> 'ALL');
ALTER TABLE reporting.student_activity_summary
    ADD CONSTRAINT ck_student_activity_course_not_scope_marker CHECK (course_id <> 'ALL');

-- FORCE also applies the policies to the table owner (the application user
-- when it is not a superuser). current_setting(..., true) is NULL when unset.
ALTER TABLE reporting.cohort_roster ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.cohort_roster FORCE ROW LEVEL SECURITY;
CREATE POLICY cohort_roster_by_course ON reporting.cohort_roster
    USING (current_setting('app.current_course', true) IN (course_id, 'ALL'))
    WITH CHECK (current_setting('app.current_course', true) IN (course_id, 'ALL'));

ALTER TABLE reporting.student_activity_summary ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporting.student_activity_summary FORCE ROW LEVEL SECURITY;
CREATE POLICY student_activity_summary_by_course ON reporting.student_activity_summary
    USING (current_setting('app.current_course', true) IN (course_id, 'ALL'))
    WITH CHECK (current_setting('app.current_course', true) IN (course_id, 'ALL'));
